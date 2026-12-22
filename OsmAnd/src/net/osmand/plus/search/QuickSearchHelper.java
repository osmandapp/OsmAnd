package net.osmand.plus.search;

import static net.osmand.osm.MapPoiTypes.OSM_WIKI_CATEGORY;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.CollatorStringMatcher.StringMatcherMode;
import net.osmand.binary.BinaryMapIndexReader;
import net.osmand.binary.BinaryMapIndexReaderStats.SearchStat;
import net.osmand.data.Amenity;
import net.osmand.data.Building;
import net.osmand.data.City;
import net.osmand.data.City.CityType;
import net.osmand.data.FavouritePoint;
import net.osmand.data.LatLon;
import net.osmand.data.MapObject;
import net.osmand.data.PointDescription;
import net.osmand.data.Street;
import net.osmand.map.OsmandRegions;
import net.osmand.map.WorldRegion;
import net.osmand.osm.AbstractPoiType;
import net.osmand.osm.MapPoiTypes;
import net.osmand.osm.PoiCategory;
import net.osmand.osm.PoiType;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.download.DownloadActivityType;
import net.osmand.plus.download.DownloadIndexesThread;
import net.osmand.plus.download.DownloadResourceGroup;
import net.osmand.plus.download.DownloadResourceGroupType;
import net.osmand.plus.download.DownloadResources;
import net.osmand.plus.download.IndexItem;
import net.osmand.plus.myplaces.favorites.FavoriteGroup;
import net.osmand.plus.myplaces.favorites.FavouritesHelper;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.poi.NominatimPoiFilter;
import net.osmand.plus.poi.PoiFiltersHelper;
import net.osmand.plus.poi.PoiUIFilter;
import net.osmand.plus.resources.ResourceManager.ResourceListener;
import net.osmand.plus.search.dialogs.QuickSearchDialogFragment;
import net.osmand.plus.search.history.HistoryEntry;
import net.osmand.plus.search.history.SearchHistoryHelper;
import net.osmand.plus.search.listitems.QuickSearchListItem;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.shared.SharedUtil;
import net.osmand.plus.track.data.GPXInfo;
import net.osmand.plus.track.helpers.GpxUiHelper;
import net.osmand.plus.track.helpers.SelectedGpxFile;
import net.osmand.plus.views.mapwidgets.TopToolbarController;
import net.osmand.plus.views.mapwidgets.TopToolbarController.TopToolbarControllerType;
import net.osmand.search.AmenitySearcher;
import net.osmand.search.SearchUICore;
import net.osmand.search.SearchUICore.SearchResultCollection;
import net.osmand.search.SearchUICore.SearchResultMatcher;
import net.osmand.search.core.CustomSearchPoiFilter;
import net.osmand.search.core.ObjectType;
import net.osmand.search.core.SearchCoreFactory;
import net.osmand.search.core.SearchCoreFactory.SearchBaseAPI;
import net.osmand.search.core.SearchPhrase;
import net.osmand.search.core.SearchPhrase.NameStringMatcher;
import net.osmand.search.core.SearchResult;
import net.osmand.search.core.SearchSettings;
import net.osmand.shared.gpx.GpxDataItem;
import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.util.Algorithms;
import net.osmand.util.SearchAlgorithms;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;


public class QuickSearchHelper implements ResourceListener {

	public static final int SEARCH_FAVORITE_API_PRIORITY = 150;
	public static final int SEARCH_FAVORITE_API_CATEGORY_PRIORITY = 150;
	public static final int SEARCH_FAVORITE_OBJECT_PRIORITY = 150;
	public static final int SEARCH_FAVORITE_CATEGORY_PRIORITY = 151;
	public static final int SEARCH_WPT_API_PRIORITY = 150;
	public static final int SEARCH_WPT_OBJECT_PRIORITY = 152;
	public static final int SEARCH_TRACK_API_PRIORITY = 150;
	public static final int SEARCH_TRACK_OBJECT_PRIORITY = 153;
	public static final int SEARCH_GPX_MAX_RESULTS = 7;
	public static final int SEARCH_GPX_MAX_RESULTS_PER_TYPE = 4;
	public static final int SEARCH_INDEX_ITEM_API_PRIORITY = 150;
	public static final int SEARCH_INDEX_ITEM_PRIORITY = 150;
	public static final int SEARCH_HISTORY_API_PRIORITY = 150;
	public static final int SEARCH_HISTORY_OBJECT_PRIORITY = 154;
	public static final int SEARCH_ONLINE_API_PRIORITY = 500;
	public static final int SEARCH_ONLINE_AMENITY_PRIORITY = 500;
	// maps around the search location the spatial search reads
	private static final int SPATIAL_SEARCH_MAPS_RADIUS = 100_000;

	private final OsmandApplication app;
	private final SearchUICore core;
	private SearchResultCollection resultCollection;
	private List<QuickSearchListItem> spatialItemsOnMap;
	private boolean mapsIndexed;
	private boolean spatialSearch;
	private List<String> mapsWithoutSpatialSearch = Collections.emptyList();

	public QuickSearchHelper(OsmandApplication app) {
		this.app = app;
		OsmandSettings settings = app.getSettings();
		core = new SearchUICore(app.getPoiTypes(), settings.MAP_PREFERRED_LOCALE.get(),
				settings.MAP_TRANSLITERATE_NAMES.get(), () -> settings.isInternetConnectionAvailable());
		app.getResourceManager().addResourceListener(this);
		applySearchStatSetting(core.getSearchSettings());
	}

	public SearchUICore getCore() {
		if (mapsIndexed) {
			mapsIndexed = false;
			setRepositoriesForSearchUICore(app);
		}
		return core;
	}

	public SearchResultCollection getResultCollection() {
		return resultCollection;
	}

	public void setResultCollection(SearchResultCollection resultCollection) {
		this.resultCollection = resultCollection;
	}

	@Nullable
	public List<QuickSearchListItem> getSpatialItemsOnMap() {
		return spatialItemsOnMap;
	}

	public void setSpatialItemsOnMap(@Nullable List<QuickSearchListItem> spatialItemsOnMap) {
		this.spatialItemsOnMap = spatialItemsOnMap;
	}

	public void initSearchUICore() {
		mapsIndexed = false;
		setRepositoriesForSearchUICore(app);
		core.clearAPIs();
		core.resetSearch();
		resultCollection = null;
		spatialSearch = useSpatialTextSearch();
		core.init(spatialSearch);

		registerNonMapSearchAPIs();
		refreshCustomPoiFilters();
	}

	private void registerNonMapSearchAPIs() {
		// Register index item api
		core.registerAPI(new SearchIndexItemApi(app));

		// Register favorites search api
		core.registerAPI(new SearchFavoriteAPI(app));

		// Register favorites by category search api
		core.registerAPI(new SearchFavoriteCategoryAPI(app));

		// Register WptPt search api
		core.registerAPI(new SearchWptAPI(app));
		core.registerAPI(new SearchGpxAPI(app));
		core.registerAPI(new SearchHistoryAPI(app));

		core.registerAPI(new SearchOnlineApi(app));
	}

	private boolean useSpatialTextSearch() {
		return app.getSettings().USE_SPATIAL_TEXT_SEARCH.get() && mapsWithoutSpatialSearch.isEmpty();
	}

	// the old search works while a map around the search location is older than the spatial search needs
	public boolean updateSearchEngine(@Nullable LatLon location) {
		mapsWithoutSpatialSearch = location == null ? Collections.emptyList()
				: app.getResourceManager().getMapsWithoutSpatialSearch(location, SPATIAL_SEARCH_MAPS_RADIUS);
		boolean spatial = useSpatialTextSearch();
		if (spatialSearch != spatial) {
			// as initSearchUICore, but keeps the search phrase; a running search keeps its copy of the apis
			spatialSearch = spatial;
			core.clearAPIs();
			core.init(spatial);
			registerNonMapSearchAPIs();
			refreshCustomPoiFilters();
			return true;
		}
		return false;
	}

	@NonNull
	public List<String> getMapsWithoutSpatialSearch() {
		return app.getSettings().USE_SPATIAL_TEXT_SEARCH.get() ? mapsWithoutSpatialSearch : Collections.emptyList();
	}

	public void refreshCustomPoiFilters() {
		if (!app.getPoiTypes().isInit()) {
			return;
		}
		core.clearCustomSearchPoiFilters();
		PoiFiltersHelper poiFilters = app.getPoiFilters();
		for (CustomSearchPoiFilter udf : poiFilters.getUserDefinedPoiFilters(false)) {
			core.addCustomSearchPoiFilter(udf, 0);
		}
		PoiUIFilter topWikiPoiFilter = poiFilters.getTopWikiPoiFilter();
		if (topWikiPoiFilter != null && topWikiPoiFilter.isActive()) {
			core.addCustomSearchPoiFilter(topWikiPoiFilter, 1);
		}
		PoiUIFilter showAllPOIFilter = poiFilters.getShowAllPOIFilter();
		if (showAllPOIFilter != null && showAllPOIFilter.isActive()) {
			core.addCustomSearchPoiFilter(showAllPOIFilter, 1);
		}
		refreshFilterOrders();
	}

	private void refreshFilterOrders() {
		PoiFiltersHelper filtersHelper = app.getPoiFilters();
		core.setActivePoiFiltersByOrder(filtersHelper.getPoiFilterOrders(true));
	}

	public void setRepositoriesForSearchUICore(OsmandApplication app) {
		BinaryMapIndexReader[] binaryMapIndexReaderArray = app.getResourceManager().getQuickSearchFiles(null);
		core.getSearchSettings().setOfflineIndexes(Arrays.asList(binaryMapIndexReaderArray));
		core.getSearchSettings().setRegions(app.getRegions());
		applySearchStatSetting(core.getSearchSettings());
	}

	public static void applySearchStatSetting(@NonNull SearchSettings searchSettings) {
		if (!PluginsHelper.isDevelopment() && searchSettings.getStat() == null) {
			return;
		}
		if (PluginsHelper.isDevelopment() && searchSettings.getStat() != null) {
			return;
		}
		searchSettings.setStat(PluginsHelper.isDevelopment() ? new SearchStat() : null);
	}

	public Amenity findAmenity(String name, double lat, double lon) {
		AmenitySearcher amenitySearch = app.getResourceManager().getAmenitySearcher();
		AmenitySearcher.Settings settings = app.getResourceManager().getDefaultAmenitySearchSettings();

		Amenity requestAmenity = new Amenity();
		requestAmenity.setLocation(new LatLon(lat, lon));
		AmenitySearcher.Request request = new AmenitySearcher.Request(requestAmenity, Collections.singletonList(name));

		return amenitySearch.searchDetailedAmenity(request, settings);
	}

	@Nullable
	public Amenity findAmenity(@NonNull Amenity amenity) {
		AmenitySearcher amenitySearch = app.getResourceManager().getAmenitySearcher();
		AmenitySearcher.Settings settings = app.getResourceManager().getDefaultAmenitySearchSettings();
		return amenitySearch.searchDetailedAmenity(new AmenitySearcher.Request(amenity), settings);
	}

	@Nullable
	private static NameStringMatcher createGpxNameMatcher(@NonNull SearchPhrase phrase) {
		String text = phrase.getFullSearchPhrase();
		if (text.length() <= 1 && phrase.isNoSelectedType()) {
			return null;
		}
		return new NameStringMatcher(text.trim(), StringMatcherMode.CHECK_CONTAINS);
	}

	public static class SearchWptAPI extends SearchBaseAPI {

		private final OsmandApplication app;

		public SearchWptAPI(OsmandApplication app) {
			super(ObjectType.WPT);
			this.app = app;
		}

		@Override
		public boolean isSearchMoreAvailable(SearchPhrase phrase) {
			return false;
		}

		@Override
		public boolean search(SearchPhrase phrase, SearchResultMatcher resultMatcher) throws IOException {
			if (phrase.isEmpty()) {
				return false;
			}

			NameStringMatcher nameMatcher = createGpxNameMatcher(phrase);
			int count = 0;
			List<SelectedGpxFile> list = app.getSelectedGpxHelper().getSelectedGPXFiles();
			for (SelectedGpxFile selectedGpx : list) {
				for (WptPt point : selectedGpx.getGpxFile().getPointsList()) {
					if (count >= SEARCH_GPX_MAX_RESULTS_PER_TYPE || resultMatcher.isCancelled()) {
						return true;
					}
					if (nameMatcher != null && !nameMatcher.matches(point.getName())) {
						continue;
					}
					SearchResult sr = new SearchResult(phrase);
					sr.localeName = point.getName();
					sr.object = point;
					sr.priority = SEARCH_WPT_OBJECT_PRIORITY;
					sr.objectType = ObjectType.WPT;
					sr.location = new LatLon(point.getLatitude(), point.getLongitude());
					//sr.localeRelatedObjectName = app.getRegions().getCountryName(sr.location);
					sr.relatedObject = selectedGpx.getGpxFile();
					sr.preferredZoom = SearchCoreFactory.PREFERRED_WPT_ZOOM;
					resultMatcher.publish(sr);
					count++;
				}
			}
			return true;
		}

		@Override
		public int getSearchPriority(SearchPhrase p) {
			if (!p.isNoSelectedType()) {
				return -1;
			}
			return SEARCH_WPT_API_PRIORITY;
		}
	}

	public static class SearchFavoriteCategoryAPI extends SearchBaseAPI {

		private final OsmandApplication app;
		private final FavouritesHelper helper;

		public SearchFavoriteCategoryAPI(OsmandApplication app) {
			super(ObjectType.FAVORITE_GROUP);
			this.app = app;
			this.helper = app.getFavoritesHelper();
		}

		@Override
		public boolean isSearchMoreAvailable(SearchPhrase phrase) {
			return false;
		}

		@Override
		public boolean search(SearchPhrase phrase, SearchResultMatcher resultMatcher) throws IOException {
			String baseGroupName = app.getString(R.string.shared_string_favorites);
			List<FavoriteGroup> groups = app.getFavoritesHelper().getFavoriteGroups();
			for (FavoriteGroup group : groups) {
				if (group.isVisible()) {
					SearchResult sr = new SearchResult(phrase);
					sr.localeName = Algorithms.isEmpty(group.getName()) ? baseGroupName : group.getName();
					sr.object = group;
					sr.priority = SEARCH_FAVORITE_CATEGORY_PRIORITY;
					sr.objectType = ObjectType.FAVORITE_GROUP;
					sr.preferredZoom = SearchCoreFactory.PREFERRED_FAVORITES_GROUP_ZOOM;
					if (phrase.getFirstUnknownNameStringMatcher().matches(sr.localeName)) {
						if (group.getPoints().size() < 5) {
							for (FavouritePoint point : group.getPoints()) {
								SearchResult srp = new SearchResult(phrase);
								srp.localeName = point.getName();
								srp.object = point;
								srp.priority = SEARCH_FAVORITE_OBJECT_PRIORITY;
								srp.objectType = ObjectType.FAVORITE;
								srp.location = new LatLon(point.getLatitude(), point.getLongitude());
								srp.preferredZoom = SearchCoreFactory.PREFERRED_FAVORITE_ZOOM;
								resultMatcher.publish(srp);
							}
						} else {
							resultMatcher.publish(sr);
						}
					}
				}
			}
			return true;
		}

		@Override
		public int getSearchPriority(SearchPhrase p) {
			if (!p.isNoSelectedType() || !p.isUnknownSearchWordPresent()) {
				return -1;
			}
			return SEARCH_FAVORITE_API_CATEGORY_PRIORITY;
		}
	}

	public static class SearchFavoriteAPI extends SearchBaseAPI {

		private final OsmandApplication app;

		public SearchFavoriteAPI(OsmandApplication app) {
			super(ObjectType.FAVORITE);
			this.app = app;
		}

		@Override
		public boolean isSearchMoreAvailable(SearchPhrase phrase) {
			return false;
		}

		@Override
		public boolean search(SearchPhrase phrase, SearchResultMatcher resultMatcher) throws IOException {
			List<FavouritePoint> favList = app.getFavoritesHelper().getFavouritePoints();
			for (FavouritePoint point : favList) {
				if (!point.isVisible()) {
					continue;
				}
				SearchResult sr = new SearchResult(phrase);
				sr.localeName = point.getDisplayName(app);
				sr.object = point;
				sr.priority = SEARCH_FAVORITE_OBJECT_PRIORITY;
				sr.objectType = ObjectType.FAVORITE;
				sr.location = new LatLon(point.getLatitude(), point.getLongitude());
				sr.preferredZoom = SearchCoreFactory.PREFERRED_FAVORITE_ZOOM;
				boolean groupSelected = phrase.isLastWord(ObjectType.FAVORITE_GROUP);
				if (groupSelected) {
					FavoriteGroup group = (FavoriteGroup) phrase.getLastSelectedWord().getResult().object;
					if (group != null && !point.getCategory().equals(group.getName())) {
						continue;
					}
				}
				// the selected group is part of the full phrase: only the text after it filters the points
				String query = groupSelected ? phrase.getUnknownSearchPhrase().trim() : phrase.getFullSearchPhrase();
				if (query.length() <= 1 && (phrase.isNoSelectedType() || groupSelected)) {
					resultMatcher.publish(sr);
				} else {
					NameStringMatcher matcher = new NameStringMatcher(query.trim(), StringMatcherMode.CHECK_CONTAINS);
					if (matcher.matches(sr.localeName)) {
						resultMatcher.publish(sr);
					}
				}
			}
			return true;
		}

		@Override
		public int getSearchPriority(SearchPhrase p) {
			if (p.isLastWord(ObjectType.FAVORITE_GROUP)) {
				return SEARCH_FAVORITE_API_PRIORITY;
			}
			if (!p.isNoSelectedType() || !p.isUnknownSearchWordPresent()) {
				return -1;
			}
			return SEARCH_FAVORITE_API_PRIORITY;
		}
	}

	public static class SearchOnlineApi extends SearchBaseAPI {
		private static final int SEARCH_RADIUS_INCREMENT = 3;

		private final OsmandApplication app;
		private final NominatimPoiFilter filter;

		public SearchOnlineApi(OsmandApplication app) {
			super(ObjectType.ONLINE_SEARCH);
			this.app = app;
			this.filter = app.getPoiFilters().getNominatimAddressFilter();
		}

		@Override
		public boolean search(SearchPhrase phrase, SearchResultMatcher matcher) throws IOException {
			double lat = phrase.getSettings().getOriginalLocation().getLatitude();
			double lon = phrase.getSettings().getOriginalLocation().getLongitude();
			String text = phrase.getFullSearchPhrase();
			filter.setFilterByName(text);
			List<Amenity> amenities = filter.initializeNewSearch(lat, lon,-1, null, phrase.getRadiusLevel() + 3);
			for (Amenity amenity : amenities) {
				SearchResult sr = getSearchResult(phrase, amenity);
				matcher.publish(sr);
			}
			return true;
		}

		@Override
		public int getSearchPriority(SearchPhrase p) {
			if (p.hasCustomSearchType(ObjectType.ONLINE_SEARCH)) {
				return SEARCH_ONLINE_API_PRIORITY;
			}
			return -1;
		}

		@NonNull
		private SearchResult getSearchResult(SearchPhrase phrase, Amenity amenity) {
			SearchResult sr = new SearchResult(phrase);
			sr.localeName = amenity.getName();
			sr.object = amenity;
			sr.priority = SEARCH_ONLINE_AMENITY_PRIORITY;
			sr.objectType = ObjectType.POI;
			sr.location = amenity.getLocation();
			sr.preferredZoom = SearchCoreFactory.PREFERRED_POI_ZOOM;
			return sr;
		}

		@Override
		public int getMinimalSearchRadius(SearchPhrase phrase) {
			return (int) filter.getSearchRadius(phrase.getRadiusLevel() + SEARCH_RADIUS_INCREMENT);
		}

		@Override
		public int getNextSearchRadius(SearchPhrase phrase) {
			return (int) filter.getSearchRadius(phrase.getRadiusLevel() + SEARCH_RADIUS_INCREMENT + 1);
		}

		@Override
		public boolean isSearchMoreAvailable(SearchPhrase phrase) {
			return phrase.getRadiusLevel() + SEARCH_RADIUS_INCREMENT < filter.getMaxSearchRadiusIndex();
		}
	}

	public static class SearchHistoryAPI extends SearchBaseAPI {

		private final OsmandApplication app;

		public static class HistorySearchResult extends SearchResult {
			private final HistoryEntry historyEntry;

			public HistorySearchResult(@NonNull SearchPhrase phrase, @NonNull HistoryEntry historyEntry) {
				super(phrase);
				this.historyEntry = historyEntry;
			}

			@NonNull
			public HistoryEntry getHistoryEntry() {
				return historyEntry;
			}
		}

		public SearchHistoryAPI(OsmandApplication app) {
			super(ObjectType.RECENT_OBJ);
			this.app = app;
		}

		@Override
		public boolean isSearchMoreAvailable(SearchPhrase phrase) {
			return false;
		}

		@Override
		public boolean search(SearchPhrase phrase, SearchResultMatcher resultMatcher) throws IOException {
			int priority = 0;
			SearchHistoryHelper historyHelper = app.getSearchHistoryHelper();
			for (HistoryEntry entry : historyHelper.getVisibleHistoryEntries(null, false, false)) {
				SearchResult result = createSearchResult(app, entry, phrase);
				result.priority = SEARCH_HISTORY_OBJECT_PRIORITY + (priority++);

				if (phrase.getFullSearchPhrase().length() <= 1 && phrase.isNoSelectedType()) {
					resultMatcher.publish(result);
				} else if (phrase.getFirstUnknownNameStringMatcher().matches(result.localeName)) {
					resultMatcher.publish(result);
				}
			}
			return true;
		}

		@NonNull
		public static SearchResult createSearchResult(OsmandApplication app, HistoryEntry entry, SearchPhrase phrase) {
			SearchResult result = new HistorySearchResult(phrase, entry);

			PointDescription description = entry.getName();
			String name = description.getName();
			result.localeName = getHistoryDisplayName(app, entry, name);

			if (description.isPoiType()) {
				MapPoiTypes poiTypes = app.getPoiTypes();
				AbstractPoiType poiType = poiTypes.getAnyPoiTypeByKey(name);
				if (poiType == null) {
					poiType = poiTypes.getAnyPoiAdditionalTypeByKey(name);
				}
				if (poiType != null) {
					result.localeName = poiType.getTranslation();
					if (OSM_WIKI_CATEGORY.equals(poiType.getKeyName())) {
						result.localeName = result.localeName + " (" + poiTypes.getAllLanguagesTranslationSuffix() + ")";
					}
				}
				result.object = poiType;
				result.relatedObject = entry;
				result.priorityDistance = 0;
				result.objectType = ObjectType.POI_TYPE;
			} else if (description.isCustomPoiFilter()) {
				PoiUIFilter filter = app.getPoiFilters().getFilterById(name, true);
				if (filter != null) {
					result.localeName = filter.getName();
				}
				result.object = filter;
				result.relatedObject = entry;
				result.objectType = ObjectType.POI_TYPE;
			} else if (description.isGpxFile()) {
				GPXInfo gpxInfo = GpxUiHelper.getGpxInfoByFileName(app, name);
				if (gpxInfo != null) {
					result.localeName = gpxInfo.getFileName();
				}
				result.object = entry;
				result.objectType = ObjectType.GPX_TRACK;
				result.relatedObject = gpxInfo;
			} else if (entry.getObjectType() == ObjectType.POI) {
				Amenity amenity = createHistoryAmenity(app, entry);
				if (amenity != null) {
					result.object = amenity;
					result.objectType = ObjectType.POI;
					result.relatedObject = entry;
					result.location = new LatLon(entry.getLat(), entry.getLon());
					result.preferredZoom = SearchCoreFactory.PREFERRED_DEFAULT_RECENT_ZOOM;
					result.addressName = entry.getAddress();
					result.alternateName = entry.getAlternateName();
					SearchSettings settings = phrase.getSettings();
					result.localeName = amenity.getName(settings.getLang(), settings.isTransliterate());
					if (Algorithms.isEmpty(result.localeName)) {
						result.localeName = getHistoryDisplayName(app, entry, name);
					}
				} else {
					result.object = entry;
					result.objectType = ObjectType.RECENT_OBJ;
					result.location = new LatLon(entry.getLat(), entry.getLon());
					result.preferredZoom = SearchCoreFactory.PREFERRED_DEFAULT_RECENT_ZOOM;
					result.addressName = entry.getAddress();
					result.alternateName = entry.getAlternateName();
				}
			} else if (!createHistoryObjectSearchResult(app, entry, result)) {
				result.object = entry;
				result.objectType = ObjectType.RECENT_OBJ;
				result.location = new LatLon(entry.getLat(), entry.getLon());
				result.preferredZoom = SearchCoreFactory.PREFERRED_DEFAULT_RECENT_ZOOM;
				result.addressName = entry.getAddress();
				result.alternateName = entry.getAlternateName();
			}
			return result;
		}

		private static boolean createHistoryObjectSearchResult(@NonNull OsmandApplication app,
				@NonNull HistoryEntry entry, @NonNull SearchResult result) {
			ObjectType objectType = entry.getObjectType();
			if (objectType == null || objectType == ObjectType.RECENT_OBJ || objectType == ObjectType.POI_TYPE
					|| objectType == ObjectType.POI || objectType == ObjectType.GPX_TRACK) {
				return false;
			}
			String displayName = getHistoryDisplayName(app, entry, entry.getName().getName());
			if (Algorithms.isEmpty(displayName)) {
				return false;
			}
			LatLon location = new LatLon(entry.getLat(), entry.getLon());
			result.objectType = objectType;
			result.location = location;
			result.preferredZoom = SearchCoreFactory.PREFERRED_DEFAULT_RECENT_ZOOM;
			result.localeName = displayName;
			result.localeRelatedObjectName = entry.getRelatedObjectName();
			result.addressName = entry.getAddress();
			result.alternateName = entry.getAlternateName();
			switch (objectType) {
				case CITY:
				case VILLAGE:
				case BOUNDARY:
					CityType cityType = getCityType(entry, objectType);
					if (cityType == null) {
						return false;
					}
					result.object = createHistoryCity(cityType, displayName, location, entry.getOsmId());
					return true;
				case POSTCODE:
					City postcode = City.createPostcode(displayName);
					postcode.setLocation(location);
					result.object = postcode;
					return true;
				case STREET:
					String streetCityName = entry.getRelatedObjectName();
					City streetCity = Algorithms.isEmpty(streetCityName)
							? createRelatedCity(entry, location)
							: createHistoryCity(CityType.CITY, streetCityName, location, null);
					result.object = createHistoryStreet(streetCity, displayName, location, entry.getOsmId());
					result.relatedObject = streetCity;
					if (Algorithms.isEmpty(result.localeRelatedObjectName)) {
						result.localeRelatedObjectName = getContextName(entry);
					}
					return true;
				case HOUSE:
					Street relatedStreet = createRelatedStreet(entry, location);
					Building building = new Building();
					fillHistoryMapObject(building, displayName, location, entry.getOsmId());
					result.object = building;
					result.relatedObject = relatedStreet;
					if (Algorithms.isEmpty(result.localeRelatedObjectName)) {
						result.localeRelatedObjectName = !Algorithms.isEmpty(relatedStreet.getName())
								? relatedStreet.getName()
								: getContextName(entry);
					}
					return true;
				case STREET_INTERSECTION:
					City intersectionCity = createRelatedCity(entry, location);
					result.object = createHistoryStreet(intersectionCity, displayName, location, entry.getOsmId());
					if (!Algorithms.isEmpty(entry.getRelatedObjectName())) {
						result.relatedObject = createHistoryStreet(intersectionCity, entry.getRelatedObjectName(), location, null);
					}
					return true;
				case LOCATION:
					result.object = location;
					return true;
				case FAVORITE:
					String favoriteCategory = entry.getTypeName();
					result.object = new FavouritePoint(entry.getLat(), entry.getLon(), displayName,
							Algorithms.isEmpty(favoriteCategory) ? "" : favoriteCategory);
					return true;
				case WPT:
					WptPt wptPt = new WptPt();
					wptPt.setLat(entry.getLat());
					wptPt.setLon(entry.getLon());
					wptPt.setName(displayName);
					wptPt.setCategory(entry.getTypeName());
					result.object = wptPt;
					return true;
				default:
					return false;
			}
		}

		@Nullable
		private static String getContextName(@NonNull HistoryEntry entry) {
			String typeName = entry.getTypeName();
			if (!Algorithms.isEmpty(typeName)) {
				return typeName;
			}
			return !Algorithms.isEmpty(entry.getAddress()) ? entry.getAddress() : null;
		}

		@NonNull
		private static City createRelatedCity(@NonNull HistoryEntry entry, @NonNull LatLon location) {
			String cityName = getContextName(entry);
			if (Algorithms.isEmpty(cityName)) {
				cityName = entry.getAddress();
			}
			if (Algorithms.isEmpty(cityName)) {
				cityName = "";
			}
			return createHistoryCity(CityType.CITY, cityName, location, null);
		}

		@NonNull
		private static Street createRelatedStreet(@NonNull HistoryEntry entry, @NonNull LatLon location) {
			City city = createRelatedCity(entry, location);
			String streetName = entry.getRelatedObjectName();
			if (Algorithms.isEmpty(streetName)) {
				streetName = entry.getTypeName();
			}
			if (Algorithms.isEmpty(streetName)) {
				streetName = "";
			}
			// the stored type name of a building is "<street>, <city>"
			String cityName = city.getName();
			String streetPrefix = streetName + ", ";
			if (!Algorithms.isEmpty(streetName) && cityName.startsWith(streetPrefix)) {
				city = createHistoryCity(CityType.CITY, cityName.substring(streetPrefix.length()), location, null);
			}
			return createHistoryStreet(city, streetName, location, null);
		}

		@NonNull
		private static City createHistoryCity(@NonNull CityType cityType, @NonNull String name,
				@NonNull LatLon location, @Nullable Long id) {
			City city = new City(cityType);
			fillHistoryMapObject(city, name, location, id);
			return city;
		}

		@NonNull
		private static Street createHistoryStreet(@NonNull City city, @NonNull String name,
				@NonNull LatLon location, @Nullable Long id) {
			Street street = new Street(city);
			fillHistoryMapObject(street, name, location, id);
			return street;
		}

		private static void fillHistoryMapObject(@NonNull MapObject object, @NonNull String name,
				@NonNull LatLon location, @Nullable Long id) {
			object.setName(name);
			object.setLocation(location);
			if (id != null) {
				object.setId(id);
			}
		}

		@Nullable
		private static CityType getCityType(@NonNull HistoryEntry entry, @NonNull ObjectType objectType) {
			CityType cityType = entry.getCityType();
			if (cityType != null) {
				return cityType;
			}
			return switch (objectType) {
				case CITY -> CityType.CITY;
				case VILLAGE -> CityType.VILLAGE;
				case BOUNDARY -> CityType.BOUNDARY;
				default -> null;
			};
		}

		@NonNull
		private static String getHistoryDisplayName(@NonNull OsmandApplication app,
				@NonNull HistoryEntry entry, @NonNull String fallbackName) {
			if (!Algorithms.isEmpty(entry.getDisplayName())) {
				return entry.getDisplayName();
			}
			PointDescription description = entry.getName();
			String simpleName = description.getSimpleName(app, false);
			return !Algorithms.isEmpty(simpleName) ? simpleName : fallbackName;
		}

		@Nullable
		private static Amenity createHistoryAmenity(@NonNull OsmandApplication app, @NonNull HistoryEntry entry) {
			String poiSubtypeKey = entry.getPoiSubtypeKey();
			if (Algorithms.isEmpty(poiSubtypeKey)) {
				return null;
			}
			MapPoiTypes poiTypes = app.getPoiTypes();
			PoiCategory category = !Algorithms.isEmpty(entry.getPoiCategoryKey())
					? poiTypes.getPoiCategoryByName(entry.getPoiCategoryKey())
					: null;
			if (category == null) {
				AbstractPoiType poiType = poiTypes.getAnyPoiTypeByKey(poiSubtypeKey);
				if (poiType instanceof PoiCategory poiCategory) {
					category = poiCategory;
				} else if (poiType instanceof PoiType type) {
					category = type.getCategory();
				}
			}
			if (category == null) {
				category = poiTypes.getOtherPoiCategory();
			}
			Amenity amenity = new Amenity();
			amenity.setType(category);
			amenity.setSubType(poiSubtypeKey);
			amenity.setName(!Algorithms.isEmpty(entry.getDisplayName()) ? entry.getDisplayName() : entry.getName().getName());
			amenity.setLocation(entry.getLat(), entry.getLon());
			amenity.setId(entry.getOsmId());
			if (!Algorithms.isEmpty(entry.getOpeningHours())) {
				amenity.setOpeningHours(entry.getOpeningHours());
			}
			if (!Algorithms.isEmpty(entry.getPhotoUrl())) {
				amenity.setWikiIconUrl(entry.getPhotoUrl());
			}
			return amenity;
		}

		@Override
		public int getSearchPriority(SearchPhrase p) {
			if (!p.isEmpty()) {
				return -1;
			}
			return SEARCH_HISTORY_API_PRIORITY;
		}
	}

	public static class SearchGpxAPI extends SearchBaseAPI {

		private final OsmandApplication app;

		public SearchGpxAPI(OsmandApplication app) {
			super(ObjectType.GPX_TRACK);
			this.app = app;
		}

		@Override
		public boolean search(SearchPhrase phrase, SearchResultMatcher resultMatcher) throws IOException {
			int limit = Math.min(SEARCH_GPX_MAX_RESULTS_PER_TYPE,
					SEARCH_GPX_MAX_RESULTS - countResults(resultMatcher, ObjectType.WPT));
			boolean matchAll = phrase.getFullSearchPhrase().length() <= 1 && phrase.isNoSelectedType();
			String query = normalizeGpxName(phrase.getFullSearchPhrase().trim());
			int count = 0;
			for (GpxDataItem item : app.getGpxDbHelper().getItems()) {
				if (count >= limit || resultMatcher.isCancelled()) {
					break;
				}
				String fileName = GpxUiHelper.getGpxFileRelativePath(app, item.getFile().absolutePath());
				if (!matchAll && !normalizeGpxName(fileName).contains(query)) {
					continue;
				}
				SearchResult searchResult = new SearchResult(phrase);
				searchResult.objectType = ObjectType.GPX_TRACK;
				searchResult.localeName = fileName;
				searchResult.relatedObject = new GPXInfo(fileName, SharedUtil.jFile(item.getFile()));
				searchResult.priority = SEARCH_TRACK_OBJECT_PRIORITY;
				searchResult.preferredZoom = SearchCoreFactory.PREFERRED_GPX_FILE_ZOOM;
				resultMatcher.publish(searchResult);
				count++;
			}
			return true;
		}

		// A collator match costs ~0.5 ms per name: seconds for a few thousand tracks on every keystroke
		@NonNull
		private static String normalizeGpxName(@NonNull String name) {
			return SearchAlgorithms.alignChars(name.toLowerCase(Locale.getDefault()));
		}

		private static int countResults(@NonNull SearchResultMatcher resultMatcher, @NonNull ObjectType type) {
			int count = 0;
			for (SearchResult result : resultMatcher.getRequestResults()) {
				if (result.objectType == type) {
					count++;
				}
			}
			return count;
		}

		@Override
		public int getSearchPriority(SearchPhrase p) {
			if (!p.isNoSelectedType()) {
				return -1;
			}
			return SEARCH_TRACK_API_PRIORITY;
		}

		@Override
		public boolean isSearchMoreAvailable(SearchPhrase phrase) {
			return false;
		}
	}

	public static class SearchIndexItemApi extends SearchBaseAPI {

		private final OsmandApplication app;

		public SearchIndexItemApi(OsmandApplication app) {
			super(ObjectType.INDEX_ITEM);
			this.app = app;
		}

		@Override
		public boolean search(SearchPhrase phrase,
		                      SearchResultMatcher resultMatcher) {
			DownloadResources indexes = app.getDownloadThread().getIndexes();
			DownloadIndexesThread thread = app.getDownloadThread();
			if (!indexes.isDownloadedFromInternet && app.getSettings().isInternetConnectionAvailable()) {
				app.runInUIThread(thread::runReloadIndexFilesSilent);
			} else {
				processGroup(indexes, phrase, resultMatcher);
			}
			return true;
		}

		private void processGroup(DownloadResourceGroup group,
		                          SearchPhrase phrase,
		                          SearchResultMatcher resultMatcher) {
			IndexItem indexItem = null;
			String name = null;
			WorldRegion region = group.getRegion();
			if (region != null) {
				String searchText = region.getRegionSearchText();
				if (searchText != null) {
					name = searchText;
				}
			}
			if (name == null) {
				name = group.getName(app);
			}

			if (group.getType().isScreen() && group.getParentGroup() != null
					&& group.getParentGroup().getParentGroup() != null
					&& group.getParentGroup().getParentGroup().getType() != DownloadResourceGroupType.WORLD
					&& OsmandRegions.isRegionNameMatched(phrase.getFullSearchPhrase(), name)) {

				for (DownloadResourceGroup g : group.getGroups()) {
					if (g.getType() == DownloadResourceGroupType.REGION_MAPS) {
						List<IndexItem> res = g.getIndividualResources();
						if (res != null) {
							for (IndexItem item : res) {
								if (DownloadActivityType.NORMAL_FILE == item.getType() && !item.isDownloaded()) {
									indexItem = item;
									break;
								}
							}
						}
						break;
					}
				}
			}

			if (indexItem != null) {
				SearchResult searchResult = new SearchResult(phrase);
				searchResult.objectType = ObjectType.INDEX_ITEM;
				searchResult.localeName = name;
				searchResult.relatedObject = indexItem;
				searchResult.priority = SEARCH_INDEX_ITEM_PRIORITY;
				searchResult.preferredZoom = SearchCoreFactory.PREFERRED_INDEX_ITEM_ZOOM;
				resultMatcher.publish(searchResult);
			}

			// process sub groups
			if (group.getGroups() != null) {
				for (DownloadResourceGroup g : group.getGroups()) {
					processGroup(g, phrase, resultMatcher);
				}
			}
		}

		@Override
		public int getSearchPriority(SearchPhrase p) {
			if (!p.isNoSelectedType()) {
				return -1;
			}
			return SEARCH_INDEX_ITEM_API_PRIORITY;
		}

		@Override
		public boolean isSearchMoreAvailable(SearchPhrase phrase) {
			return false;
		}

	}

	@Override
	public void onMapsIndexed() {
		mapsIndexed = true;
	}

	public static void showPoiFilterOnMap(@NonNull MapActivity mapActivity,
	                                      @NonNull PoiUIFilter filter,
	                                      @Nullable Runnable action) {
		TopToolbarController controller = new PoiFilterBarController();
		View.OnClickListener listener = v -> {
			hidePoiFilterOnMap(mapActivity, controller, action);
			mapActivity.getFragmentsHelper().showQuickSearch(filter);
		};
		controller.setOnBackButtonClickListener(listener);
		controller.setOnTitleClickListener(listener);
		controller.setOnCloseButtonClickListener(v -> hidePoiFilterOnMap(mapActivity, controller, action));
		controller.setTitle(filter.getName());
		PoiFiltersHelper helper = mapActivity.getApp().getPoiFilters();
		helper.replaceSelectedPoiFilters(filter);
		mapActivity.showTopToolbar(controller);
		mapActivity.refreshMap();
	}

	/**
	 * The filter shown on the map outlives the activity, its toolbar does not.
	 * Shows the toolbar again, or hides the filter if one toolbar can't represent it.
	 */
	public static void restorePoiFilterToolbar(@NonNull MapActivity mapActivity) {
		PoiFiltersHelper helper = mapActivity.getApp().getPoiFilters();
		Set<PoiUIFilter> filters = helper.getOverwrittenPoiFilters();
		if (Algorithms.isEmpty(filters)
				|| mapActivity.getTopToolbarController(TopToolbarControllerType.QUICK_SEARCH) != null
				|| mapActivity.getTopToolbarController(TopToolbarControllerType.POI_FILTER) != null) {
			return;
		}
		QuickSearchDialogFragment fragment = mapActivity.getFragmentsHelper().getQuickSearchDialogFragment();
		if (fragment != null && !fragment.isSearchHidden()) {
			return;
		}
		if (filters.size() == 1) {
			showPoiFilterOnMap(mapActivity, filters.iterator().next(), null);
		} else {
			helper.restoreSelectedPoiFilters();
			mapActivity.refreshMap();
		}
	}

	private static void hidePoiFilterOnMap(@NonNull MapActivity mapActivity,
	                                       @NonNull TopToolbarController controller,
	                                       @Nullable Runnable action) {
		mapActivity.hideTopToolbar(controller);
		mapActivity.getApp().getPoiFilters().restoreSelectedPoiFilters();
		mapActivity.refreshMap();
		if (action != null) {
			action.run();
		}
	}

	private static class PoiFilterBarController extends TopToolbarController {
		PoiFilterBarController() {
			super(TopToolbarControllerType.POI_FILTER);
		}
	}

}
