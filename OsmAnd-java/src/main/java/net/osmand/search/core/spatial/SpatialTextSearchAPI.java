package net.osmand.search.core.spatial;

import static net.osmand.search.core.SearchCoreFactory.PREFERRED_BUILDING_ZOOM;
import static net.osmand.search.core.SearchCoreFactory.PREFERRED_CITY_ZOOM;
import static net.osmand.search.core.SearchCoreFactory.PREFERRED_DEFAULT_ZOOM;
import static net.osmand.search.core.SearchCoreFactory.PREFERRED_POI_ZOOM;
import static net.osmand.search.core.SearchCoreFactory.PREFERRED_REGION_ZOOM;
import static net.osmand.search.core.SearchCoreFactory.PREFERRED_STREET_INTERSECTION_ZOOM;
import static net.osmand.search.core.SearchCoreFactory.PREFERRED_STREET_ZOOM;
import static net.osmand.search.core.SearchCoreFactory.SEARCH_ADDRESS_BY_NAME_PRIORITY;

import net.osmand.PlatformUtil;
import net.osmand.binary.BinaryMapIndexReader;
import net.osmand.data.Amenity;
import net.osmand.data.Building;
import net.osmand.data.City;
import net.osmand.data.City.CityType;
import net.osmand.data.LatLon;
import net.osmand.data.MapObject;
import net.osmand.data.QuadRect;
import net.osmand.data.Street;
import net.osmand.map.OsmandRegions;
import net.osmand.osm.AbstractPoiType;
import net.osmand.osm.MapPoiTypes;
import net.osmand.osm.PoiAdditionalLabels;
import net.osmand.search.SearchUICore.SearchResultMatcher;
import net.osmand.search.core.ObjectType;
import net.osmand.search.core.SearchCoreFactory.SearchBaseAPI;
import net.osmand.search.core.SearchPhrase;
import net.osmand.search.core.SearchPhrase.SearchPhraseDataType;
import net.osmand.search.core.SearchResult;
import net.osmand.search.core.SearchSettings;
import net.osmand.search.core.TopIndexFilter;
import net.osmand.search.core.spatial.SpatialSearchResult.SpatialSearchResultRef;
import net.osmand.search.core.spatial.SpatialTextSearch.SpatialSearchResults;
import net.osmand.search.core.spatial.SpatialTextSearch.SpatialTextSearchSettings;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;

import org.apache.commons.logging.Log;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public class SpatialTextSearchAPI extends SearchBaseAPI {

	private static final Log LOG = PlatformUtil.getLog(SpatialTextSearch.class);

	private static final int SEARCH_PRIORITY = SEARCH_ADDRESS_BY_NAME_PRIORITY;
	private static final long POI_TYPES_IN_NAME_INDEX_EDITION = 1782864000000L; // 2026-07-01 UTC
	private static final int[] INCREASED_SEARCH_RADIUS_KM = {500, 700};

	private final MapPoiTypes poiTypes;
	private final SpatialTextSearch spatialTextSearch = new SpatialTextSearch();
	private final SpatialPoiSearch poiSearch;
	private BinaryMapIndexReader regionsReader;

	public SpatialTextSearchAPI(MapPoiTypes poiTypes) {
		super(ObjectType.CITY, ObjectType.VILLAGE, ObjectType.BOUNDARY, ObjectType.POSTCODE,
				ObjectType.STREET, ObjectType.HOUSE, ObjectType.STREET_INTERSECTION, ObjectType.POI,
				ObjectType.POI_TYPE);
		this.poiTypes = poiTypes;
		poiSearch = new SpatialPoiSearch(poiTypes);
	}

	@Override
	public boolean isSearchAvailable(SearchPhrase phrase) {
		return super.isSearchAvailable(phrase) && !phrase.hasCustomSearchType(ObjectType.ONLINE_SEARCH);
	}

	@Override
	public boolean search(SearchPhrase phrase, SearchResultMatcher resultMatcher) throws IOException {
		// poi categories are matched in the app language and English (poiTypes), the map language (Configure map)
		// and the main language of the search location: "de" in Leipzig, "uk" of "uk,ru"
		for (String lang : new String[] {phrase.getSettings().getLang(), phrase.getSettings().getRegionLang()}) {
			if (!Algorithms.isEmpty(lang)) {
				poiSearch.addLanguage(lang.split(",")[0]);
			}
		}
		SpatialTextSearchSettings settings = createSpatialSettings(phrase);
		List<BinaryMapIndexReader> files = getSpatialSearchFiles(phrase, settings);
		OsmandRegions regions = phrase.getSettings().getRegions();
		BinaryMapIndexReader regionsFile = regions == null ? null : regions.getReader();
		// the copy shares the File of the reader it was opened from: another one means Data storage moved the file,
		// and a copy opened before the move fails on an SD card
		if (regionsReader == null || regionsFile != null && regionsFile.getFile() != regionsReader.getFile()) {
			regionsReader = openRegionsReader(regions);
		}
		addFile(files, regionsReader);
		if (Algorithms.isEmpty(files)) {
			return false;
		}
		publishPoiCategories(phrase, resultMatcher, files);
		LOG.info("\nStart new spatial search");
		SpatialSearchContext context = createSpatialContext(phrase, resultMatcher, files, poiSearch, settings);
		LOG.info("Spatial search setting " + (context.settings.SEARCH_SUGGESTION ? "SUGGESTION" : "Default"));
		LOG.info("Spatial search setting.LANG_DEDUPLICATE " + context.settings.LANG_DEDUPLICATE);
		LOG.info("Spatial search setting.SUGGESTED_SEARCH_RADIUS_KM " + context.settings.SUGGESTED_SEARCH_RADIUS_KM);

		LOG.info("Spatial search start call spatialTextSearch.searchAPI");
		SpatialSearchResults results = spatialTextSearch.searchAPI(phrase.getFullSearchPhrase(), context);
		LOG.info("Spatial search after call spatialTextSearch.searchAPI");
		if (results.typoSuggestion != null && phrase.isSearchTypeAllowed(ObjectType.SUGGESTION)
				&& !resultMatcher.isCancelled()) {
			// "did you mean": the corrected query, searched when the row is tapped
			SearchResult suggestion = new SearchResult(phrase);
			suggestion.objectType = ObjectType.SUGGESTION;
			suggestion.object = results.typoSuggestion;
			suggestion.localeName = results.typoSuggestion;
			suggestion.priority = SEARCH_PRIORITY;
			resultMatcher.publish(suggestion);
		}
		if (results.mainResults == null) {
			return true;
		}

		int index = 0;
		LOG.info("found " + results.mainResults.size() + " mainResults");
		for (SpatialSearchResult spatialResult : results.mainResults) {
			LOG.info("found mainResult " + spatialResult + ". visible level " + (spatialResult.visibleLevel()));
			if(index++ == 10) {
				break;
			}
		}

		index = 0;
		if(results.combinations != null) {
			LOG.info("found " + results.combinations.size() + " combinations");
			for (SpatialSearchResultsList combination : results.combinations) {
				LOG.info("found combination " + combination);
				if(index++ == 10) {
					break;
				}
			}
		}


		for (SpatialSearchResult spatialResult : results.mainResults) {
			if (resultMatcher.isCancelled()) {
				return false;
			}
			SearchResult searchResult = convertResult(phrase, context, spatialResult);
			if (searchResult != null && !phrase.isSearchTypeAllowed(searchResult.objectType)) {
				continue;
			}
			if (searchResult != null) {
				publishWithParent(resultMatcher, searchResult);
			} else {
				LOG.info("searchResult = null");
			}
		}
		return true;
	}

	private void publishPoiCategories(SearchPhrase phrase, SearchResultMatcher resultMatcher,
			List<BinaryMapIndexReader> files) throws IOException {
		SpatialTextSearchSettings settings = createSpatialSettings(phrase).onlyPoiCategories();
		if (!resultMatcher.hasMatcher() || !settings.SEARCH_POI_CATEGORIES) {
			return;
		}
		SpatialSearchContext context = createSpatialContext(phrase, resultMatcher, files, poiSearch, settings);
		List<SearchResult> categories = new ArrayList<>();
		for (SpatialSearchResult r : spatialTextSearch.searchPoiCategories(phrase.getFullSearchPhrase(), context)) {
			SearchResult category = convertResult(phrase, context, r);
			if (category != null) {
				categories.add(category);
			}
		}
		if (!categories.isEmpty() && !resultMatcher.isCancelled()) {
			resultMatcher.apiSearchPartialResults(phrase, categories);
		}
	}

	// maps built before 2026-07 have no poi types in the name index
	public static boolean hasPoiTypesInNameIndex(BinaryMapIndexReader reader) {
		return reader.getDateCreated() >= POI_TYPES_IN_NAME_INDEX_EDITION;
	}

	public List<Amenity> searchPoiByCategory(SearchPhrase phrase, SearchResultMatcher resultMatcher,
			String categoryKey, QuadRect bbox31) throws IOException {
		QuadRect bboxLatLon = new QuadRect(MapUtils.get31LongitudeX((int) bbox31.left),
				MapUtils.get31LatitudeY((int) bbox31.top), MapUtils.get31LongitudeX((int) bbox31.right),
				MapUtils.get31LatitudeY((int) bbox31.bottom));
		// the list needs every object: at this zoom the per-tile thinning of the map layer is off
		SpatialTextSearchSettings settings = SpatialTextSearchSettings.searchPoiByCategorySettings(PREFERRED_POI_ZOOM,
				bboxLatLon);
		settings.LIMIT_READ_SINGLE_OBJECTS = 0;
		settings.LIMIT_READ_OBJECTS = 0;
		List<BinaryMapIndexReader> files = new ArrayList<>();
		Iterator<BinaryMapIndexReader> it = phrase.getOfflineIndexes(bbox31, SearchPhraseDataType.POI);
		while (it.hasNext()) {
			BinaryMapIndexReader reader = it.next();
			if (hasPoiTypesInNameIndex(reader)) {
				addFile(files, reader);
			}
		}
		SpatialSearchContext context = createSpatialContext(phrase, resultMatcher, files, poiSearch, settings);
		return spatialTextSearch.searchPoiByCategory(context, categoryKey, bboxLatLon, PREFERRED_POI_ZOOM,
				Integer.MAX_VALUE);
	}

	private SpatialSearchContext createSpatialContext(SearchPhrase phrase, SearchResultMatcher resultMatcher,
			List<BinaryMapIndexReader> files, SpatialPoiSearch poiSearch, SpatialTextSearchSettings settings) {
		SpatialSearchContext context = new SpatialSearchContext(settings, files, poiSearch,
				phrase.getSettings().getOriginalLocation());
		context.resultMatcher = new net.osmand.ResultMatcher<>() {
			@Override
			public boolean publish(SpatialSearchResult object) {
				resultMatcher.sampleMemory();
				return !resultMatcher.isCancelled();
			}

			@Override
			public boolean isCancelled() {
				return resultMatcher.isCancelled();
			}
		};
		context.stats.doTiming = phrase.getSettings().getStat() != null;
		context.stats.printLogs = true;
		return context;
	}

	public List<BinaryMapIndexReader> getSpatialSearchFiles(SearchPhrase phrase) {
		return getSpatialSearchFiles(phrase, createSpatialSettings(phrase));
	}

	private List<BinaryMapIndexReader> getSpatialSearchFiles(SearchPhrase phrase, SpatialTextSearchSettings settings) {
		List<BinaryMapIndexReader> files = new ArrayList<>();
		addFiles(files, getSpatialSearchOfflineIndexes(phrase, settings));
		return files;
	}

	private Iterator<BinaryMapIndexReader> getSpatialSearchOfflineIndexes(SearchPhrase phrase,
			SpatialTextSearchSettings settings) {
		LatLon latLon = phrase.getLastTokenLocation();
		QuadRect rect = MapUtils.calculate31Bbox(latLon.getLatitude(), latLon.getLongitude(), settings.SUGGESTED_SEARCH_RADIUS_KM * 1000);
		return phrase.getOfflineIndexes(rect, SearchPhraseDataType.MAP);
	}

	// own file handle: OsmandRegions reads its reader under a lock the search does not take
	public static BinaryMapIndexReader openRegionsReader(OsmandRegions regions) {
		BinaryMapIndexReader reader = regions == null ? null : regions.getReader();
		if (reader == null || reader.getFile() == null) {
			return null;
		}
		try {
			return new BinaryMapIndexReader(new RandomAccessFile(reader.getFile(), "r"), reader);
		} catch (IOException e) {
			LOG.error(e.getMessage(), e);
			return null;
		}
	}

	private void addFiles(List<BinaryMapIndexReader> files, Iterator<BinaryMapIndexReader> iterator) {
		while (iterator.hasNext()) {
			addFile(files, iterator.next());
		}
	}

	private void addFile(List<BinaryMapIndexReader> files, BinaryMapIndexReader reader) {
		if (reader != null && !files.contains(reader)) {
			files.add(reader);
		}
	}

	private void publishWithParent(SearchResultMatcher resultMatcher, SearchResult searchResult) {
		SearchResult parent = searchResult.parentSearchResult;
		SearchResult previousParent = resultMatcher.setParentSearchResult(parent);
		resultMatcher.publish(searchResult);
		resultMatcher.setParentSearchResult(previousParent);
	}

	private SpatialTextSearchSettings createSpatialSettings(SearchPhrase phrase) {
		SpatialTextSearchSettings settings = phrase.isLastUnknownSearchWordComplete()
				? SpatialTextSearchSettings.defaultSettings()
				: SpatialTextSearchSettings.suggestionSettings();
		settings.LANG_DEDUPLICATE = phrase.getSettings().getLang();
		settings.SEARCH_POI &= phrase.isSearchTypeAllowed(ObjectType.POI);
		settings.SEARCH_POI_CATEGORIES &= phrase.isSearchTypeAllowed(ObjectType.POI_TYPE);
		int increased = getIncreasedRadiusKm(phrase.getRadiusLevel());
		if (increased > 0) {
			settings.SUGGESTED_SEARCH_RADIUS_KM = Math.max(settings.SUGGESTED_SEARCH_RADIUS_KM, increased);
		}
		return settings;
	}

	@Override
	public int getSearchPriority(SearchPhrase phrase) {
		// the address tab lists are filtered by SpatialAddressByNameAPI and SpatialStreetByCityAPI
		if (!phrase.isUnknownSearchWordPresent() || phrase.isAddressListFilter()
				|| phrase.isLastWord(ObjectType.POI_TYPE, ObjectType.STREET)) {
			return -1;
		}
		return SEARCH_PRIORITY;
	}

	@Override
	public boolean isSearchMoreAvailable(SearchPhrase phrase) {
		return phrase.getRadiusLevel() <= INCREASED_SEARCH_RADIUS_KM.length;
	}

	@Override
	public int getMinimalSearchRadius(SearchPhrase phrase) {
		return createSpatialSettings(phrase).SUGGESTED_SEARCH_RADIUS_KM * 1000;
	}

	@Override
	public int getNextSearchRadius(SearchPhrase phrase) {
		int increased = getIncreasedRadiusKm(phrase.getRadiusLevel() + 1);
		return increased > 0 ? increased * 1000 : getMinimalSearchRadius(phrase);
	}

	private static int getIncreasedRadiusKm(int radiusLevel) {
		int ind = Math.min(radiusLevel, INCREASED_SEARCH_RADIUS_KM.length + 1) - 2;
		return ind >= 0 ? INCREASED_SEARCH_RADIUS_KM[ind] : 0;
	}

	private SearchResult convertResult(SearchPhrase phrase, SpatialSearchContext context, SpatialSearchResult ssr) {
		SearchResult result = new SearchResult(phrase);

		LatLon location = ssr.getLatLon(); // nullable

		String lang = phrase.getSettings().getLang();
		boolean transliterate = phrase.getSettings().isTransliterate();

		if (convertSpatialSearchResult(ssr, result, context, location, lang, transliterate) == null) {
			return null;
		}

		phrase.countUnknownWordsMatchMainResult(result);
		return result;
	}

	public SearchResult convertSpatialSearchResult(SpatialSearchResult ssr, SearchResult result,
	                                               SpatialSearchContext context, LatLon location,
	                                               String lang, boolean transliterate) {
		List<MapObject> objs = ssr.getObjects();

		result.spatialResult = ssr;
		result.location = location; // nullable
		result.spatialSearchVisibleLevel = ssr.visibleLevel();

		if (ssr.isPoiCategory()) {
			return convertPoiType(ssr, result, context);
		} else if (Algorithms.isNotEmpty(objs)) {
			return convertMapObjects(ssr, objs, result, lang, transliterate);
		}

		return null;
	}

	private SearchResult convertMapObjects(SpatialSearchResult ssr, List<MapObject> mapObjects,
	                                       SearchResult result, String lang, boolean transliterate) {
		MapObject obj = ssr.getMainObject();
		if (obj == null) {
			return null;
		}

		String extraNameMatch = ssr.getExtraNameMatch();

		if (obj instanceof Building b && b.isInterpolation() && Algorithms.isNotEmpty(extraNameMatch)) {
			result.localeName = extraNameMatch; // interpolated house number
		} else {
			result.localeName = obj.getName(lang, transliterate);
			result.otherNames = obj.getOtherNames(transliterate, result.localeName);
			if (Algorithms.isNotEmpty(extraNameMatch)) {
				result.localeName += " (" + extraNameMatch + ")"; // ref
			}
		}

		if (obj instanceof Amenity amenity) {
			result.objectType = ObjectType.POI;
			result.cityName = amenity.getCityFromTagGroups(lang);
		} else if (obj instanceof Street) {
			result.objectType = countStreetRefs(ssr) > 1 ? ObjectType.STREET_INTERSECTION : ObjectType.STREET;
			City city = SpatialTextSearchAPI.getSpatialCity(mapObjects);
			if (city != null) {
				result.relatedObject = city;
				result.localeRelatedObjectName = city.getName(lang, transliterate);
			}
		} else if (obj instanceof Building) {
			result.objectType = ObjectType.HOUSE;
			Street street = SpatialTextSearchAPI.getSpatialStreet(mapObjects);
			if (street != null) {
				result.relatedObject = street;
				result.localeRelatedObjectName = street.getName(lang, transliterate);
			}
			City city = SpatialTextSearchAPI.getSpatialCity(mapObjects);
			if (city != null) {
				SearchResult parent = new SearchResult(result.requiredSearchPhrase);
				parent.relatedObject = city;
				parent.localeRelatedObjectName = city.getName(lang, transliterate);
				result.parentSearchResult = parent;
			}
		} else if (obj instanceof City city) {
			if (city.getReferenceFile() instanceof BinaryMapIndexReader reader) {
				result.file = reader;
				result.relatedObject = reader;
				result.localeRelatedObjectName = reader.getRegionName();
			}
			CityType type = city.getType();
			if (type == CityType.CITY || type == CityType.TOWN) {
				result.objectType = ObjectType.CITY;
			} else if (type == CityType.POSTCODE) {
				result.objectType = ObjectType.POSTCODE;
			} else if (type == CityType.BOUNDARY) {
				result.objectType = ObjectType.BOUNDARY;
			} else {
				result.objectType = ObjectType.VILLAGE;
			}
		} else {
			result.objectType = ObjectType.LOCATION;
		}

		result.object = obj;
		result.priorityDistance = 1;
		result.priority = SEARCH_PRIORITY;
		result.preferredZoom = getPreferredZoom(result.objectType);

		return result;
	}

	private static Street getSpatialStreet(List<MapObject> objs) {
		for (MapObject obj : objs) {
			if (obj instanceof Street street) {
				return street;
			}
		}
		return null;
	}

	private static City getSpatialCity(List<MapObject> objs) {
		for (MapObject obj : objs) {
			if (obj instanceof City city) {
				return city;
			}
			if (obj instanceof Street street && street.getCity() != null) {
				return street.getCity();
			}
		}
		return null;
	}

	private SearchResult convertPoiType(SpatialSearchResult ssr, SearchResult result, SpatialSearchContext context) {
		SpatialPoiSearch.SpatialPoiType spatialPoiType = ssr.getPoiCategory(context.poiSearch);
		if (spatialPoiType == null) {
			return null;
		}
		Object object;
		String localeName;
		AbstractPoiType poiType = spatialPoiType.singleType;
		if (poiType != null) {
			object = poiType;
			localeName = PoiAdditionalLabels.getSearchName(poiType);
		} else if (spatialPoiType.poiSubType != null) {
			SpatialPoiSearch.SpatialPoiType local = spatialPoiType.getLocalType(context);
			object = new TopIndexFilter(local.poiSubType, poiTypes, local.poiAdditional);
			localeName = local.poiAdditional;
			SearchSettings settings = result.requiredSearchPhrase.getSettings();
			String lang = settings == null ? null
					: Algorithms.isEmpty(settings.getLang()) ? settings.getAppLang() : settings.getLang();
			result.alternateName = spatialPoiType.getAltName(context, lang);
		} else {
			return null;
		}
		result.object = object;
		result.objectType = ObjectType.POI_TYPE;
		result.localeName = localeName;
		result.priority = SEARCH_PRIORITY;
		result.priorityDistance = 0;
		result.preferredZoom = PREFERRED_POI_ZOOM;
		return result;
	}

	private int countStreetRefs(SpatialSearchResult spatialResult) {
		int count = 0;
		for (SpatialSearchResultRef ref : spatialResult.objs) {
			if (ref.atom.isStreet() && ref.atom.object instanceof Street) {
				count++;
			}
		}
		return count;
	}

	private int getPreferredZoom(ObjectType type) {
		if (type == ObjectType.HOUSE) {
			return PREFERRED_BUILDING_ZOOM;
		} else if (type == ObjectType.STREET) {
			return PREFERRED_STREET_ZOOM;
		} else if (type == ObjectType.STREET_INTERSECTION) {
			return PREFERRED_STREET_INTERSECTION_ZOOM;
		} else if (type == ObjectType.CITY || type == ObjectType.VILLAGE) {
			return PREFERRED_CITY_ZOOM;
		} else if (type == ObjectType.POSTCODE) {
			return PREFERRED_REGION_ZOOM;
		} else if (type == ObjectType.BOUNDARY) {
			return PREFERRED_REGION_ZOOM;
		} else if (type == ObjectType.POI) {
			return PREFERRED_POI_ZOOM;
		}
		return PREFERRED_DEFAULT_ZOOM;
	}
}
