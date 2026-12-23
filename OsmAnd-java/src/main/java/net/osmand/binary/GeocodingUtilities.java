package net.osmand.binary;

import net.osmand.CollatorStringMatcher.StringMatcherMode;
import net.osmand.PlatformUtil;
import net.osmand.ResultMatcher;
import net.osmand.binary.BinaryMapAddressReaderAdapter.CityBlocks;
import net.osmand.binary.BinaryMapIndexReader.SearchRequest;
import net.osmand.binary.BinaryMapRouteReaderAdapter.RouteRegion;
import net.osmand.data.Building;
import net.osmand.data.City;
import net.osmand.data.LatLon;
import net.osmand.data.MapObject;
import net.osmand.data.Street;
import net.osmand.router.BinaryRoutePlanner;
import net.osmand.router.BinaryRoutePlanner.RouteSegmentPoint;
import net.osmand.router.RoutePlannerFrontEnd.RouteCalculationMode;
import net.osmand.router.RoutingConfiguration.RoutingMemoryLimits;
import net.osmand.router.RoutePlannerFrontEnd;
import net.osmand.router.RoutingConfiguration;
import net.osmand.router.RoutingContext;
import net.osmand.search.core.SearchPhrase;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;
import net.osmand.util.SearchAlgorithms;

import org.apache.commons.logging.Log;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class GeocodingUtilities {

	static final Log LOG = PlatformUtil.getLog(GeocodingUtilities.class);

	// Location to test parameters https://www.openstreetmap.org/#map=18/53.896473/27.540071 (hno 44)
	// BUG https://www.openstreetmap.org/#map=19/50.9356/13.35348 (hno 26) street is 
	public static final float THRESHOLD_MULTIPLIER_SKIP_STREETS_AFTER = 5;
	public static final float STOP_SEARCHING_STREET_WITH_MULTIPLIER_RADIUS = 250;
	public static final float STOP_SEARCHING_STREET_WITHOUT_MULTIPLIER_RADIUS = 400;

	public static final int DISTANCE_STREET_NAME_PROXIMITY_BY_NAME = 15000;
	public static final float DISTANCE_STREET_FROM_CLOSEST_WITH_SAME_NAME = 7500;
	public static final float DISTANCE_STREET_FROM_CITY_BBOX = 2000;

	public static final float THRESHOLD_MULTIPLIER_SKIP_BUILDINGS_AFTER = 1.5f;
	public static final float DISTANCE_BUILDING_PROXIMITY = 100;
	public static final int DISTANCE_STREET_FROM_BUILDING = 5000;
	
	public static int GEOCODING_POI_MEMORY = 512; 


	public static final Comparator<GeocodingResult> DISTANCE_COMPARATOR = new Comparator<GeocodingResult>() {

		@Override
		public int compare(GeocodingResult o1, GeocodingResult o2) {
			if ((int) o1.getDistance() == (int) o2.getDistance()) {
				return Double.compare(o1.getCityDistance(), o2.getCityDistance());
			}
			return Double.compare(o1.getDistance(), o2.getDistance());
		}
	};

	public static class GeocodingResult {
		public GeocodingResult() {
		}

		public GeocodingResult(GeocodingResult r) {
			this.searchPoint = r.searchPoint;
			this.regionFP = r.regionFP;
			this.regionLen = r.regionLen;
			this.connectionPoint = r.connectionPoint;
			this.streetName = r.streetName;
			this.point = r.point;
			this.building = r.building;
			this.city = r.city;
			this.street = r.street;
		}

		// input
		public LatLon searchPoint;
		// 1st step
		public LatLon connectionPoint;
		public long regionFP;
		public long regionLen;
		public RouteSegmentPoint point;
		public String streetName;
		// 2nd step, findStreetAndBuildings: the street, the building and the city
		public Building building;
		public String buildingInterpolation;
		public Street street;
		public City city;
		private double dist = -1;
		private double cityDist = -1;

		public LatLon getLocation() {
			return connectionPoint;
		}

		public double getSortDistance() {
			double dist = getDistance();
			if (dist > 0 && building == null) {
				// add extra distance to match buildings first 
				return dist + 50;
			}
			return dist;
		}
		public double getDistance() {
			if (dist == -1 && searchPoint != null) {
				if (connectionPoint != null) {
					dist = MapUtils.getDistance(connectionPoint, searchPoint);
				} else if (building == null && point != null) {
					// Need distance between searchPoint and nearest RouteSegmentPoint here, to approximate distance from neareest named road
					dist = Math.sqrt(point.distToProj);
				}
			}
			return dist;
		}
		
		public String getBuildingString() {
			if (building != null) {
				if(buildingInterpolation != null) {
					return buildingInterpolation;
				} else {
					return building.getName();
				}
			}
			return null;
		}

		public void resetDistance() {
			dist = -1;
			getDistance();
		}

		public double getCityDistance() {
			if (cityDist == -1 && city != null && searchPoint != null) {
				cityDist = MapUtils.getDistance(city.getLocation(), searchPoint);
			}
			return cityDist;
		}

		@Override
		public String toString() {
			StringBuilder bld = new StringBuilder();
			String bldStr = getBuildingString();
			if (bldStr != null) {
				bld.append(bldStr);
			}
			if (street != null) {
				bld.append(" str. ").append(street.getName()).append(" city ").append(city.getName());
			} else if (streetName != null) {
				bld.append(" str. ").append(streetName);
			} else if (city != null) {
				bld.append(" city ").append(city.getName());
			}
			if (getDistance() > 0) {
				bld.append(" dist=").append((int) getDistance());
			}
			return bld.toString();
		}
	}


	public List<GeocodingResult> reverseGeocodingSearch(RoutingContext ctx, double lat, double lon, boolean allowEmptyNames) throws IOException {
		RoutePlannerFrontEnd rp = new RoutePlannerFrontEnd();
		List<GeocodingResult> lst = new ArrayList<GeocodingUtilities.GeocodingResult>();
		List<RouteSegmentPoint> listR = new ArrayList<BinaryRoutePlanner.RouteSegmentPoint>();
		// we allow duplications to search in both files for boundary regions 
		// here we use same code as for normal routing, so we take into account current profile and sort by priority & distance
		RouteSegmentPoint best = rp.findRouteSegment(lat, lon, ctx, listR, false, true);
		if (best != null) {
			best.others = null;
			listR.add(0, best);
		}
		double distSquare = 0;
		Map<String, List<RouteRegion>> streetNames = new HashMap<>();
		for (RouteSegmentPoint p : listR) {
			RouteDataObject road = p.getRoad();
//			System.out.println(road.toString() +  " " + Math.sqrt(p.distSquare));
			String name = Algorithms.isEmpty(road.getName()) ? road.getRef("", false, true) : road.getName();
			if (allowEmptyNames || !Algorithms.isEmpty(name)) {
				if (distSquare == 0 || distSquare > p.distToProj) {
					distSquare = p.distToProj;
				}
				GeocodingResult sr = new GeocodingResult();
				sr.searchPoint = new LatLon(lat, lon);
				sr.streetName = name == null ? "" : name;
				sr.point = p;
				sr.connectionPoint = new LatLon(MapUtils.get31LatitudeY(p.preciseY), MapUtils.get31LongitudeX(p.preciseX));
				sr.regionFP = road.region.getFilePointer();
				sr.regionLen = road.region.getLength();
				List<RouteRegion> plst = streetNames.get(sr.streetName);
				if (plst == null) {
					plst = new ArrayList<BinaryMapRouteReaderAdapter.RouteRegion>();
					streetNames.put(sr.streetName, plst);
				}
				if (!plst.contains(road.region)) {
					plst.add(road.region);
					lst.add(sr);
				}
			}
			if (p.distToProj > STOP_SEARCHING_STREET_WITH_MULTIPLIER_RADIUS * STOP_SEARCHING_STREET_WITH_MULTIPLIER_RADIUS &&
					distSquare != 0 && p.distToProj > THRESHOLD_MULTIPLIER_SKIP_STREETS_AFTER * distSquare) {
				break;
			}
			if (p.distToProj > STOP_SEARCHING_STREET_WITHOUT_MULTIPLIER_RADIUS * STOP_SEARCHING_STREET_WITHOUT_MULTIPLIER_RADIUS) {
				break;
			}
		}
		Collections.sort(lst, GeocodingUtilities.DISTANCE_COMPARATOR);
		return lst;
	}

	private List<String> prepareStreetName(String streetName, boolean includeCommonWords) {
		List<String> words = new ArrayList<>();
		// "Tempelhofer Damm" == "Tempelhofer Damm (Tempelhof-Schöneberg)"
		for (String word : SearchAlgorithms.splitAndNormalize(SearchPhrase.stripBraces(streetName), true)) {
			if (Algorithms.isNotEmpty(word) && (includeCommonWords || CommonWords.getInstance().getCommonGeocoding(word) == -1)) {
				words.add(word);
			}
		}
		return words; // keep original order ("NC 42" - search by "NC" not by "42")
	}
	
	private boolean matchStreetName(String s1, String s2, boolean matchWithCommonWords, StreetsCache cache) {
		if (Algorithms.isEmpty(s1) || Algorithms.isEmpty(s2)) {
			return false;
		}
		if (Algorithms.stringsEqual(s1, s2)) {
			return true;
		}

		List<String> s1words = sortedWords(s1, false, cache);
		if (!s1words.isEmpty() && s1words.equals(sortedWords(s2, false, cache))) {
			return true;
		}

		if (matchWithCommonWords) {
			s1words = sortedWords(s1, true, cache);
			return !s1words.isEmpty() && s1words.equals(sortedWords(s2, true, cache));
		}

		return false;
	}

	private List<String> sortedWords(String name, boolean includeCommonWords, StreetsCache cache) {
		String key = includeCommonWords ? "+" + name : "-" + name;
		List<String> words = cache == null ? null : cache.words.get(key);
		if (words == null) {
			// Strip dashes before split to match "NC 42" == "NC-42"
			words = prepareStreetName(name.replace("-", " "), includeCommonWords);
			// the sort only brings both word lists to one order before equals(), plain string order is enough
			Collections.sort(words);
			if (cache != null) {
				cache.words.put(key, words);
			}
		}
		return words;
	}

	// the street with the name of the road in the address index and the buildings on it within
	// DISTANCE_BUILDING_PROXIMITY of the point: buildings first, the street after them, the road
	// itself when no street matches
	public List<GeocodingResult> findStreetAndBuildings(final GeocodingResult road, BinaryMapIndexReader reader,
			double knownMinBuildingDistance, final ResultMatcher<GeocodingResult> result) throws IOException {
		return findStreetAndBuildings(road, reader, knownMinBuildingDistance, result, null);
	}

	// the roads of one lookup lie within a few hundred metres of the point and many share the query word
	// ("calle"): the name index is searched once per word around the point, and every street has its
	// buildings loaded once
	private static class StreetsCache {

		private static final int MARGIN = 1000;

		private final Map<String, List<Street>> streets = new HashMap<>();
		private final Set<Street> withBuildings = Collections.newSetFromMap(new IdentityHashMap<>());
		private final Map<String, List<String>> words = new HashMap<>();

		List<Street> getStreets(BinaryMapIndexReader reader, String word, int radius, LatLon point,
				ResultMatcher<GeocodingResult> result) throws IOException {
			String key = System.identityHashCode(reader) + " " + radius + " " + word;
			List<Street> list = streets.get(key);
			if (list == null) {
				List<Street> found = new ArrayList<>();
				SearchRequest<MapObject> req = BinaryMapIndexReader.buildAddressByNameRequest(
						new ResultMatcher<MapObject>() {
							@Override
							public boolean publish(MapObject object) {
								if (object instanceof Street street) {
									found.add(street);
								}
								return false;
							}

							@Override
							public boolean isCancelled() {
								return result != null && result.isCancelled();
							}
						}, word, StringMatcherMode.CHECK_EQUALS_FROM_SPACE);
				req.setBBoxRadius(point.getLatitude(), point.getLongitude(), radius + MARGIN);
				reader.searchAddressDataByName(req);
				list = found;
				streets.put(key, list);
			}
			return list;
		}
	}

	private List<GeocodingResult> findStreetAndBuildings(final GeocodingResult road, BinaryMapIndexReader reader,
			double knownMinBuildingDistance, final ResultMatcher<GeocodingResult> result, StreetsCache cache)
			throws IOException {
		final List<GeocodingResult> streetsList = new ArrayList<GeocodingResult>();

		List<String> streetNamesUsed = prepareStreetName(road.streetName, false);

		boolean addCommonWords = false;
		for (String word : streetNamesUsed) {
			if (SearchAlgorithms.isNumber2Letters(word)) {
				addCommonWords = true; // 1-я Цэнтральная вуліца
				break;
			}
		}

		if (streetNamesUsed.isEmpty() || addCommonWords) {
			streetNamesUsed = prepareStreetName(road.streetName, true);
			addCommonWords = true;
		}

		final boolean addCommonWordsFinal = addCommonWords;
		if (!streetNamesUsed.isEmpty()) {
			String longestWord = "";
			for (int i = 0; i < streetNamesUsed.size(); i++) {
				String s = streetNamesUsed.get(i);
				if (s.length() > longestWord.length()) {
					longestWord = s;
				}
			}
			SearchRequest<MapObject> req = BinaryMapIndexReader.buildAddressByNameRequest(
					new ResultMatcher<MapObject>() {
						@Override
						public boolean publish(MapObject object) {
							return object instanceof Street that && addStreet(road, that, addCommonWordsFinal, streetsList, null);
						}

						@Override
						public boolean isCancelled() {
							return result != null && result.isCancelled();
						}
					}, longestWord, StringMatcherMode.CHECK_EQUALS_FROM_SPACE);
			req.setBBoxRadius(road.getLocation().getLatitude(), road.getLocation().getLongitude(), DISTANCE_STREET_NAME_PROXIMITY_BY_NAME);
			if (cache == null) {
				reader.searchAddressDataByName(req);
			} else {
				// the same box test the name index does, on the zoom 16 tile of the street
				for (Street street : cache.getStreets(reader, longestWord, DISTANCE_STREET_NAME_PROXIMITY_BY_NAME, road.searchPoint, result)) {
					int x16 = (MapUtils.get31TileNumberX(street.getLocation().getLongitude()) >> 15) << 15;
					int y16 = (MapUtils.get31TileNumberY(street.getLocation().getLatitude()) >> 15) << 15;
					if (req.contains(x16, y16, x16, y16)) {
						addStreet(road, street, addCommonWordsFinal, streetsList, cache);
					}
				}
			}
		}

		final List<GeocodingResult> res = new ArrayList<GeocodingResult>();
		if (streetsList.size() == 0) {
			res.add(road);
		} else {
			Collections.sort(streetsList, DISTANCE_COMPARATOR);
			double streetDistance = 0;
			boolean isBuildingFound = knownMinBuildingDistance > 0;
			for (GeocodingResult street : streetsList) {
				if (streetDistance == 0) {
					streetDistance = street.getDistance();
				} else if (isBuildingFound && street.getDistance() > streetDistance + DISTANCE_STREET_FROM_CLOSEST_WITH_SAME_NAME) {
					continue;
				}
				street.resetDistance();//reset to road projection
				street.connectionPoint = road.connectionPoint;
				final List<GeocodingResult> streetBuildings = loadStreetBuildings(road, reader, street, cache);
				Collections.sort(streetBuildings, DISTANCE_COMPARATOR);
				if (streetBuildings.size() > 0) {
					Iterator<GeocodingResult> it = streetBuildings.iterator();
					if (knownMinBuildingDistance == 0) {
						GeocodingResult firstBld = it.next();
						knownMinBuildingDistance = firstBld.getDistance();
						isBuildingFound = true;  
						res.add(firstBld);
					}
					while (it.hasNext()) {
						GeocodingResult nextBld = it.next();
						if (nextBld.getDistance() > knownMinBuildingDistance
								* THRESHOLD_MULTIPLIER_SKIP_BUILDINGS_AFTER) {
							break;
						}
						res.add(nextBld);
					}
				}
				res.add(street);
			}
		}
		Collections.sort(res, DISTANCE_COMPARATOR);
		return res;
	}

	public void filterDuplicateRegionResults(final List<GeocodingResult> res) {
		Collections.sort(res, DISTANCE_COMPARATOR);
		// filter duplicate city results (when building is in both regions on boundary)
		for (int i = 0; i < res.size() - 1;) {
			int cmp = cmpResult(res.get(i), res.get(i + 1));
			if (cmp > 0) {
				res.remove(i);
			} else if (cmp < 0) {
				res.remove(i + 1);
			} else {
				// nothing to delete
				i++;
			}
		}
	}

	private int cmpResult(GeocodingResult gr1, GeocodingResult gr2) {
		// the same street, or the same house number on it, from two maps or from two cities of one map;
		// the street name too (not only the name of the road it was found for), the nearer one on equal cities
		boolean eqStreet = Algorithms.stringsEqual(gr1.streetName, gr2.streetName) && gr1.street != null
				&& gr2.street != null && Algorithms.stringsEqual(gr1.street.getName(), gr2.street.getName());
		if (eqStreet) {
			boolean sameObj = false;
			if (gr1.city != null && gr2.city != null) {
				if (gr1.building != null && gr2.building != null) {
					if (Algorithms.stringsEqual(gr1.getBuildingString(), gr2.getBuildingString())) {
						// same building
						sameObj = true;
					}
				} else if (gr1.building == null && gr2.building == null) {
					// same street
					sameObj = true;
				}
			}
			if (sameObj) {
				double cityDist1 = MapUtils.getDistance(gr1.searchPoint, gr1.city.getLocation());
				double cityDist2 = MapUtils.getDistance(gr2.searchPoint, gr2.city.getLocation());
				if (cityDist1 <= cityDist2) {
					return -1;
				} else {
					return 1;
				}
			}
		}
		return 0;
	}

	private List<GeocodingResult> loadStreetBuildings(final GeocodingResult road, BinaryMapIndexReader reader,
			GeocodingResult street, StreetsCache cache) throws IOException {
		final List<GeocodingResult> streetBuildings = new ArrayList<GeocodingResult>();
		if (cache == null || cache.withBuildings.add(street.street)) {
			reader.preloadBuildings(street.street, null, null);
		}
//		log.info("Preload buildings " + street.street.getName() + " " + street.city.getName() + " " + street.street.getId());
		for (Building b : street.street.getBuildings()) {
			if (b.getLatLon2() != null) {
				double slat = b.getLocation().getLatitude();
				double slon = b.getLocation().getLongitude();
				double tolat = b.getLatLon2().getLatitude();
				double tolon = b.getLatLon2().getLongitude();
				double coeff = MapUtils.getProjectionCoeff(road.searchPoint.getLatitude(), road.searchPoint.getLongitude(),
						slat, slon, tolat, tolon);
				double plat = slat + (tolat - slat) * coeff;
				double plon = slon + (tolon - slon) * coeff;
				if (MapUtils.getDistance(road.searchPoint, plat, plon) < DISTANCE_BUILDING_PROXIMITY) {
					GeocodingResult bld = new GeocodingResult(street);
					bld.building = b;
					//bld.connectionPoint = b.getLocation();
					bld.connectionPoint = new LatLon(plat, plon);
					streetBuildings.add(bld);
					String nm = b.getInterpolationName(coeff);
					if(!Algorithms.isEmpty(nm)) {
						bld.buildingInterpolation = nm;
					}
				}

			} else if (MapUtils.getDistance(b.getLocation(), road.searchPoint) < DISTANCE_BUILDING_PROXIMITY) {
				GeocodingResult bld = new GeocodingResult(street);
				bld.building = b;
				bld.connectionPoint = b.getLocation();
				streetBuildings.add(bld);
			}
		}
		return streetBuildings;
	}
	
	private boolean addStreet(GeocodingResult road, Street street, boolean matchWithCommonWords,
			List<GeocodingResult> streetsList, StreetsCache cache) {
		// "<Segré>" holds the houses of a place without a street, it is not a street named after the place
		if (street.getName().startsWith("<")) {
			return false;
		}
		if (!matchStreetName(road.streetName, street.getName(), matchWithCommonWords, cache)) {
			return false;
		}
		double d = MapUtils.getDistance(street.getLocation(), road.searchPoint.getLatitude(),
				road.searchPoint.getLongitude());
		// double check to support old format
		if (d >= DISTANCE_STREET_NAME_PROXIMITY_BY_NAME) {
			return false;
		}
		// the box of a city holds its boundary and its streets: a road far outside it is another street (#23101)
		int[] bbox = street.getCity() == null ? null : street.getCity().getBbox31();
		if (bbox != null) {
			int x = MapUtils.get31TileNumberX(road.getLocation().getLongitude());
			int y = MapUtils.get31TileNumberY(road.getLocation().getLatitude());
			int bx = Math.max(bbox[0], Math.min(bbox[2], x));
			int by = Math.max(bbox[1], Math.min(bbox[3], y));
			if (MapUtils.measuredDist31(x, y, bx, by) > DISTANCE_STREET_FROM_CITY_BBOX) {
				return false;
			}
		}
		GeocodingResult rs = new GeocodingResult(road);
		rs.street = street;
		// set connection point to sort
		rs.connectionPoint = rs.street.getLocation();
		rs.city = rs.street.getCity();
		rs.dist = d;
		streetsList.add(rs);
		return true;
	}

	private List<GeocodingResult> findBuildingsAround(GeocodingResult road, BinaryMapIndexReader reader,
			StreetsCache cache, ResultMatcher<GeocodingResult> cancel) throws IOException {
		LatLon point = road.searchPoint;
		int x31 = MapUtils.get31TileNumberX(point.getLongitude());
		int y31 = MapUtils.get31TileNumberY(point.getLatitude());
		List<City> cities = new ArrayList<>();
		SearchRequest<City> cityRequest = BinaryMapIndexReader.buildAddressRequest(new ResultMatcher<City>() {
			@Override
			public boolean publish(City city) {
				int[] bbox = city.getBbox31();
				if (bbox == null ? MapUtils.getDistance(city.getLocation(), point) < DISTANCE_STREET_FROM_BUILDING
						: x31 >= bbox[0] && x31 <= bbox[2] && y31 >= bbox[1] && y31 <= bbox[3]) {
					cities.add(city);
				}
				return false;
			}

			@Override
			public boolean isCancelled() {
				return cancel != null && cancel.isCancelled();
			}
		});
		reader.getCities(cityRequest, CityBlocks.CITY_TOWN_TYPE, null, null);
		reader.getCities(cityRequest, CityBlocks.VILLAGES_TYPE, null, null);
		List<Street> streets = new ArrayList<>();
		for (City city : cities) {
			if (cancel != null && cancel.isCancelled()) {
				break;
			}
			streets.addAll(reader.searchStreetsByBuilding(city, point, DISTANCE_STREET_FROM_BUILDING,
					(int) DISTANCE_BUILDING_PROXIMITY));
		}
		List<GeocodingResult> buildings = new ArrayList<>();
		for (Street street : streets) {
			if (cancel != null && cancel.isCancelled()) {
				break;
			}
			GeocodingResult result = new GeocodingResult(road);
			result.street = street;
			result.streetName = street.getName();
			result.city = street.getCity();
			buildings.addAll(loadStreetBuildings(road, reader, result, cache));
		}
		return buildings;
	}

	public static RoutingContext buildDefaultContextForPOI(BinaryMapIndexReader index) throws FileNotFoundException, IOException {
		BinaryMapIndexReader geocoding = new BinaryMapIndexReader(new RandomAccessFile(index.getFile(), "r"), index);
		RoutingMemoryLimits memoryLimit = new RoutingMemoryLimits(GEOCODING_POI_MEMORY, GEOCODING_POI_MEMORY);
		RoutingConfiguration config = RoutingConfiguration.getDefault().build("car", memoryLimit);
		RoutingContext ctx = new RoutePlannerFrontEnd().buildRoutingContext(config, null, new BinaryMapIndexReader[] {geocoding}, RouteCalculationMode.NORMAL);
		return ctx;
	}

	public List<GeocodingResult> findAddresses(List<BinaryMapIndexReader> list, List<GeocodingResult> res) throws IOException {
		return findAddresses(list, res, null);
	}

	// the addresses of the roads found by reverseGeocodingSearch: the street and the buildings of
	// every road, duplicates from neighbouring maps and buildings far behind the nearest dropped,
	// nearest first; stops early when the matcher is cancelled
	public List<GeocodingResult> findAddresses(List<BinaryMapIndexReader> list, List<GeocodingResult> res,
			ResultMatcher<GeocodingResult> cancel) throws IOException {
		return findAddresses(list, res, res.isEmpty() ? null : res.get(0).searchPoint, cancel);
	}

	public List<GeocodingResult> findAddresses(List<BinaryMapIndexReader> list, List<GeocodingResult> res, LatLon point,
			ResultMatcher<GeocodingResult> cancel) throws IOException {
		List<GeocodingResult> complete = new ArrayList<GeocodingUtilities.GeocodingResult>();
		double minBuildingDistance = 0;
		StreetsCache cache = new StreetsCache();
		if (point != null) {
			GeocodingResult nearest = res.isEmpty() ? new GeocodingResult() : res.get(0);
			nearest.searchPoint = point;
			for (BinaryMapIndexReader reader : list) {
				complete.addAll(findBuildingsAround(nearest, reader, cache, cancel));
			}
			if (!complete.isEmpty()) {
				minBuildingDistance = Collections.min(complete, DISTANCE_COMPARATOR).getDistance();
				res = Collections.emptyList();
			}
		}
		for (GeocodingResult r : res) {
			if (cancel != null && cancel.isCancelled()) {
				break;
			}
			BinaryMapIndexReader reader = null;
			for (BinaryMapIndexReader b : list) {
				for (RouteRegion rb : b.getRoutingIndexes()) {
					if (r.regionFP == rb.getFilePointer() && r.regionLen == rb.getLength()) {
						reader = b;
						break;

					}
				}
				if (reader != null) {
					break;
				}
			}
			if (reader != null) {
				List<GeocodingResult> streetAndBuildings = findStreetAndBuildings(r, reader, minBuildingDistance, cancel, cache);
				if (!streetAndBuildings.isEmpty()) {
					double md = streetAndBuildings.get(0).getDistance();
					if (minBuildingDistance == 0) {
						minBuildingDistance = md;
					} else {
						minBuildingDistance = Math.min(md, minBuildingDistance);
					}
					streetAndBuildings.get(0).dist = -1;//clear intermediate cached distance
					complete.addAll(streetAndBuildings);
				}
			} else {
				complete.add(r);
			}
		}
		filterDuplicateRegionResults(complete);
		Iterator<GeocodingResult> it = complete.iterator();
		while (it.hasNext()) {
			GeocodingResult r = it.next();
			if (r.building != null && r.getDistance() > minBuildingDistance
					* GeocodingUtilities.THRESHOLD_MULTIPLIER_SKIP_BUILDINGS_AFTER) {
				it.remove();
			}
		}
		Collections.sort(complete, DISTANCE_COMPARATOR);
		return complete;

	}
}
