package net.osmand.search;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

import net.osmand.ResultMatcher;
import net.osmand.data.City;
import net.osmand.data.LatLon;
import net.osmand.data.Street;
import net.osmand.osm.MapPoiTypes;
import net.osmand.search.SearchUICore.SearchResultCollection;
import net.osmand.search.SearchUICore.SearchResultMatcher;
import net.osmand.search.core.ObjectType;
import net.osmand.search.core.SearchCoreAPI;
import net.osmand.search.core.SearchCoreFactory;
import net.osmand.search.core.SearchCoreFactory.SearchStreetByCityAPI;
import net.osmand.search.core.SearchPhrase;
import net.osmand.search.core.SearchResult;
import net.osmand.search.core.SearchSettings;
import net.osmand.search.core.spatial.SpatialTextSearchAPI;
import net.osmand.util.MapUtils;

public class SearchUICoreGenericTest {


	@BeforeClass
	public static void setUp() {
		SearchUICoreTest.defaultSetup();
	}

	@Test
	public void testSearchSessionsFinishIndependently() throws InterruptedException {
		SearchUICore phone = new SearchUICore(MapPoiTypes.getDefault(), "en", false);
		phone.init(true);
		phone.updateSettings(phone.getSearchSettings().setOriginalLocation(new LatLon(48.85837, 2.29448)));
		SearchUICore car = phone.createSearchSession(false);
		SearchUICore poi = phone.createSearchSession(false);
		CountDownLatch finished = new CountDownLatch(3);
		phone.setOnResultsComplete(finished::countDown);
		car.setOnResultsComplete(finished::countDown);
		poi.setOnResultsComplete(finished::countDown);

		car.search("Debilly", true, null);
		phone.search("Paris", false, null);
		poi.search("Branly", false, null);

		Assert.assertTrue("A request on another screen must not cancel an active search",
				finished.await(10, TimeUnit.SECONDS));
		Assert.assertEquals("Debilly", car.getCurrentSearchResult().getPhrase().getText(true));
		Assert.assertEquals("Paris", phone.getCurrentSearchResult().getPhrase().getText(true));
		Assert.assertEquals("Branly", poi.getCurrentSearchResult().getPhrase().getText(true));
	}

	@Test
	public void testNestedAddressSelectionKeepsParentPhrase() {
		SearchUICore parent = new SearchUICore(MapPoiTypes.getDefault(), "en", false);
		SearchResult city = selectCity(parent, createCity());
		SearchUICore child = parent.createSearchSession(true);
		Assert.assertNull(parent.createSearchSession(false).getPhrase().getLastSelectedWord());
		SearchResult street = new SearchResult(child.getPhrase());
		street.objectType = ObjectType.STREET;
		street.localeName = "Khreshchatyk";
		child.selectSearchResult(street);

		Assert.assertSame(city, parent.getPhrase().getLastSelectedWord().getResult());
		Assert.assertEquals(2, child.getPhrase().getWords().size());
		Assert.assertSame(street, child.getPhrase().getLastSelectedWord().getResult());
	}

	@Test
	public void testSpatialPoiSearchAfterSelectingCity() {
		SearchUICore core = new SearchUICore(MapPoiTypes.getDefault(), "en", false);
		core.init(true);
		SpatialTextSearchAPI api = core.getApiByClass(SpatialTextSearchAPI.class);
		Assert.assertNotNull(api);

		SearchPhrase unselectedPhrase = core.resetPhrase("Kyiv pizzeria");
		Assert.assertTrue(api.isSearchAvailable(unselectedPhrase));
		Assert.assertTrue(api.getSearchPriority(unselectedPhrase) != -1);

		SearchResult cityResult = selectCity(core, createCity());
		SearchStreetByCityAPI cityApi = core.getApiByClass(SearchStreetByCityAPI.class);
		Assert.assertNotNull(cityApi);
		Assert.assertTrue("Selecting a city must still suggest streets",
				cityApi.getSearchPriority(core.getPhrase()) != -1);

		SearchPhrase selectedPhrase = core.resetPhrase("Kyiv pizzeria");
		Assert.assertSame(cityResult, selectedPhrase.getLastSelectedWord().getResult());
		Assert.assertEquals("pizzeria", selectedPhrase.getUnknownSearchPhrase());
		Assert.assertTrue(api.isSearchAvailable(selectedPhrase));
		Assert.assertTrue("Selecting a city must not disable spatial POI text search",
				api.getSearchPriority(selectedPhrase) != -1);
		Assert.assertTrue("Typed text must be handled by spatial search instead of the street list API",
				cityApi.getSearchPriority(selectedPhrase) == -1);
		Assert.assertTrue(core.immediateSearch("Kyiv pizzeria", cityResult.location).isSkipSorting());
	}

	@Test
	public void testSpatialSearchAfterSelectingCityWithoutFile() {
		SearchUICore core = new SearchUICore(MapPoiTypes.getDefault(), "en", false);
		core.init(true);
		City city = createCity();
		SearchResult cityResult = selectCity(core, city);
		Assert.assertNull(cityResult.file);
		Assert.assertNull(city.getReferenceFile());

		Street street = new Street(city);
		street.setName("Khreshchatyk");
		street.setLocation(cityResult.location);
		SpatialTextSearchAPI api = core.getApiByClass(SpatialTextSearchAPI.class);
		Assert.assertNotNull(api);
		// Keep the real API selection rules, replacing only the OBF lookup.
		core.apis.set(core.apis.indexOf(api), new SpatialTextSearchAPI(MapPoiTypes.getDefault()) {
			@Override
			public boolean search(SearchPhrase phrase, SearchResultMatcher resultMatcher) {
				SearchResult result = new SearchResult(phrase);
				result.object = street;
				result.objectType = ObjectType.STREET;
				result.localeName = street.getName();
				result.location = street.getLocation();
				return resultMatcher.publish(result);
			}
		});

		Assert.assertTrue(core.immediateSearch("Kyiv ", cityResult.location).getCurrentSearchResults().isEmpty());
		List<SearchResult> results = core.immediateSearch("Kyiv Khreshchatyk", cityResult.location)
				.getCurrentSearchResults();
		Assert.assertTrue("A city without a file must still allow spatial search results", results.size() == 1);
		SearchResult result = results.get(0);
		Assert.assertSame(street, result.object);
		Assert.assertSame(cityResult, result.requiredSearchPhrase.getLastSelectedWord().getResult());
		Assert.assertEquals("Kyiv Khreshchatyk", result.requiredSearchPhrase.getFullSearchPhrase());
	}

	@Test
	public void testSpatialSearchAfterSelectingBoundary() {
		SearchUICore core = new SearchUICore(MapPoiTypes.getDefault(), "en", false);
		core.init(true);
		City boundary = new City(City.CityType.BOUNDARY);
		boundary.setName("Kyiv Oblast");
		boundary.setLocation(50.4501, 30.5234);
		SearchResult boundaryResult = selectCity(core, boundary);

		SpatialTextSearchAPI api = core.getApiByClass(SpatialTextSearchAPI.class);
		Assert.assertNotNull(api);
		SearchPhrase phrase = core.resetPhrase("Kyiv Oblast pizzeria");
		Assert.assertSame(boundaryResult, phrase.getLastSelectedWord().getResult());
		Assert.assertTrue("Selecting a boundary must not disable spatial text search",
				api.getSearchPriority(phrase) != -1);
	}

	@Test
	public void testSpatialSearchApiForSearchTypes() {
		SearchUICore core = new SearchUICore(MapPoiTypes.getDefault(), "en", false);
		core.init(true);
		ObjectType[] addressTabTypes = {ObjectType.CITY, ObjectType.VILLAGE, ObjectType.POSTCODE, ObjectType.HOUSE,
				ObjectType.STREET_INTERSECTION, ObjectType.STREET, ObjectType.LOCATION, ObjectType.PARTIAL_LOCATION};
		ObjectType[] aidlAddressTypes = {ObjectType.CITY, ObjectType.VILLAGE, ObjectType.POSTCODE, ObjectType.STREET,
				ObjectType.HOUSE, ObjectType.STREET_INTERSECTION};

		assertSpatialTextSearch(core, null, "Khreshchatyk 22", true);
		assertSpatialTextSearch(core, addressTabTypes, "Khreshchatyk 22", true);
		assertSpatialTextSearch(core, aidlAddressTypes, "Khreshchatyk 22", true);
		assertSpatialTextSearch(core, new ObjectType[] {ObjectType.CITY, ObjectType.VILLAGE}, "Kiev", false);
		assertSpatialTextSearch(core, new ObjectType[] {ObjectType.CITY}, "Kiev", false);
		assertSpatialTextSearch(core, new ObjectType[] {ObjectType.POSTCODE}, "0100", false);
		assertSpatialTextSearch(core, new ObjectType[0], "Khreshchatyk", false);
		Assert.assertFalse(isApiRunning(core, SearchCoreFactory.SearchAddressByNameAPI.class,
				setSearchTypes(core, new ObjectType[0], "Khreshchatyk")));

		setSearchTypes(core, addressTabTypes, "");
		selectCity(core, createCity());
		SearchPhrase streetsPhrase = core.resetPhrase("Kyiv Khreshch");
		Assert.assertTrue("Typed text must filter the streets of the city selected on the address tab",
				isApiRunning(core, SearchStreetByCityAPI.class, streetsPhrase));
		Assert.assertFalse(isApiRunning(core, SpatialTextSearchAPI.class, streetsPhrase));

		setSearchTypes(core, null, "");
		SearchResult group = new SearchResult(core.resetPhrase("Revgroup"));
		group.objectType = ObjectType.FAVORITE_GROUP;
		group.localeName = "Revgroup";
		core.selectSearchResult(group);
		SearchPhrase groupPhrase = core.resetPhrase("Revgroup Khreshch");
		Assert.assertFalse("Only favorites are searched inside a favorites group",
				isApiRunning(core, SpatialTextSearchAPI.class, groupPhrase));
	}

	private void assertSpatialTextSearch(SearchUICore core, ObjectType[] searchTypes, String text, boolean spatial) {
		SearchPhrase phrase = setSearchTypes(core, searchTypes, text);
		String types = searchTypes == null ? "null" : Arrays.toString(searchTypes);
		Assert.assertEquals("Spatial text search for types " + types,
				spatial, isApiRunning(core, SpatialTextSearchAPI.class, phrase));
		if (searchTypes != null && searchTypes.length > 0) {
			Assert.assertEquals("Address by name search for types " + types,
					!spatial, isApiRunning(core, SearchCoreFactory.SearchAddressByNameAPI.class, phrase));
		}
	}

	private SearchPhrase setSearchTypes(SearchUICore core, ObjectType[] searchTypes, String text) {
		SearchSettings settings = searchTypes == null
				? core.getSearchSettings().resetSearchTypes()
				: core.getSearchSettings().setSearchTypes(searchTypes);
		core.updateSettings(settings.setEmptyQueryAllowed(true));
		return core.resetPhrase(text);
	}

	private boolean isApiRunning(SearchUICore core, Class<? extends SearchCoreAPI> cl, SearchPhrase phrase) {
		for (SearchCoreAPI api : core.apis) {
			if (cl.isInstance(api) && api.isSearchAvailable(phrase) && api.getSearchPriority(phrase) != -1) {
				return true;
			}
		}
		return false;
	}


	@Test
	public void testDuplicates() throws IOException {
		SearchSettings ss = new SearchSettings((SearchSettings)null);
		ss = ss.setOriginalLocation(new LatLon(0, 0));
		SearchPhrase phrase = SearchPhrase.emptyPhrase(ss);
		SearchResultCollection cll = new SearchUICore.SearchResultCollection(phrase);
		List<SearchResult> rs = new ArrayList<>();
		SearchResult a1 = searchResult(rs, phrase, "a", 100);
		SearchResult b2 = searchResult(rs, phrase, "b", 200);
		SearchResult b1 = searchResult(rs, phrase, "b", 100);
		/*SearchResult a3 = */ searchResult(rs, phrase, "a", 100);
		cll.addSearchResults(rs, true, true);
		Assert.assertEquals(3, cll.getCurrentSearchResults().size());
		Assert.assertSame(a1, cll.getCurrentSearchResults().get(0));
		Assert.assertSame(b1, cll.getCurrentSearchResults().get(1));
		Assert.assertSame(b2, cll.getCurrentSearchResults().get(2));
	}
	
	@Test
	public void testNoResort() throws IOException {
		SearchSettings ss = new SearchSettings((SearchSettings)null);
		ss = ss.setOriginalLocation(new LatLon(0, 0));
		SearchPhrase phrase = SearchPhrase.emptyPhrase(ss);
		SearchResultCollection cll = new SearchUICore.SearchResultCollection(phrase);
		List<SearchResult> rs = new ArrayList<>();
		SearchResult a1 = searchResult(rs, phrase, "a", 100);
		cll.addSearchResults(rs, false, true);
		rs.clear();
		
		SearchResult b2 = searchResult(rs, phrase, "b", 200);
		cll.addSearchResults(rs, false, true);
		rs.clear();
		
		SearchResult b1 = searchResult(rs, phrase, "b", 100);
		cll.addSearchResults(rs, false, true);
		rs.clear();
		
		/*SearchResult a3 = */ searchResult(rs, phrase, "a", 100);
		cll.addSearchResults(rs, false, true);
		rs.clear();
		
		Assert.assertEquals(3, cll.getCurrentSearchResults().size());
		Assert.assertSame(a1, cll.getCurrentSearchResults().get(0));
		Assert.assertSame(b2, cll.getCurrentSearchResults().get(1));
		Assert.assertSame(b1, cll.getCurrentSearchResults().get(2));
		
		
		
	}
	
	
	@Test
	public void testNoResortDuplicate() throws IOException {
		SearchSettings ss = new SearchSettings((SearchSettings)null);
		ss = ss.setOriginalLocation(new LatLon(0, 0));
		SearchPhrase phrase = SearchPhrase.emptyPhrase(ss);
		SearchResultCollection cll = new SearchUICore.SearchResultCollection(phrase);
		List<SearchResult> rs = new ArrayList<>();
		SearchResult a1 = searchResult(rs, phrase, "a", 100);
		SearchResult b2 = searchResult(rs, phrase, "b", 200);
		SearchResult b1 = searchResult(rs, phrase, "b", 100);
		cll.addSearchResults(rs, false, true);
		rs.clear();
		/*SearchResult a3 = */ searchResult(rs, phrase, "a", 100);
		cll.addSearchResults(rs, false, true);
		rs.clear();
		
		Assert.assertEquals(3, cll.getCurrentSearchResults().size());
		Assert.assertSame(a1, cll.getCurrentSearchResults().get(0));
		Assert.assertSame(b1, cll.getCurrentSearchResults().get(1));
		Assert.assertSame(b2, cll.getCurrentSearchResults().get(2));
	}

	@Test
	public void testSpatialSearchRadiusIncreasedAfterAllLevelsShown() throws InterruptedException {
		// #26250: once the "Show more" levels are shown, "Increase search radius" takes the maps within 500 km,
		// then 700 km. The dialog replaces the rows then: appended, they came twice (#25940)
		SearchUICore core = new SearchUICore(MapPoiTypes.getDefault(), "en", false);
		core.init(true);
		core.registerAPI(new SpatialTextSearchAPI(MapPoiTypes.getDefault()) {
			@Override
			public boolean search(SearchPhrase phrase, SearchResultMatcher resultMatcher) {
				for (int level = 0; level < 2; level++) {
					SearchResult r = new SearchResult(phrase);
					r.localeName = "Tatranská magistrála";
					r.objectType = ObjectType.POI;
					r.location = new LatLon(49.1 + level, 19.6);
					r.spatialSearchVisibleLevel = level;
					resultMatcher.publish(r);
				}
				return true;
			}
		});
		core.updateSettings(core.getSearchSettings().setOriginalLocation(new LatLon(49.08, 19.61)));
		CountDownLatch finished = new CountDownLatch(1);
		core.search("Tatranska magistrala", false, new ResultMatcher<SearchResult>() {
			@Override
			public boolean publish(SearchResult object) {
				if (object.objectType == ObjectType.SEARCH_FINISHED) {
					finished.countDown();
				}
				return true;
			}

			@Override
			public boolean isCancelled() {
				return false;
			}
		});
		Assert.assertTrue(finished.await(10, TimeUnit.SECONDS));

		SearchResultCollection shown = new SearchResultCollection(core.getPhrase(), true)
				.addSearchResults(core.getCurrentSearchResult().getCurrentSearchResults(), false, true);
		Assert.assertEquals(1, shown.getVisibleSpatialSearchResults().size());
		Assert.assertTrue(shown.showMoreSpatialSearchResults());
		Assert.assertEquals(2, shown.getVisibleSpatialSearchResults().size());
		Assert.assertFalse(shown.hasMoreSpatialSearchResults());
		SearchPhrase phrase = core.getPhrase();
		Assert.assertTrue(core.isSearchMoreAvailable(phrase));
		Assert.assertEquals(300 * 1000, core.getMinimalSearchRadius(phrase));
		Assert.assertTrue(core.isSpatialSearchRadius(phrase));
		Assert.assertEquals(500 * 1000, core.getNextSearchRadius(phrase));

		core.updateSettings(core.getSearchSettings().setRadiusLevel(2));
		phrase = core.resetPhrase("Tatranska magistrala");
		Assert.assertTrue(core.isSearchMoreAvailable(phrase));
		Assert.assertEquals(500 * 1000, core.getMinimalSearchRadius(phrase));
		Assert.assertEquals(700 * 1000, core.getNextSearchRadius(phrase));

		core.updateSettings(core.getSearchSettings().setRadiusLevel(3));
		phrase = core.resetPhrase("Tatranska magistrala");
		Assert.assertFalse(core.isSearchMoreAvailable(phrase));
		Assert.assertEquals(700 * 1000, core.getMinimalSearchRadius(phrase));
	}

	@Test
	public void testCategoryRadiusIsNotSpatialSearchRadius() {
		// a selected category is searched by its own api in 10 km steps, rounded as in the classic search
		SearchUICore core = new SearchUICore(MapPoiTypes.getDefault(), "en", false);
		core.init(true);
		SearchResult category = new SearchResult(core.resetPhrase("Charging station"));
		category.object = MapPoiTypes.getDefault().getPoiTypeByKey("charging_station");
		category.objectType = ObjectType.POI_TYPE;
		category.localeName = "Charging station";
		category.location = new LatLon(48.8735, 2.35);
		core.selectSearchResult(category);

		SearchPhrase phrase = core.getPhrase();
		Assert.assertNotNull(category.object);
		Assert.assertEquals(10 * 1000, core.getMinimalSearchRadius(phrase));
		Assert.assertFalse(core.isSpatialSearchRadius(phrase));
	}

	private City createCity() {
		City city = new City(City.CityType.CITY);
		city.setName("Kyiv");
		city.setLocation(50.4501, 30.5234);
		return city;
	}

	private SearchResult selectCity(SearchUICore core, City city) {
		SearchResult result = new SearchResult(core.resetPhrase(city.getName()));
		result.object = city;
		result.objectType = ObjectType.CITY;
		result.localeName = city.getName();
		result.location = city.getLocation();
		core.selectSearchResult(result);
		return result;
	}

	private SearchResult searchResult(List<SearchResult> rs, SearchPhrase phrase, String text, int dist) {
		SearchResult res = new SearchResult(phrase);
		res.localeName = text;
		double d1 = MapUtils.getDistance(0, 0, 0, 1);
		res.location = new LatLon(0, dist / d1);
		rs.add(res);
		return res;
	}

	
}
