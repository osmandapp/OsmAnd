package net.osmand.plus.mapmarkers;

import static net.osmand.plus.mapmarkers.ItineraryDataHelper.VISITED_DATE;
import static net.osmand.shared.gpx.GpxParameter.SHOW_AS_MARKERS;
import static net.osmand.plus.mapmarkers.MapMarkersComparator.BY_DATE_ADDED_DESC;

import android.util.Pair;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.IndexConstants;
import net.osmand.PlatformUtil;
import net.osmand.plus.OsmAndTaskManager;
import net.osmand.plus.shared.SharedUtil;
import net.osmand.data.FavouritePoint;
import net.osmand.data.LatLon;
import net.osmand.data.PointDescription;
import net.osmand.shared.gpx.GpxFile;
import net.osmand.shared.gpx.GpxUtilities;
import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.plus.GeocodingLookupService.AddressLookupRequest;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.mapmarkers.MapMarkersComparator.MapMarkersSortByDef;
import net.osmand.plus.mapmarkers.SyncGroupTask.OnGroupSyncedListener;
import net.osmand.plus.myplaces.favorites.FavoriteGroup;
import net.osmand.shared.gpx.GpxDataItem;
import net.osmand.shared.gpx.GpxDbHelper;
import net.osmand.plus.track.helpers.GpxSelectionHelper;
import net.osmand.plus.track.helpers.SelectedGpxFile;
import net.osmand.plus.track.helpers.save.SaveGpxHelper;
import net.osmand.plus.wikivoyage.data.TravelArticle;
import net.osmand.plus.wikivoyage.data.TravelHelper;
import net.osmand.util.Algorithms;
import net.osmand.util.CollectionUtils;
import net.osmand.util.MapUtils;

import org.apache.commons.logging.Log;

import java.io.File;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// TODO rename after 4.0 MapMarkersHelper -> ItineraryHelper
public class MapMarkersHelper {

	private static final Log LOG = PlatformUtil.getLog(MapMarkersHelper.class);

	public static final int MAP_MARKERS_COLORS_COUNT = 7;

	private final OsmandApplication ctx;
	private final MapMarkersDbHelper markersDbHelper;
	private final ItineraryDataHelper dataHelper;

	private final ExecutorService executorService = Executors.newSingleThreadExecutor();

	private List<MapMarker> mapMarkers = new ArrayList<>();
	private List<MapMarker> mapMarkersHistory = new ArrayList<>();
	private List<MapMarkersGroup> mapMarkersGroups = new ArrayList<>();

	private final List<MapMarkerChangedListener> listeners = new ArrayList<>();
	private final Set<OnGroupSyncedListener> syncListeners = new HashSet<>();

	private final MarkersPlanRouteContext planRouteContext;

	private long favoriteMarkersModifiedTime;
	private long trackMarkersModifiedTime;
	private volatile int markersVersion;
	private volatile boolean groupsLoaded;

	public List<MapMarker> getMapMarkers() {
		return mapMarkers;
	}

	public int getMarkersVersion() {
		return markersVersion;
	}

	public List<MapMarker> getMapMarkersHistory() {
		return mapMarkersHistory;
	}

	public List<MapMarkersGroup> getMapMarkersGroups() {
		return mapMarkersGroups;
	}

	public List<MapMarkersGroup> getVisibleMapMarkersGroups() {
		List<MapMarkersGroup> groups = new ArrayList<>();
		for (MapMarkersGroup group : mapMarkersGroups) {
			if (group.isVisible()) {
				groups.add(group);
			}
		}
		return groups;
	}

	public boolean isStartFromMyLocation() {
		return ctx.getSettings().ROUTE_MAP_MARKERS_START_MY_LOC.get();
	}

	public void setStartFromMyLocation(boolean startFromMyLocation) {
		ctx.getSettings().ROUTE_MAP_MARKERS_START_MY_LOC.set(startFromMyLocation);
	}

	public MarkersPlanRouteContext getPlanRouteContext() {
		return planRouteContext;
	}

	public MapMarkersHelper(OsmandApplication ctx) {
		this.ctx = ctx;
		dataHelper = new ItineraryDataHelper(ctx, this);
		markersDbHelper = ctx.getMapMarkersDbHelper();
		planRouteContext = new MarkersPlanRouteContext(ctx);
	}

	public long getMarkersLastModifiedTime() {
		return markersDbHelper.getMarkersLastModifiedTime();
	}

	public long getMarkersHistoryLastModifiedTime() {
		return markersDbHelper.getMarkersHistoryLastModifiedTime();
	}

	public void setMarkersLastModifiedTime(long lastModifiedTime) {
		markersDbHelper.setMarkersLastModifiedTime(lastModifiedTime);
	}

	public void setMarkersHistoryLastModifiedTime(long lastModifiedTime) {
		markersDbHelper.setMarkersHistoryLastModifiedTime(lastModifiedTime);
	}

	public void syncAllGroups() {
		Pair<Map<String, MapMarkersGroup>, Map<String, MapMarker>> pair = dataHelper.loadGroupsAndOrder();
		// Markers and groups added while the app is starting, before the first load, are not in the file yet
		List<MapMarker> addedMarkers = groupsLoaded ? Collections.emptyList() : mapMarkers;
		List<MapMarkersGroup> addedGroups = groupsLoaded ? Collections.emptyList() : mapMarkersGroups;
		mapMarkers = new ArrayList<>(pair.second.values());
		mapMarkersGroups = new ArrayList<>(pair.first.values());
		groupsLoaded = true;
		for (MapMarkersGroup group : addedGroups) {
			if (getMapMarkerGroupById(group.getId(), group.getType()) == null) {
				group.setMarkers(new ArrayList<>());
				addToGroupsList(group);
			}
		}

		boolean hasFavoriteGroup = false;
		boolean hasTrackGroup = false;
		for (MapMarkersGroup group : mapMarkersGroups) {
			updateGroup(group);
			runGroupSynchronization(group);
			if (group.getType() == ItineraryType.FAVOURITES) {
				hasFavoriteGroup = true;
			} else if (group.getType() == ItineraryType.TRACK) {
				hasTrackGroup = true;
			}
		}
		moveAddedMarkersToTop(addedMarkers);
		sortMarkersHistory();
		sortGroups();
		saveGroups(false);
		lookupAddressAll();
		if (hasFavoriteGroup) {
			updateFavoriteMarkersModifiedTime();
		}
		if (hasTrackGroup) {
			updateTrackMarkersModifiedTime();
		}
		ctx.runInUIThread(() -> {
			for (OnGroupSyncedListener listener : syncListeners) {
				listener.onSyncDone();
			}
		});
	}

	private void moveAddedMarkersToTop(@NonNull List<MapMarker> addedMarkers) {
		List<MapMarker> markers = new ArrayList<>();
		Set<String> ids = new HashSet<>();
		for (MapMarker added : addedMarkers) {
			MapMarker marker = getMapMarker(added.id);
			if (marker != null && !marker.history && marker.getType() == ItineraryType.MARKERS) {
				markers.add(marker);
				ids.add(marker.id);
			}
		}
		if (!ids.isEmpty()) {
			for (MapMarker marker : mapMarkers) {
				if (!ids.contains(marker.id)) {
					markers.add(marker);
				}
			}
			mapMarkers = markers;
		}
	}

	public long getFavoriteMarkersModifiedTime() {
		return favoriteMarkersModifiedTime;
	}

	public long getTrackMarkersModifiedTime() {
		return trackMarkersModifiedTime;
	}

	private void updateFavoriteMarkersModifiedTime() {
		favoriteMarkersModifiedTime = System.currentTimeMillis();
	}

	private void updateTrackMarkersModifiedTime() {
		trackMarkersModifiedTime = System.currentTimeMillis();
	}

	void updateLastModifiedTime(@NonNull MapMarkersGroup group) {
		if (group.getType() == ItineraryType.FAVOURITES) {
			updateFavoriteMarkersModifiedTime();
		} else if (group.getType() == ItineraryType.TRACK) {
			updateTrackMarkersModifiedTime();
		}
	}

	public void saveGroups(boolean notify) {
		List<MapMarkersGroup> markersGroups = new ArrayList<>();
		for (MapMarkersGroup group : mapMarkersGroups) {
			if (!group.isDisabled()) {
				markersGroups.add(group);
			}
		}
		// Before the first load the file holds groups and order that are not in memory: syncAllGroups() saves them
		if (groupsLoaded) {
			dataHelper.saveGroups(markersGroups, mapMarkers);
		}
		markersVersion++;
		if (notify) {
			notifyMarkersChanged();
		}
	}

	public ItineraryDataHelper getDataHelper() {
		return dataHelper;
	}

	protected MapMarkersDbHelper getMarkersDbHelper() {
		return markersDbHelper;
	}

	public void lookupAddressAll() {
		for (MapMarker mapMarker : mapMarkers) {
			lookupAddress(mapMarker);
		}
		for (MapMarker mapMarker : mapMarkersHistory) {
			lookupAddress(mapMarker);
		}
	}

	private void lookupAddress(MapMarker mapMarker) {
		if (mapMarker != null && mapMarker.getOriginalPointDescription().isSearchingAddress(ctx)) {
			cancelPointAddressRequests(mapMarker.point);
			AddressLookupRequest lookupRequest = new AddressLookupRequest(mapMarker.point,
					address -> {
						PointDescription pointDescription = mapMarker.getOriginalPointDescription();
						if (Algorithms.isEmpty(address)) {
							pointDescription.setName(PointDescription.getAddressNotFoundStr(ctx));
						} else {
							pointDescription.setName(address);
						}
						markersDbHelper.updateMarker(mapMarker);
						notifyMarkerChanged(mapMarker);
					}, null);
			ctx.getGeocodingLookupService().lookupAddress(lookupRequest);
		}
	}

	private void cancelAddressRequests() {
		List<MapMarker> markers = new ArrayList<>(mapMarkers);
		for (MapMarker m : markers) {
			cancelPointAddressRequests(m.point);
		}
		markers = new ArrayList<>(mapMarkersHistory);
		for (MapMarker m : markers) {
			cancelPointAddressRequests(m.point);
		}
	}

	private void cancelPointAddressRequests(LatLon latLon) {
		if (latLon != null) {
			ctx.getGeocodingLookupService().cancel(latLon);
		}
	}

	public void sortMarkers(@MapMarkersSortByDef int sortByMode, LatLon location) {
		mapMarkers = sortMarkers(mapMarkers, sortByMode, false, location);
		saveGroups(false);
	}

	private void sortMarkersHistory() {
		mapMarkersHistory = sortMarkers(mapMarkersHistory, BY_DATE_ADDED_DESC, true, null);
	}

	@NonNull
	private List<MapMarker> sortMarkers(@NonNull List<MapMarker> markers, @MapMarkersSortByDef int sortByMode,
	                                    boolean visited, @Nullable LatLon location) {
		List<MapMarker> mapMarkers = new ArrayList<>(markers);
		mapMarkers.sort(new MapMarkersComparator(ctx, sortByMode, location, visited));
		return mapMarkers;
	}

	public void runSynchronization(@NonNull MapMarkersGroup group) {
		ctx.runInUIThread(() -> OsmAndTaskManager.executeTask(new SyncGroupTask(ctx, group, syncListeners), executorService));
	}

	public MapMarkersGroup getMarkersGroup(GpxFile gpx) {
		if (gpx == null) {
			return null;
		}
		return getMapMarkerGroupById(getMarkerGroupId(new File(gpx.getPath())), ItineraryType.TRACK);
	}

	public MapMarkersGroup getMarkersGroup(FavoriteGroup favGroup) {
		return getMapMarkerGroupById(getMarkerGroupId(favGroup), ItineraryType.FAVOURITES);
	}

	public MapMarkersGroup addOrEnableGpxGroup(@NonNull File file) {
		updateGpxShowAsMarkers(file);
		MapMarkersGroup gr = getMapMarkerGroupById(getMarkerGroupId(file), ItineraryType.TRACK);
		if (gr == null) {
			gr = createGPXMarkerGroup(file);
			addGroupInternally(gr);
		}
		enableGroup(gr);
		return gr;
	}

	public MapMarkersGroup addOrEnableGroup(@NonNull GpxFile file) {
		updateGpxShowAsMarkers(new File(file.getPath()));
		MapMarkersGroup gr = getMarkersGroup(file);
		if (gr == null) {
			gr = createGPXMarkerGroup(new File(file.getPath()));
			addGroupInternally(gr);
		}
		enableGroup(gr);
		return gr;
	}

	public MapMarkersGroup addOrEnableGroup(@NonNull FavoriteGroup group) {
		MapMarkersGroup gr = getMarkersGroup(group);
		if (gr == null) {
			gr = createFavMarkerGroup(group);
			addGroupInternally(gr);
		}
		enableGroup(gr);
		return gr;
	}

	public void enableGroup(@NonNull MapMarkersGroup gr) {
		// check if group doesn't exist internally
		if (!mapMarkersGroups.contains(gr)) {
			addGroupInternally(gr);
		}
		if (gr.isDisabled()) {
			updateGroupDisabled(gr, false);
		}
		runSynchronization(gr);
	}

	private void addGroupInternally(MapMarkersGroup group) {
		addHistoryMarkersToGroup(group);
		addToGroupsList(group);
		saveGroups(false);
	}

	private void updateGpxShowAsMarkers(@NonNull File file) {
		GpxDbHelper gpxDbHelper = ctx.getGpxDbHelper();
		GpxDataItem dataItem = gpxDbHelper.getItem(SharedUtil.kFile(file));
		if (dataItem != null) {
			gpxDbHelper.updateDataItemParameter(dataItem, SHOW_AS_MARKERS, true);
		}
	}

	private void addHistoryMarkersToGroup(@NonNull MapMarkersGroup group) {
		List<MapMarker> historyMarkers = new ArrayList<>(mapMarkersHistory);
		for (MapMarker m : historyMarkers) {
			if (m.groupKey != null && group.getId() != null && m.groupKey.equals(group.getId())) {
				group.getMarkers().add(m);
			}
		}
	}

	public void removeMarkersGroup(MapMarkersGroup group) {
		if (group != null) {
			removeGroupActiveMarkers(group, false);
			removeFromGroupsList(group);
			saveGroups(false);
			updateLastModifiedTime(group);
		}
	}

	public void updateGroupDisabled(@NonNull MapMarkersGroup group, boolean disabled) {
		String id = group.getId();
		if (id != null) {
			group.setDisabled(disabled);
			saveGroups(false);
		}
	}

	public void updateGroupWptCategories(@NonNull MapMarkersGroup group, Set<String> wptCategories) {
		if (group.getId() != null && !Algorithms.objectEquals(group.getWptCategories(), wptCategories)) {
			group.setWptCategories(wptCategories);
			saveGroups(false);
		}
	}

	private void removeGroupActiveMarkers(MapMarkersGroup group, boolean updateGroup) {
		if (group != null) {
			markersDbHelper.removeActiveMarkersFromGroup(group.getId());
			removeFromMapMarkersList(group.getActiveMarkers());
			if (updateGroup) {
				group.setMarkers(group.getHistoryMarkers());
				updateGroup(group);
			}
			saveGroups(true);
		}
	}

	public void updateGroups() {
		for (MapMarkersGroup group : mapMarkersGroups) {
			updateGroup(group);
		}
	}

	public void updateGroup(MapMarkersGroup mapMarkersGroup) {
		if (mapMarkersGroup.getId() == null || mapMarkersGroup.getName() == null) {
			return;
		}
		int historyMarkersCount = mapMarkersGroup.getHistoryMarkers().size();
		ShowHideHistoryButton showHideHistoryButton = mapMarkersGroup.getShowHideHistoryButton();
		if (showHideHistoryButton != null) {
			if (historyMarkersCount == 0) {
				mapMarkersGroup.setShowHideHistoryButton(null);
			}
		} else if (historyMarkersCount > 0) {
			showHideHistoryButton = new ShowHideHistoryButton();
			showHideHistoryButton.showHistory = false;
			mapMarkersGroup.setShowHideHistoryButton(showHideHistoryButton);
		}
	}

	private void addMarkersToGroups(@NonNull List<MapMarker> markers) {
		for (MapMarker marker : markers) {
			addMarkerToGroup(marker);
		}
		saveGroups(false);
	}

	private void addMarkerToGroup(@NonNull MapMarker marker) {
		MapMarkersGroup group = getMapMarkerGroupById(marker.groupKey, marker.getType());
		if (group != null) {
			group.getMarkers().add(marker);
			updateGroup(group);
			if (group.getName() == null) {
				group.setMarkers(sortMarkers(group.getMarkers(), BY_DATE_ADDED_DESC, false, null));
			}
		} else {
			group = new MapMarkersGroup();
			group.setCreationDate(Long.MAX_VALUE);
			group.getMarkers().add(marker);
			addToGroupsList(group);
			sortGroups();
			updateGroup(group);
		}
	}

	private void removeMarkerFromGroup(MapMarker marker) {
		if (marker != null) {
			MapMarkersGroup mapMarkersGroup = getMapMarkerGroupById(marker.groupKey, marker.getType());
			if (mapMarkersGroup != null) {
				mapMarkersGroup.getMarkers().remove(marker);
				updateGroup(mapMarkersGroup);
			}
		}
	}

	private void sortGroups() {
		if (mapMarkersGroups.size() > 0) {
			mapMarkersGroups.sort((group1, group2) -> {
				long t1 = group1.getCreationDate();
				long t2 = group2.getCreationDate();
				return Long.compare(t2, t1);
			});
		}
	}

	@Nullable
	public MapMarkersGroup getMapMarkerGroupById(String id, ItineraryType type) {
		for (MapMarkersGroup group : mapMarkersGroups) {
			if ((id == null && group.getId() == null)
					|| (group.getId() != null && group.getId().equals(id))) {
				if (type == ItineraryType.MARKERS || type == group.getType()) {
					return group;
				}
			}
		}
		return null;
	}

	private MapMarkersGroup createGPXMarkerGroup(File fl) {
		return new MapMarkersGroup(getMarkerGroupId(fl),
				Algorithms.getFileNameWithoutExtension(fl.getName()),
				ItineraryType.TRACK);
	}

	private MapMarkersGroup createFavMarkerGroup(FavoriteGroup favGroup) {
		return new MapMarkersGroup(favGroup.getName(), favGroup.getName(), ItineraryType.FAVOURITES);
	}

	private String getMarkerGroupId(File gpx) {
		String path = gpx.getAbsolutePath();
		String gpxDir = ctx.getAppPath(IndexConstants.GPX_INDEX_DIR).getAbsolutePath();
		int index = path.indexOf(gpxDir);
		if (index != -1 && path.length() > gpxDir.length()) {
			path = path.substring(gpxDir.length() + 1);
		}
		return path;
	}

	private String getMarkerGroupId(FavoriteGroup group) {
		return group.getName();
	}

	@NonNull
	public List<MapMarkersGroup> getGroupsForDisplayedGpx() {
		List<MapMarkersGroup> res = new ArrayList<>();
		List<SelectedGpxFile> selectedGpxFiles = ctx.getSelectedGpxHelper().getSelectedGPXFiles();
		for (SelectedGpxFile selected : selectedGpxFiles) {
			MapMarkersGroup search = getMarkersGroup(selected.getGpxFile());
			if (search == null && selected.getGpxFile() != null && !Algorithms.isEmpty(selected.getGpxFile().getPath())) {
				MapMarkersGroup group = createGPXMarkerGroup(new File(selected.getGpxFile().getPath()));
				group.setDisabled(true);
				res.add(group);
			}
		}
		return res;
	}

	@NonNull
	public List<MapMarkersGroup> getGroupsForSavedArticlesTravelBook() {
		List<MapMarkersGroup> res = new ArrayList<>();
		TravelHelper travelHelper = ctx.getTravelHelper();
		if (travelHelper.isAnyTravelBookPresent()) {
			List<TravelArticle> savedArticles = travelHelper.getBookmarksHelper().getSavedArticles();
			for (TravelArticle art : savedArticles) {
				String gpxName = travelHelper.getGPXName(art);
				File path = ctx.getAppPath(IndexConstants.GPX_TRAVEL_DIR + gpxName);
				MapMarkersGroup search = getMapMarkerGroupById(getMarkerGroupId(path), ItineraryType.TRACK);
				if (search == null) {
					MapMarkersGroup group = createGPXMarkerGroup(path);
					group.setDisabled(true);
					res.add(group);
				}
			}
		}
		return res;
	}

	@Nullable
	public MapMarker getMapMarker(WptPt wptPt) {
		for (MapMarker marker : getAllMarkers()) {
			if (marker.wptPt == wptPt) {
				return marker;
			}
		}
		return null;
	}

	@NonNull
	public Map<WptPt, MapMarker> getWptPtMarkers() {
		Map<WptPt, MapMarker> markers = new IdentityHashMap<>();
		for (MapMarker marker : getAllMarkers()) {
			if (marker.wptPt != null) {
				markers.putIfAbsent(marker.wptPt, marker);
			}
		}
		return markers;
	}

	@Nullable
	public MapMarker getMapMarker(FavouritePoint favouritePoint) {
		for (MapMarker marker : getAllMarkers()) {
			if (marker.favouritePoint == favouritePoint) {
				return marker;
			}
		}
		return null;
	}

	@Nullable
	public MapMarker getMapMarker(@NonNull LatLon latLon) {
		for (MapMarker marker : getAllMarkers()) {
			if (latLon.equals(marker.point)) {
				return marker;
			}
		}
		return null;
	}

	@Nullable
	public MapMarker getMapMarker(@NonNull String id) {
		for (MapMarker marker : getAllMarkers()) {
			if (Algorithms.stringsEqual(marker.id, id)) {
				return marker;
			}
		}
		return null;
	}

	private List<MapMarker> getAllMarkers() {
		List<MapMarker> res = new ArrayList<>(mapMarkers);
		res.addAll(mapMarkersHistory);
		return res;
	}

	@Nullable
	public MapMarker getMapMarker(@NonNull String mapObjectName, @NonNull LatLon latLon) {
		for (MapMarker marker : mapMarkers) {
			if (marker.mapObjectName != null
					&& marker.point != null
					&& marker.mapObjectName.equals(mapObjectName)
					&& MapUtils.getDistance(latLon, marker.point) < 15) {
				return marker;
			}
		}
		return null;
	}

	public void moveMapMarkerToHistory(MapMarker marker) {
		if (marker != null) {
			cancelPointAddressRequests(marker.point);
			marker.history = true;
			marker.visitedDate = System.currentTimeMillis();
			markersDbHelper.moveMarkerToHistory(marker);
			removeFromMapMarkersList(marker);
			addToMapMarkersHistoryList(marker);
			sortMarkersHistory();
			syncPassedPoints();
			saveGroups(true);
		}
	}

	public void addMarker(MapMarker marker) {
		if (marker != null) {
			markersDbHelper.addMarker(marker);
			if (marker.history) {
				addToMapMarkersHistoryList(marker);
				sortMarkersHistory();
			} else {
				addToMapMarkersList(marker);
			}
			addMarkerToGroup(marker);
			saveGroups(true);
		}
	}

	public void restoreMarkerFromHistory(MapMarker marker, int position) {
		if (marker != null) {
			markersDbHelper.restoreMapMarkerFromHistory(marker);
			removeFromMapMarkersHistoryList(marker);
			marker.history = false;
			addToMapMarkersList(position, marker);
			sortMarkersHistory();
			syncPassedPoints();
			saveGroups(true);
		}
	}

	public void restoreMarkersFromHistory(List<MapMarker> markers) {
		if (markers != null) {
			for (MapMarker marker : markers) {
				markersDbHelper.restoreMapMarkerFromHistory(marker);
				marker.history = false;
			}
			removeFromMapMarkersHistoryList(markers);
			addToMapMarkersList(markers);
			sortMarkersHistory();
			updateGroups();
			syncPassedPoints();
			saveGroups(true);
		}
	}

	public void removeMarker(MapMarker marker) {
		removeMarker(marker, true);
	}

	public void removeMarkers(List<MapMarker> mapMarkers) {
		for (MapMarker marker : mapMarkers) {
			removeMarker(marker, false);
		}
		saveGroups(true);
	}

	private void removeMarker(MapMarker marker, boolean save) {
		if (marker != null) {
			markersDbHelper.removeMarker(marker);
			if (marker.history) {
				removeFromMapMarkersHistoryList(marker);
			} else {
				removeFromMapMarkersList(marker);
			}
			removeMarkerFromGroup(marker);
			if (save) {
				saveGroups(true);
			}
		}
	}

	@Nullable
	public MapMarker getFirstMapMarker() {
		return mapMarkers.size() > 0 ? mapMarkers.get(0) : null;
	}

	public void deselectAllActiveMarkers() {
		for (MapMarker m : mapMarkers) {
			if (m.selected) {
				m.selected = false;
				markersDbHelper.updateMarker(m);
			}
		}
	}

	public void selectAllActiveMarkers() {
		for (MapMarker m : mapMarkers) {
			if (!m.selected) {
				m.selected = true;
				markersDbHelper.updateMarker(m);
			}
		}
	}

	public List<MapMarker> getSelectedMarkers() {
		List<MapMarker> list = new ArrayList<>();
		for (MapMarker m : mapMarkers) {
			if (m.selected) {
				list.add(m);
			}
		}
		return list;
	}

	public int getSelectedMarkersCount() {
		int res = 0;
		for (MapMarker m : mapMarkers) {
			if (m.selected) {
				res++;
			}
		}
		return res;
	}

	public void addSelectedMarkersToTop(@NonNull List<MapMarker> markers) {
		List<MapMarker> markersToRemove = new ArrayList<>();
		for (MapMarker m : mapMarkers) {
			if (m.selected) {
				if (!markers.contains(m)) {
					return;
				}
				markersToRemove.add(m);
			}
		}
		if (markersToRemove.size() != markers.size()) {
			return;
		}
		removeFromMapMarkersList(markersToRemove);
		addToMapMarkersList(0, markers);
		saveGroups(false);
	}

	public List<LatLon> getSelectedMarkersLatLon() {
		List<LatLon> list = new ArrayList<>();
		for (MapMarker m : this.mapMarkers) {
			if (m.selected) {
				list.add(m.point);
			}
		}
		return list;
	}

	public void reverseActiveMarkersOrder() {
		cancelAddressRequests();
		Collections.reverse(mapMarkers);
		saveGroups(false);
	}

	public void moveAllActiveMarkersToHistory() {
		cancelAddressRequests();
		long timestamp = System.currentTimeMillis();
		markersDbHelper.moveAllActiveMarkersToHistory(timestamp);
		for (MapMarker marker : mapMarkers) {
			marker.visitedDate = timestamp;
			marker.history = true;
		}
		addToMapMarkersHistoryList(mapMarkers);
		mapMarkers = new ArrayList<>();
		sortMarkersHistory();
		updateGroups();
		syncPassedPoints();
		saveGroups(true);
	}

	public void addMapMarker(@NonNull LatLon point,
	                         @Nullable PointDescription historyName,
	                         @Nullable String mapObjectName) {
		addMapMarkers(Collections.singletonList(point),
				Collections.singletonList(historyName),
				Collections.singletonList(mapObjectName));
	}

	public void addMapMarkers(@NonNull List<LatLon> points,
	                          @NonNull List<PointDescription> historyNames,
	                          @Nullable List<String> mapObjNames) {
		if (!points.isEmpty()) {
			ctx.getSettings().SHOW_MAP_MARKERS.set(true);
			int colorIndex = -1;
			List<MapMarker> addedMarkers = new ArrayList<>();
			for (int i = 0; i < points.size(); i++) {
				LatLon point = points.get(i);
				PointDescription historyName = historyNames.get(i);
				String mapObjName = mapObjNames == null ? null : mapObjNames.get(i);
				PointDescription pointDescription = historyName != null
						? historyName : new PointDescription(PointDescription.POINT_TYPE_LOCATION, "");
				if (pointDescription.isLocation() && Algorithms.isEmpty(pointDescription.getName())) {
					pointDescription.setName(PointDescription.getSearchAddressStr(ctx));
				}
				colorIndex = getNextMarkerColorIndex(colorIndex);

				MapMarker marker = new MapMarker(point, pointDescription, colorIndex);
				marker.mapObjectName = mapObjName;

				addedMarkers.add(marker);
				markersDbHelper.addMarker(marker);
				if (marker.history) {
					addToMapMarkersHistoryList(marker);
					sortMarkersHistory();
				} else {
					addToMapMarkersList(0, marker);
				}
				lookupAddress(marker);
			}
			addMarkersToGroups(addedMarkers);
		}
	}

	public int getNextMarkerColorIndex(int colorIndex) {
		if (colorIndex == -1) {
			if (!mapMarkers.isEmpty()) {
				colorIndex = (mapMarkers.get(0).colorIndex + 1) % MAP_MARKERS_COLORS_COUNT;
			} else {
				colorIndex = 0;
			}
		} else {
			colorIndex = (colorIndex + 1) % MAP_MARKERS_COLORS_COUNT;
		}
		return colorIndex;
	}

	public void updateMapMarker(MapMarker marker, boolean save) {
		if (marker != null) {
			markersDbHelper.updateMarker(marker);
			if (save) {
				saveGroups(true);
			}
		}
	}

	public void moveMarkerToTop(MapMarker marker) {
		int i = mapMarkers.indexOf(marker);
		if (i != -1 && mapMarkers.size() > 1) {
			removeFromMapMarkersList(marker);
			addToMapMarkersList(0, marker);
			saveGroups(true);
		}
	}

	public void moveMapMarker(MapMarker marker, LatLon latLon) {
		if (marker != null) {
			LatLon point = new LatLon(latLon.getLatitude(), latLon.getLongitude());
			int index = mapMarkers.indexOf(marker);
			if (index != -1) {
				mapMarkers.get(index).point = point;
			}
			marker.point = point;
			markersDbHelper.updateMarker(marker);
			saveGroups(true);
			lookupAddress(marker);
		}
	}

	public void addSyncListener(OnGroupSyncedListener listener) {
		syncListeners.add(listener);
	}

	public void removeSyncListener(OnGroupSyncedListener listener) {
		syncListeners.remove(listener);
	}

	public void addListener(MapMarkerChangedListener l) {
		if (!listeners.contains(l)) {
			listeners.add(l);
		}
	}

	public void removeListener(MapMarkerChangedListener l) {
		listeners.remove(l);
	}

	private void notifyMarkerChanged(MapMarker marker) {
		ctx.runInUIThread(() -> {
			for (MapMarkerChangedListener l : listeners) {
				l.onMapMarkerChanged(marker);
			}
		});
	}

	private void notifyMarkersChanged() {
		ctx.runInUIThread(() -> {
			for (MapMarkerChangedListener l : listeners) {
				l.onMapMarkersChanged();
			}
		});
	}

	private void syncPassedPoints() {
		Set<GpxFile> gpxFiles = new HashSet<>();
		boolean shouldSaveFavourites = syncPassedPoints(mapMarkers, gpxFiles);
		shouldSaveFavourites |= syncPassedPoints(mapMarkersHistory, gpxFiles);

		if (shouldSaveFavourites) {
			ctx.getFavoritesHelper().saveCurrentPointsIntoFile(true);
		}
		for (GpxFile gpxFile : gpxFiles) {
			SaveGpxHelper.saveGpx(gpxFile);
		}
		if (!gpxFiles.isEmpty()) {
			updateTrackMarkersModifiedTime();
		}
	}

	private boolean syncPassedPoints(List<MapMarker> markers, Set<GpxFile> gpxFiles) {
		boolean shouldSaveFavourites = false;
		for (MapMarker marker : markers) {
			if (marker.favouritePoint != null) {
				shouldSaveFavourites |= syncFavouritesPassedPoints(marker);
			} else if (marker.wptPt != null) {
				syncGpxPassedPoints(marker, gpxFiles);
			}
		}
		return shouldSaveFavourites;
	}

	private boolean syncFavouritesPassedPoints(MapMarker marker) {
		boolean passedPoint = marker.favouritePoint.getVisitedDate() != 0;
		if (marker.history && !passedPoint) {
			return ctx.getFavoritesHelper().favouritePassed(marker.favouritePoint, true, false);
		} else if (!marker.history && passedPoint) {
			return ctx.getFavoritesHelper().favouritePassed(marker.favouritePoint, false, false);
		}
		return false;
	}

	private void syncGpxPassedPoints(MapMarker marker, Set<GpxFile> gpxFiles) {
		GpxSelectionHelper gpxHelper = ctx.getSelectedGpxHelper();
		File file = ctx.getAppPath(IndexConstants.GPX_INDEX_DIR + marker.groupKey);
		if (file.exists()) {
			SelectedGpxFile selectedGpxFile = gpxHelper.getSelectedFileByPath(file.getAbsolutePath());
			if (selectedGpxFile != null) {
				boolean passedPoint = marker.wptPt.getExtensionsToWrite().containsKey(VISITED_DATE);
				if (marker.history && !passedPoint) {
					marker.wptPt.getExtensionsToWrite().put(VISITED_DATE, GpxUtilities.INSTANCE.formatTime(System.currentTimeMillis()));
					gpxFiles.add(selectedGpxFile.getGpxFile());
				} else if (!marker.history && passedPoint) {
					marker.wptPt.getExtensionsToWrite().remove(VISITED_DATE);
					gpxFiles.add(selectedGpxFile.getGpxFile());
				}
			}
		}
	}

	// ---------------------------------------------------------------------------------------------

	// accessors to active markers:

	private void addToMapMarkersList(MapMarker marker) {
		addToMapMarkersList(mapMarkers.size(), marker);
	}

	private void addToMapMarkersList(List<MapMarker> markers) {
		addToMapMarkersList(mapMarkers.size(), markers);
	}

	private void addToMapMarkersList(int position, MapMarker marker) {
		List<MapMarker> copy = new ArrayList<>(mapMarkers);
		copy.add(position, marker);
		mapMarkers = copy;
	}

	private void addToMapMarkersList(int position, List<MapMarker> markers) {
		List<MapMarker> copy = new ArrayList<>(mapMarkers);
		copy.addAll(position, markers);
		mapMarkers = copy;
	}

	private void removeFromMapMarkersList(MapMarker marker) {
		mapMarkers = CollectionUtils.removeFromList(mapMarkers, marker);
	}

	private void removeFromMapMarkersList(List<MapMarker> markers) {
		mapMarkers = CollectionUtils.removeAllFromList(mapMarkers, markers);
	}

	// accessors to history markers:

	private void addToMapMarkersHistoryList(MapMarker marker) {
		mapMarkersHistory = CollectionUtils.addToList(mapMarkersHistory, marker);
	}

	private void addToMapMarkersHistoryList(List<MapMarker> markers) {
		mapMarkersHistory = CollectionUtils.addAllToList(mapMarkersHistory, markers);
	}

	private void removeFromMapMarkersHistoryList(MapMarker marker) {
		mapMarkersHistory = CollectionUtils.removeFromList(mapMarkersHistory, marker);
	}

	private void removeFromMapMarkersHistoryList(List<MapMarker> markers) {
		mapMarkersHistory = CollectionUtils.removeAllFromList(mapMarkersHistory, markers);
	}

	// accessors to markers groups:

	private void addToGroupsList(MapMarkersGroup group) {
		mapMarkersGroups = CollectionUtils.addToList(mapMarkersGroups, group);
	}

	private void removeFromGroupsList(MapMarkersGroup group) {
		mapMarkersGroups = CollectionUtils.removeFromList(mapMarkersGroups, group);
	}

	// ---------------------------------------------------------------------------------------------

	public interface MapMarkerChangedListener {
		void onMapMarkerChanged(MapMarker mapMarker);

		void onMapMarkersChanged();
	}

	protected void runGroupSynchronization(MapMarkersGroup group) {
		List<MapMarker> existingMarkers = new ArrayList<>();
		List<MapMarker> groupMarkers = new ArrayList<>(group.getMarkers());
		if (group.getType() == ItineraryType.FAVOURITES) {
			syncFavouriteGroup(group, existingMarkers);
		} else if (group.getType() == ItineraryType.TRACK) {
			syncTrackGroup(group, existingMarkers);
		} else if (group.getType() == ItineraryType.MARKERS) {
			existingMarkers.addAll(markersDbHelper.getActiveMarkers());
			existingMarkers.addAll(markersDbHelper.getMarkersHistory());
		} else {
			throw new IllegalArgumentException("Unsupported ItineraryType: " + group.getType());
		}
		updateGroupMarkers(group, groupMarkers, existingMarkers);
		removeOldMarkersIfPresent(groupMarkers);
	}

	private void syncFavouriteGroup(@NonNull MapMarkersGroup group, @NonNull List<MapMarker> existingMarkers) {
		FavoriteGroup favGroup = ctx.getFavoritesHelper().getGroup(group.getId());
		if (favGroup == null) {
			removeFromGroupsList(group);
			return;
		}
		group.setVisible(favGroup.isVisible());
		if (!group.isVisible() || group.isDisabled()) {
			removeGroupActiveMarkers(group, true);
			return;
		}
		int colorIndex = -1;
		List<FavouritePoint> points = new ArrayList<>(favGroup.getPoints());
		for (FavouritePoint point : points) {
			if (colorIndex == -1) {
				colorIndex = mapMarkers.isEmpty() ? 0 : (mapMarkers.get(0).colorIndex + 1) % MAP_MARKERS_COLORS_COUNT;
			} else {
				colorIndex = (colorIndex + 1) % MAP_MARKERS_COLORS_COUNT;
			}
			MapMarker mapMarker = ItineraryDataHelper.fromFavourite(ctx, point, group);
			mapMarker.colorIndex = colorIndex;
			existingMarkers.add(mapMarker);
		}
	}

	private void syncTrackGroup(@NonNull MapMarkersGroup group, @NonNull List<MapMarker> existingMarkers) {
		GpxSelectionHelper gpxHelper = ctx.getSelectedGpxHelper();
		File file = ctx.getAppPath(IndexConstants.GPX_INDEX_DIR + group.getId());
		if (!file.exists() || !file.isFile()) {
			removeFromGroupsList(group);
			return;
		}

		SelectedGpxFile selectedGpxFile = gpxHelper.getSelectedFileByPath(file.getAbsolutePath());
		GpxFile gpx = selectedGpxFile == null ? null : selectedGpxFile.getGpxFile();
		group.setVisible(gpx != null || group.isVisibleUntilRestart());
		if (gpx == null || group.isDisabled()) {
			removeGroupActiveMarkers(group, true);
			return;
		}
		int colorIndex = -1;
		boolean addAll = group.getWptCategories() == null || group.getWptCategories().isEmpty();
		List<WptPt> gpxPoints = new ArrayList<>(gpx.getPointsList());
		for (WptPt wptPt : gpxPoints) {
			if (addAll || group.getWptCategories().contains(wptPt.getCategory())
					|| (wptPt.getCategory() == null && group.getWptCategories().contains(""))) {
				if (colorIndex == -1) {
					colorIndex = mapMarkers.isEmpty() ? 0 : (mapMarkers.get(0).colorIndex + 1) % MAP_MARKERS_COLORS_COUNT;
				} else {
					colorIndex = (colorIndex + 1) % MAP_MARKERS_COLORS_COUNT;
				}
				MapMarker mapMarker = ItineraryDataHelper.fromWpt(ctx, wptPt, group);
				mapMarker.colorIndex = colorIndex;
				existingMarkers.add(mapMarker);
			}
		}
	}

	private void updateGroupMarkers(@NonNull MapMarkersGroup group, @NonNull List<MapMarker> groupMarkers, @NonNull List<MapMarker> markers) {
		for (MapMarker marker : markers) {
			MapMarker savedMarker = getMapMarker(marker.id);
			if (savedMarker != null) {
				boolean historyChanged = savedMarker.history != marker.history;
				if (historyChanged) {
					if (marker.history) {
						removeFromMapMarkersList(savedMarker);
						addToMapMarkersHistoryList(savedMarker);
					} else {
						removeFromMapMarkersHistoryList(savedMarker);
						addToMapMarkersList(savedMarker);
					}
				}
				savedMarker.copyParams(marker);
			} else {
				if (marker.history) {
					addToMapMarkersHistoryList(marker);
				} else {
					addToMapMarkersList(marker);
				}
				group.getMarkers().add(marker);
			}
			Iterator<MapMarker> iterator = groupMarkers.iterator();
			while (iterator.hasNext()) {
				if (Algorithms.stringsEqual(iterator.next().id, marker.id)) {
					iterator.remove();
				}
			}
		}
	}

	private void removeOldMarkersIfPresent(List<MapMarker> markers) {
		if (!markers.isEmpty()) {
			boolean save = false;
			for (MapMarker marker : markers) {
				if (!marker.history) {
					removeMarker(marker, false);
					save = true;
				}
			}
			if (save) {
				saveGroups(true);
			}
		}
	}
}