package net.osmand.plus.views.layers;

import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.IndexConstants;
import net.osmand.binary.BinaryMapDataObject;
import net.osmand.data.RotatedTileBox;
import net.osmand.map.OsmandRegions;
import net.osmand.map.WorldRegion;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.download.DownloadActivityType;
import net.osmand.plus.download.DownloadIndexesThread;
import net.osmand.plus.download.DownloadResources;
import net.osmand.plus.download.IndexItem;
import net.osmand.plus.download.local.LocalItem;
import net.osmand.plus.download.local.LocalItemType;
import net.osmand.plus.download.local.LocalItemUtils;
import net.osmand.plus.download.ui.ActivateRegionCard;
import net.osmand.plus.download.ui.DownloadRegionCard;
import net.osmand.plus.download.ui.RegionBorder;
import net.osmand.plus.download.ui.RegionCard;
import net.osmand.plus.routepreparationmenu.MapRouteInfoMenu;
import net.osmand.plus.resources.ResourceManager;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.views.OsmandMapTileView;
import net.osmand.util.Algorithms;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MapSuggestionController {

	private static final int MIN_ZOOM_TO_SHOW_CARD = 9;
	private static final int SWITCH_IN_MOTION_MS = 300;
	private static final int MAP_STOPPED_MS = 400;
	private static final int STOPPED_SWITCH_DEPTH_DP = 16;

	private final OsmandApplication app;
	private final OsmandMapTileView view;
	private final OsmandRegions osmandRegions;
	private final ResourceManager resourceManager;
	private final ExecutorService executor = Executors.newSingleThreadExecutor();

	private final Set<String> closedRegions = new HashSet<>();
	private Request lastRequest;
	private Request lastDrawn;
	private boolean running;
	private Suggestion suggestion;
	private Suggestion candidate;
	private long candidateTime;
	private long lastMoveTime;
	private boolean switchAtOnce;
	private RegionCard card;
	private boolean refreshPending;

	public record RegionsInBox(@NonNull List<BinaryMapDataObject> regions, int left, int top, int right, int bottom) {

		public boolean contains(int x31, int y31) {
			return x31 >= left && x31 <= right && y31 >= top && y31 <= bottom;
		}
	}

	private record Request(int x31, int y31, int zoom, @Nullable RegionsInBox regionsInBox) {

		public boolean isSamePosition(@Nullable Request other) {
			return other != null && x31 == other.x31 && y31 == other.y31 && zoom == other.zoom;
		}
	}

	private record Suggestion(@NonNull WorldRegion region, @NonNull RegionBorder border,
	                          @Nullable IndexItem indexItem, @Nullable LocalItem localItem) {

		@NonNull
		public Object getItem() {
			return indexItem != null ? indexItem : localItem.getFile();
		}

		public boolean isSame(@NonNull Suggestion other) {
			return getItem().equals(other.getItem());
		}
	}

	public MapSuggestionController(@NonNull OsmandMapTileView view) {
		this.view = view;
		this.app = view.getApplication();
		this.osmandRegions = app.getRegions();
		this.resourceManager = app.getResourceManager();
	}

	public void onMapDrawn(@NonNull RotatedTileBox tileBox, @Nullable RegionsInBox regionsInBox) {
		Request request = new Request(tileBox.getCenter31X(), tileBox.getCenter31Y(), tileBox.getZoom(), regionsInBox);
		if (!request.isSamePosition(lastDrawn)) {
			lastDrawn = request;
			lastMoveTime = SystemClock.uptimeMillis();
		}
		if (!running && !request.equals(lastRequest)) {
			lastRequest = request;
			findSuggestion(request);
		}
		if (candidate != suggestion) {
			if (shouldSwitch(tileBox)) {
				suggestion = candidate;
			} else if (!isMapStopped() && !refreshPending) {
				refreshPending = true;
				app.runInUIThread(() -> {
					refreshPending = false;
					view.refreshMap();
				}, MAP_STOPPED_MS);
			}
		}
		updateCard();
		if (card != null) {
			card.place(tileBox);
		}
	}

	private boolean shouldSwitch(@NonNull RotatedTileBox tileBox) {
		boolean stopped = isMapStopped();
		if (stopped && (candidate == null || suggestion == null
				|| !suggestion.border.contains31(tileBox.getCenter31X(), tileBox.getCenter31Y()))) {
			return true;
		}
		float depth = candidate != null ? candidate.border.getDepth(tileBox) : -suggestion.border.getDepth(tileBox);
		if (stopped) {
			return depth >= AndroidUtils.dpToPx(app, STOPPED_SWITCH_DEPTH_DP);
		}
		return SystemClock.uptimeMillis() - candidateTime >= SWITCH_IN_MOTION_MS
				&& depth >= AndroidUtils.dpToPx(app, RegionCard.SWITCH_DEPTH_DP);
	}

	private boolean isMapStopped() {
		return SystemClock.uptimeMillis() - lastMoveTime >= MAP_STOPPED_MS;
	}

	private void setCandidate(@Nullable Suggestion found) {
		if (candidate != found && (candidate == null || found == null || !candidate.isSame(found))) {
			candidate = found != null && suggestion != null && suggestion.isSame(found) ? suggestion : found;
			candidateTime = SystemClock.uptimeMillis();
		}
	}

	public void onMapsChanged() {
		app.runInUIThread(() -> {
			lastRequest = null;
			switchAtOnce = true;
			if (card != null) {
				card.update();
			}
			view.refreshMap();
		});
	}

	public void onDownloadProgress() {
		if (card != null) {
			card.update();
		}
	}

	private void findSuggestion(@NonNull Request request) {
		if (request.zoom < MIN_ZOOM_TO_SHOW_CARD || !app.getSettings().SHOW_SUGGEST_MAP_DIALOG.get()) {
			candidate = null;
			suggestion = null;
			return;
		}
		Suggestion current = suggestion;
		boolean atOnce = switchAtOnce;
		switchAtOnce = false;
		running = true;
		executor.execute(() -> {
			Suggestion found = calculateSuggestion(request, current);
			app.runInUIThread(() -> {
				running = false;
				if (lastRequest == null || lastRequest.zoom >= MIN_ZOOM_TO_SHOW_CARD) {
					setCandidate(found);
					if (atOnce) {
						suggestion = candidate;
					}
				}
				view.refreshMap();
			});
		});
	}

	@Nullable
	private Suggestion calculateSuggestion(@NonNull Request request, @Nullable Suggestion current) {
		if (hasAnyDownloadedActiveMap(request)) {
			return null;
		}
		RegionsInBox regionsInBox = request.regionsInBox;
		if (regionsInBox == null || !regionsInBox.contains(request.x31, request.y31)) {
			return current != null && current.border.contains31(request.x31, request.y31) ? current : null;
		}
		List<BinaryMapDataObject> objects = osmandRegions.filterQueryResultsByPoint(
				regionsInBox.regions, request.x31, request.y31);
		Map<WorldRegion, BinaryMapDataObject> deactivated = new LinkedHashMap<>();
		Map<WorldRegion, BinaryMapDataObject> downloadable = new LinkedHashMap<>();
		collectSuggestions(objects, deactivated, downloadable);

		boolean activate = !deactivated.isEmpty();
		WorldRegion region = fetchSmallestWorldRegion(activate ? deactivated : downloadable);
		if (region == null || Algorithms.isEmpty(region.getLocaleName())) {
			return null;
		}
		LocalItem localItem = activate ? findBackupedLocalItem(region) : null;
		IndexItem indexItem = activate ? null : findIndexItem(region);
		if (localItem == null && indexItem == null) {
			return null;
		}
		List<BinaryMapDataObject> polygons = new ArrayList<>();
		for (BinaryMapDataObject object : objects) {
			if (Algorithms.stringsEqual(osmandRegions.getDownloadName(object), region.getRegionDownloadName())) {
				polygons.add(object);
			}
		}
		return new Suggestion(region, new RegionBorder(polygons), indexItem, localItem);
	}

	private void updateCard() {
		MapActivity mapActivity = view.getMapActivity();
		boolean show = mapActivity != null && suggestion != null && shouldShowCard(mapActivity, suggestion);
		if (card != null && (!show || !card.isActual(mapActivity, suggestion.getItem()))) {
			card.hide();
			card = null;
		}
		if (show && card == null) {
			card = createCard(mapActivity, suggestion);
			card.show();
		}
	}

	@NonNull
	private RegionCard createCard(@NonNull MapActivity mapActivity, @NonNull Suggestion suggestion) {
		WorldRegion region = suggestion.region;
		Runnable onClose = () -> {
			closedRegions.add(region.getRegionId());
			updateCard();
		};
		if (suggestion.localItem != null) {
			return new ActivateRegionCard(mapActivity, region, suggestion.border, suggestion.localItem,
					this::onMapsChanged, onClose);
		}
		return new DownloadRegionCard(mapActivity, region, suggestion.border, suggestion.indexItem, onClose);
	}

	private boolean shouldShowCard(@NonNull MapActivity mapActivity, @NonNull Suggestion suggestion) {
		return (suggestion.indexItem == null || !suggestion.indexItem.isDownloaded())
				&& !closedRegions.contains(suggestion.region.getRegionId())
				&& mapActivity.getWidgetsVisibilityHelper().shouldShowSuggestMapBanner()
				&& !MapRouteInfoMenu.chooseRoutesVisible
				&& !MapRouteInfoMenu.waypointsVisible
				&& !mapActivity.getContextMenu().isVisible()
				&& !app.getRoutingHelper().isFollowingMode()
				&& !app.getRoutingHelper().isRoutePlanningMode();
	}

	private boolean hasAnyDownloadedActiveMap(@NonNull Request request) {
		DownloadResources indexes = app.getDownloadThread().getIndexes();
		return !indexes.getExternalMapFileNamesAt(request.x31, request.y31, false).isEmpty();
	}

	private void collectSuggestions(@NonNull List<BinaryMapDataObject> currentObjects,
	                                @NonNull Map<WorldRegion, BinaryMapDataObject> deactivated,
	                                @NonNull Map<WorldRegion, BinaryMapDataObject> downloadable) {
		for (int i = 0; i < currentObjects.size(); i++) {
			BinaryMapDataObject o = currentObjects.get(i);
			String fullName = osmandRegions.getFullName(o);
			WorldRegion regionData = osmandRegions.getRegionData(fullName);
			if (regionData != null && regionData.isRegionMapDownload()) {
				String downloadName = regionData.getRegionDownloadName();
				if (downloadName != null) {
					if (resourceManager.checkIfObjectBackuped(downloadName)) {
						deactivated.put(regionData, o);
					} else if (!resourceManager.checkIfObjectDownloaded(downloadName)) {
						downloadable.put(regionData, o);
					} else {
						deactivated.clear();
						downloadable.clear();
						return;
					}
				}
			}
		}
	}

	@Nullable
	private WorldRegion fetchSmallestWorldRegion(@NonNull Map<WorldRegion, BinaryMapDataObject> mapObjects) {
		Map.Entry<WorldRegion, BinaryMapDataObject> entry = app.getRegions().getSmallestBinaryMapDataObjectAt(mapObjects);
		return entry != null ? entry.getKey() : null;
	}

	@Nullable
	private LocalItem findBackupedLocalItem(@NonNull WorldRegion regionData) {
		String regionName = regionData.getRegionDownloadName();
		String mapFileName = ResourceManager.getMapFileName(regionName);
		String roadMapFileName = ResourceManager.getRoadMapFileName(regionName);

		LocalItem localItem = findBackupedLocalItem(mapFileName);
		return localItem != null ? localItem : findBackupedLocalItem(roadMapFileName);
	}

	@Nullable
	private LocalItem findBackupedLocalItem(@NonNull String fileName) {
		File backupDir = app.getAppPath(IndexConstants.BACKUP_INDEX_DIR);
		File file = new File(backupDir, fileName);
		if (file.exists()) {
			LocalItemType type = LocalItemUtils.getItemType(app, file);
			if (type != null) {
				LocalItem localItem = new LocalItem(file, type);
				LocalItemUtils.updateItem(app, localItem);
				return localItem;
			}
		}
		return null;
	}

	@Nullable
	private IndexItem findIndexItem(@Nullable WorldRegion regionData) {
		IndexItem indexItem = null;
		DownloadIndexesThread downloadThread = app.getDownloadThread();
		DownloadResources indexes = downloadThread.getIndexes();
		if (regionData != null) {
			List<IndexItem> indexItems = indexes.getIndexItems(regionData);
			if (indexItems.isEmpty()) {
				if (!indexes.isDownloadedFromInternet && app.getSettings().isInternetConnectionAvailable()) {
					downloadThread.runReloadIndexFilesSilent();
				}
			} else {
				for (IndexItem item : indexItems) {
					if (item.getType() == DownloadActivityType.NORMAL_FILE
							&& !item.isDownloaded()) {
						indexItem = item;
						break;
					}
				}
			}
		}
		return indexItem;
	}
}
