package net.osmand.search.core.spatial;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;

import gnu.trove.set.hash.TLongHashSet;

import java.util.TreeMap;

import net.osmand.CollatorStringMatcher;
import net.osmand.binary.BinaryMapAddressReaderAdapter.AddressRegion;
import net.osmand.binary.BinaryMapIndexReader;
import net.osmand.binary.BinaryMapPoiReaderAdapter.PoiRegion;
import net.osmand.binary.NameIndexReader;
import net.osmand.binary.NameTileIndexWriter;
import net.osmand.search.rules.SearchModRules;
import net.osmand.data.Amenity;
import net.osmand.data.LatLon;
import net.osmand.data.MapObject;
import net.osmand.data.QuadRect;
import net.osmand.map.OsmandRegions;
import net.osmand.osm.MapPoiTypes;
import net.osmand.osm.PoiType;
import net.osmand.search.core.spatial.SpatialPoiSearch.SpatialPoiType;
import net.osmand.search.core.spatial.SpatialSearchContext.SpatialSearchStats;
import net.osmand.search.core.spatial.SpatialSearchToken.NameIndexAtom;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;
import net.osmand.util.SearchAlgorithms;

//////////////// SEARCH ALGORITHM //////////////////
// 1. Init files + read caches
// 2. Split tokens
// 3. Read tokens -> atoms (
// 4. Sort tokens to do combinations
// 5. Find combinations
// 6. Sort results, filter results
// 7. Expand poi categories if needed

////////////// FUTURE OPTIMIZATIONS ////////////////
// 1. PARTIAL SEARCH. Perform equals search and then with '.'
// 2. MAPS. Do search first with closest maps and then with others
// 3. ALL COMBINATIONS. Stop on one combination or find all
// 4. POI CATEGORIES. -? 
// 5. READ_ALL. Switch ALWAYS_READ_COMMON_WORDS_ATOMS=true (new results + school intersections)
// 6. OPTIMIZE POI READ. Read only 1 POI in block
////////////////////////////////////////////////////

public class SpatialTextSearch {

	public static class SpatialTextSearchSettings {
		
		private SpatialTextSearchSettings() {}
		
		///////////// GENERAL SETTINGS //////////

		public boolean SEARCH_SUGGESTION = false; // incomplete to add '.' in the end
		// not used in search as maps provided (web could multiply by 1.5x or adjust bbox)
		public int SUGGESTED_SEARCH_RADIUS_KM = 400;  
		// "did you mean" the query with a misspelled word corrected (SpatialTypoSuggestions)
		public boolean TYPO_SUGGESTION = true;
				
		// lang to deduplicate results
		public String LANG_DEDUPLICATE = ""; 

		public boolean SEARCH_ADDR = true;
		public boolean SEARCH_POI = true;
		public boolean SEARCH_BUILDINGS = true;
		public boolean SEARCH_STREET_INTERSECTIONS = true;
		public boolean SEARCH_POI_INTERSECTIONS = true;
		public boolean SEARCH_POI_CATEGORIES = true;
		public boolean SEARCH_POI_REF = true;
		public boolean SUGGEST_SEARCH_POI_CATEGORY_WITH_REF = true;
		
		// replacement to search by category via name index
		public boolean SEARCH_POI_BY_CATEGORY_ONLY = false;
		public int SEARCH_POI_BY_CATEGORY_ZOOM = 17; // 17+ no filter
		public int[] SEARCH_POI_BY_CATEGORY_BBOX;
		
		// max prefixes for each name reader
		public int AUTO_CLEAR_PREFIX_CACHE_LIMIT = 1000;
		// max bytes of name index blocks kept in all files during and between searches
		public long AUTO_CLEAR_PREFIX_CACHE_BYTES = 64 << 20;

		// Deduplicate results in the end by checking osm id of the first object in combination
		public boolean DEDUPLICATE_RES = true;
		
		///////////// FINE TUNE SETTINGS ///////////

		// display only top categories maximum
		public int LIMIT_POI_CATEGORY_BY_FREQ = 5;
		
		// performance tested (we need to turn on for <POI + Address> search)
		public boolean ALLOW_HOUSE_POI_TYPE_INTERSECTION = true;
		// no intersection recorded but streets are nearby
		public boolean ALLOW_VIRTUAL_STREET_INTERSECTIONS = true;
		// SHOULD BE false: '<NAME>' inside '<NAME_AREA>', then <NAME_AREA> be part of Address section not POI
		public boolean USE_POI_BBOX = false;
		
		// Enlarge boundaries in case result is not found
		// > 300 km - x0, for 50km-300km - x0.5, 10-50km - x1.5, 10km - x3sorted!
		public Map<Integer, Double> ENLARGE_BOUNDARIES = new TreeMap<Integer, Double>(
				Map.of(-300_000, 0.2, -100_000, 0.5, -10_000, 1.0, -1_000, 20.0));
		
		// Hide results under SHOW MORE
		// the ladder widens and ends: the last level holds the rest, within the limits of the search itself
		public int[] SHOW_MORE_WORDS_COUNT = new int[] {3, 10, 30, 100, 300, 1000};
		// with score ranking a level also ends where the score drops this much below its first row
		public double SHOW_MORE_SCORE_DROP = 0.5;
		// ... or holds this many times its minimum: hundreds of rows with one score give no drop to cut at
		public int SHOW_MORE_MAX_LEVEL_TIMES = 3;
		
		// only do incomplete search with 2+ chars
		public int MIN_CHARACTERS_INCOMPLETE = 2;
		
		public boolean SCORE_RANKING = true; // false - old lexicographic ladder
		// one-word query: POIs found by category only and unrated, read nearest first ("restaurant" finds 180K; 0 - all)
		public int LIMIT_READ_SINGLE_OBJECTS = 1500;
		// objects read for one stage, the best by SpatialSearchRanking.prescore (0 - all)
		public int LIMIT_READ_OBJECTS = 1000;
		// a word still being typed whose index blocks are larger is matched whole ('sch' 14 MB; 0 - never)
		public int LIMIT_INCOMPLETE_BYTES = 5 << 20;

		public int MIN_ELO_RATING = 1400; // see SearchResult.MIN_ELO_RATING
		public int WORLD_ELO_RATING = 1500; // from world map by default
//		public int MAX_ELO_RATING = 4300; // not used now
		
		// no need to find 3 street intersection or 3 POI intersection
		public int LIMIT_ATOMIC_OBJECTS = 2;
		
		// share of a common word left unindexed from which it names a kind, not an object.
		// Address index of the 2026-09 maps: "street", "avenue", "straße" 0.90-1.00, but street names reach
		// 0.2 too - "john" 0.31, "lange" 0.33, "hohe" 0.26 - and 0.2 sent "707 John Street" below Johnson Street
		public double KIND_WORD_NONINDEXED_SHARE = 0.5;
		
		// Create default bboxes for points POI / Address objects  
		public int POI_DEFAULT_RADIUS = 50;
		public int ADDR_DEFAULT_RADIUS = 1000;
		public int POI_HOUSE_DEFAULT_RADIUS = 300;
		
		///////////// DEV FEATURES ///////////

		// FEATURE #1. Use tileId as flat (incomplete) or skip hash tree complete solution
		public boolean DEV_USE_SKIP_HASH_TREE = true;

		// FEATURE #2. PIPELINE vs INTERSECTIONS algorithm 
		// Use mechanism to smart selection results intead of all word x word intersections
		public boolean DEV_USE_PIPELINE = true;
		
		// FEATURE #3. Take the objects of the words from OsmAndNameTileIndex and read only the atoms of the best ones,
		// see SpatialSearchCandidates. No name index blocks are kept between searches.
		// SPATIAL_SEARCH_TILE_INDEX=true in the environment turns it on
		public boolean DEV_USE_TILE_INDEX = NameTileIndexWriter.ENABLED;
		// atoms the tokens may get, the rest of the objects is dropped from the weakest
		public int TILE_INDEX_LIMIT_ATOMS = 250_000;

		// print some poi cat - to be deleted once web/android completed
		public int TEST_PRINT_POI_CAT_LIMIT = 0; // 10
		public int TEST_PRINT_POI_CAT_RADIUS_KM = 10;

		///////////// OPTIMIZATIONS ///////////

		// OPTIMIZATION #1 
		// produces x10 less intersection and maintains x2-x4 ratio for DEDUPLICATE_RES
		// by deleting embedded or duplicate boundaries in each other
		public boolean OPTIM_DELETE_EMBEDDED_BOUNDARIES = true;

		// OPTIMIZATION #2 (IMPORTANT for results - public transport stops)
		// In case POI is called 'Bratislava' it will be not allowed to be searched as POIxPOI, POIxStreet
		// Related frequent POIs like "City&Bike 4th Street..." or public transport stops
		public boolean OPTIM_FLAG_POI_SAME_AS_CITY_STREET = true; 
		public boolean DEV_FLAG_POI_SAME_AS_CITY_TREE = true;

		// OPTIMIZATION #3. IMPORTANT to filter results by words popular words (not effective in corner cases like paterson)
		// 1. If object does have rare words and they are not in query - skip it 
		//    Automatically implemented for common via index, for frequent disabled for now
		// 2. If object does have other common words and they are not in query - skip it
		// Problem search: School On Street - some schools have specifiers and some don't
		// Below limit add all possible objects  
		public int OPTIM_READ_COMMON_WORDS_LIMIT = 3000; 
		public boolean OPTIM_READ_COMMON_WITH_OTH_NON_FOUND_ATOMS = true;
		public boolean OPTIM_READ_POI_CATEGORY_WORD_ATOMS = true;
		// do not filter objects with such rating from results
		public int MIN_ELO_RATING_TO_KEEP_IN_ATOM = 0;

		
		//////// INTERSECTION ALGORITHM ////////
		public int[] OPTIM_LIMIT_RADIUS = new int[] {10_000, 30_000, 80_000, 200_000}; // 
//		public int[] OPTIM_LIMIT_RADIUS = new int[] {}; 
		public int OPTIM_LIMIT_INTERSECTIONS = 30_000; // 10K (fast enough) or 50K (slow) - in new york  26,630 (3) -> 2,502 unique
		
		// Limit evaluation intersection for unique objects
		public int LIMIT_STOP_GOALS_ANY_LEVEL_WHEN_REACHED_RES = 1000;
		// if there are >= 10 results matching 5 words, 4 words match won't be considered
		public int LIMIT_STOP_GOALS_LEVEL_1__WHEN_REACHED_RES = 1; // could be 3
		// overall max without results (evaluate maximum 3 missing words)
		public int MAX_TOTAL_LIMIT_GOAL_LEVEL = 3;
		////////////////////////////////////////

		//////// PIPELINE ALGORITHM ////////
		public int PIPELINE_MAX_STEPS = 8; // 0 - fully covered 1 object, 1 - 2 objects, 2 - 3 objects ...
		// {100, 500} - STOP EVALUATION - if at least 100 fully covered or 500 2 objects
		public int MAX_PIPELINE_ANY_RES = 10000;
		public int[] MAX_PIPELINE_RES_TO_STOP = new int[] { 50, 3, 1 };
//		public int[] MAX_PIPELINE_RES_TO_STOP = new int[] {1}; // just 1 result to stop
		public int PIPELINE_FREQUENT_OBJECTS_THRESHOLD = 5000;
		public int PIPELINE_MAX_VIRTUAL_MASKS = 7;

		public double evalEnlargeBoundary(Map<Integer, Double> mp, double dim) {
			Iterator<Entry<Integer, Double>> it = mp.entrySet().iterator();
			double val = 0;
			while (it.hasNext()) {
				Entry<Integer, Double> e = it.next();
				if (dim > -e.getKey()) {
					break;
				}
				val = e.getValue();
			}
			return val;
		}
		
		public static SpatialTextSearchSettings defaultSettings() {
			return new SpatialTextSearchSettings();
		}
		
		public static SpatialTextSearchSettings searchPoiByCategorySettings(int zoom, QuadRect r) {
			int shift = 3; // test 3, 4, 5, 6
			SpatialTextSearchSettings settings = new SpatialTextSearchSettings();
			settings.ALLOW_HOUSE_POI_TYPE_INTERSECTION = false;
			settings.SEARCH_ADDR = false;
			settings.SEARCH_POI = true;
			settings.SEARCH_POI_CATEGORIES = false;
			settings.OPTIM_READ_COMMON_WITH_OTH_NON_FOUND_ATOMS = false;
			settings.OPTIM_READ_POI_CATEGORY_WORD_ATOMS = false;
			
			settings.SEARCH_POI_BY_CATEGORY_ONLY = true;
			settings.SEARCH_POI_BY_CATEGORY_ZOOM = zoom + shift;
			if (r != null) {
				settings.SEARCH_POI_BY_CATEGORY_BBOX = new int[] { MapUtils.get31TileNumberX(r.left) >> 15,
						MapUtils.get31TileNumberY(r.top) >> 15, MapUtils.get31TileNumberX(r.right) >> 15,
						MapUtils.get31TileNumberY(r.bottom) >> 15 };
			}
			return settings;
		}
		
		public static SpatialTextSearchSettings searchPoiCategoriesSettings(int zoom, QuadRect r) {
			SpatialTextSearchSettings settings = new SpatialTextSearchSettings();
			settings.SEARCH_ADDR = false;
			settings.SEARCH_POI = false;
			settings.SEARCH_POI_CATEGORIES = true;
			if (r != null) {
				settings.SEARCH_POI_BY_CATEGORY_BBOX = new int[] { MapUtils.get31TileNumberX(r.left) >> 15,
						MapUtils.get31TileNumberY(r.top) >> 15, MapUtils.get31TileNumberX(r.right) >> 15,
						MapUtils.get31TileNumberY(r.bottom) >> 15 };
			}
			return settings;
		}
		 
		public static SpatialTextSearchSettings suggestionSettings() {
			SpatialTextSearchSettings settings = new SpatialTextSearchSettings();
//			settings.SEARCH_STREET_INTERSECTIONS = false;
//			settings.SEARCH_POI_INTERSECTIONS = false;
			settings.SEARCH_SUGGESTION = true;
//			settings.SUGGEST_SEARCH_POI_CATEGORY_WITH_REF = false;
//			settings.OPTIM_LIMIT_INTERSECTIONS = 5000;
//			settings.OPTIM_READ_COMMON_WORDS_LIMIT = 500;
			settings.SUGGESTED_SEARCH_RADIUS_KM = 300;
			return settings;
		}
		
	}

	public static class SpatialSearchFileCache {
		public int fileInd = -1; // changing each session - not concurrent !!!
		public int indexInd = -1; // changing each session - not concurrent !!!
		public final String file;
		public final long length;
		public final long edition;
		public final List<NameIndexReader> indexReaders = new ArrayList<NameIndexReader>();
		// the same indexes read for typo neighbours only, so their blocks never push out the blocks of the query
		public final List<NameIndexReader> typoReaders = new ArrayList<NameIndexReader>();
		public Map<String, Integer> poiFrequencies = null;
		public SpatialPoiSearch poiSearch;
		// rules locale of the data of the map (en_US, de_CH...), whatever the language of the user is
		public final String locale;

		public SpatialSearchFileCache(BinaryMapIndexReader r, SearchModRules searchRules) {
			file = r.getFile().getName();
			length = r.getFile().length();
			edition = r.getDateCreated();
			String region = file;
			for (AddressRegion a : r.getAddressIndexes()) {
				indexReaders.add(new NameIndexReader(a).setCacheRawBlocks(true));
				typoReaders.add(new NameIndexReader(a).setCacheRawBlocks(true));
				region = a.getName();
			}
			for (PoiRegion a : r.getPoiIndexes()) {
				indexReaders.add(new NameIndexReader(a).setCacheRawBlocks(true));
				typoReaders.add(new NameIndexReader(a).setCacheRawBlocks(true));
				region = r.getAddressIndexes().isEmpty() ? a.getName() : region;
			}
			// the region name keeps a subregion with its own locale: "Switzerland_ticino"
			locale = searchRules.locales().forMap(region);
		}

		public boolean test(BinaryMapIndexReader r) {
			return r.getFile().getName().equals(file) && r.getFile().length() == length
					&& r.getDateCreated() == edition;
		}
	}

	public static class SpatialSearchGlobalCache {

		public Map<String, SpatialSearchFileCache> filesCache = new HashMap<>();

		// read once: rules.xml and then the rules of a locale on the first map of that locale
		public final SearchModRules searchRules = SearchModRules.forSearch();

	}

	public static class SpatialSearchResults {

		public String input;

		public List<SpatialSearchToken> tokens;

		public List<SpatialSearchResult> mainResults;

		public List<SpatialSearchResultsList> combinations;

		// the input with one misspelled word corrected, null when every word is found
		public String typoSuggestion;

		public SpatialSearchStats stats;
		
		public SpatialSearchResult getFirstResult() {
			return mainResults == null || mainResults.size() == 0 ? null : 
				mainResults.get(0);
		}
	}

	SpatialSearchGlobalCache cache = new SpatialSearchGlobalCache(); // reusable between sessions

	private void sortTokens(List<SpatialSearchToken> tokens) {
		// sort from least atoms to do combinations as the most efficient
		Collections.sort(tokens, new Comparator<SpatialSearchToken>() {
			@Override
			public int compare(SpatialSearchToken o1, SpatialSearchToken o2) {
				int c1 = o1.atoms.size();
				int c2 = o2.atoms.size();
				if (c1 != c2) {
					return Integer.compare(c1, c2);
				}
				int res = o1.word.compareTo(o2.word);
				if(res != 0) {
					return res;
				}
				return Integer.compare(o1.originalOrder, o2.originalOrder);
			}

		});
		for (int i = 0; i < tokens.size(); i++) {
			tokens.get(i).sortedOrder = i;
		}
	}

	/**
	 * For [1, 2, 3, 4] Tokens evaluate with cache (- no cache, +in cache) longest chain 
	 * 1. Goal [1, 2, 3, 4]: -[1, 2], -[1, 2, 3], -[1, 2, 3, 4] 
	 * 2. Goal [1, 2, 3]: +[1, 2], +[1, 2, 3] 
	 * 3. Goal [1, 2, 4]: +[1, 2], -[1, 2, 4] 
	 * 4. Goal [1, 3, 4]: -[1, 3], -[1, 3, 4] 
	 * 5. Goal [2, 3, 4]: -[2, 3], -[1, 3, 4] 
	 * 6. Goal [1, 2]: +[1, 2] 
	 * 7. Goal [1, 3]: -[1, 3] ... 
	 * Once goal has enough results whole iteration stopped
	 * @param ctx
	 * @return
	 */
	List<SpatialSearchResultsList> findLongestCombinations(SpatialSearchContext ctx, List<SpatialSearchToken> tokens)
			throws IOException {
		List<SpatialSearchResultsList> fullResult = new ArrayList<SpatialSearchResultsList>();
		BitSet mainGoal = new BitSet();
		mainGoal.set(0, tokens.size());

		SpatialSearchResultsList root = new SpatialSearchResultsList();

		Map<BitSet, SpatialSearchResultsList> cache = new HashMap<BitSet, SpatialSearchResultsList>();

		int ind = 0;
		for (SpatialSearchToken t : tokens) {
			BitSet b = new BitSet();
			b.set(ind++);
			cache.put(b, new SpatialSearchResultsList(ctx, t, root));
			ctx.stats.tokenObjs += t.atoms.size();
		}

		LinkedList<BitSet> goals = new LinkedList<>();
		HashSet<BitSet> evaluated = new HashSet<>();
		goals.add(mainGoal);

		int uniqueObjects = 0;
		int depth1WithResults = 0;
		while (!goals.isEmpty()) {
			BitSet goal = goals.removeFirst();
			if (!evaluated.add(goal)) {
				continue;
			}
			if (ctx.resultMatcher != null && ctx.resultMatcher.isCancelled()) {
				break;
			} else if (goal.length() < mainGoal.length() - ctx.settings.MAX_TOTAL_LIMIT_GOAL_LEVEL) {
				break;
			} else if (uniqueObjects >= ctx.settings.LIMIT_STOP_GOALS_ANY_LEVEL_WHEN_REACHED_RES) {
				break;
			} else if (goal.length() < depth1WithResults) {
				break;
			}
			SpatialSearchResultsList goalRes = cache.get(goal);
//			System.out.println("EVALUATE GOAL " + goal + " " + (goalRes == null));
			if (goalRes == null) {
				BitSet eval = new BitSet();
				goalRes = root;
				for (int i = goal.nextSetBit(0); i >= 0; i = goal.nextSetBit(i + 1)) {
					SpatialSearchToken token = tokens.get(i);
					eval.set(i);
					if (!cache.containsKey(eval)) {
						goalRes = new SpatialSearchResultsList(ctx, token, goalRes);
						ctx.stats.maxCombinations = Math.max(ctx.stats.maxCombinations, goalRes.getCombinations()); 
//						System.out.println("  EVALUATE STEP " + eval + " " + goalRes);
						cache.put((BitSet) eval.clone(), goalRes);
					} else {
						goalRes = (SpatialSearchResultsList) cache.get(eval);
//						System.out.println("  <CACHE> STEP " + eval + " " + goalRes);
					}
				}
			}
			if (ctx.isCancelled()) {
				break;
			}
			goalRes.loadObjectsAndCalcBuildings(ctx);
			List<SpatialSearchResult> res = goalRes.sortResults(ctx, ctx.settings.DEDUPLICATE_RES);
			int uniq = uniqueResults(res);
			if (goal.equals(mainGoal) && uniq == 0) {
				goalRes = reevalWithExtendedBoundary(ctx, goal, tokens);
				if (ctx.isCancelled()) {
					break;
				}
				goalRes.loadObjectsAndCalcBuildings(ctx);
				res = goalRes.sortResults(ctx, ctx.settings.DEDUPLICATE_RES);
			}
			if (res.size() > 0) {
				if (ctx.resultMatcher != null) {
					// optional ...
					for (SpatialSearchResult p : res) {
						ctx.resultMatcher.publish(p);
					}
				}
				uniqueObjects += uniq;
				fullResult.add(goalRes);
			}
			if (uniqueObjects >= ctx.settings.LIMIT_STOP_GOALS_LEVEL_1__WHEN_REACHED_RES && depth1WithResults == 0) {
				depth1WithResults = goal.length();
			}
			if (ctx.isCancelled()) {
				break;
			}
			BitSet nextGoal = (BitSet) goal.clone();
			for (int i = nextGoal.length(); (i = nextGoal.previousSetBit(i - 1)) >= 0;) {
				nextGoal.set(i, false);
				if (!nextGoal.isEmpty()) {
//					System.out.println("  <PUSH> GOAL " + nextGoal);
					goals.add((BitSet) nextGoal.clone());
				}
				nextGoal.set(i, true);
			}
		}
		return fullResult;
	}


	private int uniqueResults(List<SpatialSearchResult> res) {
		int c = 0;
		for (SpatialSearchResult r : res) {
			if (!r.isPoiCategory()) {
				c++;
			}
		}
		return c;
	}

	private SpatialSearchResultsList reevalWithExtendedBoundary(SpatialSearchContext ctx, BitSet goal, List<SpatialSearchToken> tokens) throws IOException {
		// Extend boundary for united states addresses (use 50 km radius)
		enlargeBoundaries(ctx, tokens);
		SpatialSearchResultsList goalRes = new SpatialSearchResultsList();
		for (int i = goal.nextSetBit(0); i >= 0; i = goal.nextSetBit(i + 1)) {
			SpatialSearchToken token = tokens.get(i);
			goalRes = new SpatialSearchResultsList(ctx, token, goalRes);
		}
		return goalRes;
	}

	private void enlargeBoundaries(SpatialSearchContext ctx, List<SpatialSearchToken> tokens) {
		int enlarge = 0;
		for (SpatialSearchToken t : tokens) {
			for (NameIndexAtom a : t.atoms) {
				if (a.isGeoArea()) {
					double val = ctx.settings.evalEnlargeBoundary(ctx.settings.ENLARGE_BOUNDARIES, 
							a.coords.dimensionInM());
					if (val > 0) {
//						System.out.println("Enlarge " + a.name + " " + a.type + " x" + val);
						t.enlargeBbox(a, val);
						enlarge++;
					}
				}
			}
			if (ctx.settings.DEV_USE_SKIP_HASH_TREE) {
				t.quadTreeSkip.build();
			}
		}
		if (ctx.stats.printLogs) { 
			System.out.println("Enlarged boundaries " + enlarge);
		}
	}

	List<SpatialSearchResultsList> findObjCombinationsSimpleIteration(SpatialSearchContext ctx, List<SpatialSearchToken> tokens) {
		LinkedList<SpatialSearchResultsList> candidates = new LinkedList<>();
		candidates.add(new SpatialSearchResultsList());
		List<SpatialSearchResultsList> result = new ArrayList<>();
//		System.out.println("TOKENS " + tokens);

		while (!candidates.isEmpty()) {
			SpatialSearchResultsList parent = candidates.removeLast();
			if (parent.getCombinations() > 0) {
				result.add(parent);
			}
			for (int k = tokens.size() - 1; k >= 0; k--) {
//			for (SpatialSearchToken token : tokens) {
				SpatialSearchToken token = tokens.get(k);
				if (parent.getTokenCount() == 0 || token.sortedOrder < parent.getFirstToken().sortedOrder) {
					SpatialSearchResultsList next = new SpatialSearchResultsList(ctx, token, parent);
//					next.calculateIntersection(token, parent);
//					System.out.printf("ITERATION Token [%s] + {%s} = {%s}\n", token, parent, next);
					candidates.push(next);
				}
			}
		}
		return result;

	}
	
	
	int VERBOSE_RADIUS = -1;
	private StringBuilder tokenStats(SpatialSearchContext ctx, List<SpatialSearchToken> tokens) {
		StringBuilder s = new StringBuilder(" ");
		for (SpatialSearchToken t : tokens) {
			int[] cnts = new int[ctx.settings.OPTIM_LIMIT_RADIUS.length + 1];
			int[] bcnts = new int[ctx.settings.OPTIM_LIMIT_RADIUS.length + 1];
			TLongHashSet set = new TLongHashSet();
			for (NameIndexAtom a : t.atoms) {
				if (set.add(a.id)) {
					cnts[a.nearbyRadius]++;
					if(a.isBoundary() || a.isCityVillage() || a.isPostcode()) {
						bcnts[a.nearbyRadius]++;
					}
				}
			}
			String token = String.format("   - '%s' (%d)", t.word, t.originalOrder + 1);
			s.append(String.format("\n%-25s %-30s %s", token, Arrays.toString(cnts), Arrays.toString(bcnts)));
		}
		// very verbose for debugging
		if (VERBOSE_RADIUS >= 0) {
			for (SpatialSearchToken t : tokens) {
				System.out.println("---------\nToken " + t.word);
				for (NameIndexAtom a : t.atoms) {
					if (!a.isPOI()) {
						continue;
					}
					System.out.println(a);
				}
			}
		}
		return s;
	}
	
	public void initContext(SpatialSearchContext ctx) throws IOException {
		ctx.initFiles(cache);
	}

	private void clearPrefixCacheIfLarge(SpatialSearchContext ctx) {
		long bytes = 0;
		for (SpatialSearchFileCache fc : ctx.internalFile) {
			for (NameIndexReader r : fc.indexReaders) {
				// the query keeps the tokens with every atom and object read by this search
				r.clearQuery();
				bytes += r.getCachedBytes();
			}
		}
		if (bytes > ctx.settings.AUTO_CLEAR_PREFIX_CACHE_BYTES) {
			for (SpatialSearchFileCache fc : ctx.internalFile) {
				for (NameIndexReader r : fc.indexReaders) {
					r.clearPrefixes();
				}
			}
		}
	}

	public SpatialSearchResults searchAPI(String input, SpatialSearchContext ctx) throws IOException {
		try {
			return searchAPIInternal(input, ctx);
		} catch (IOException | RuntimeException | Error e) {
			for (BinaryMapIndexReader r : ctx.files) {
				r.resetReadLimits();
			}
			throw e;
		} finally {
			clearPrefixCacheIfLarge(ctx);
		}
	}

	// ctx is built with SpatialTextSearchSettings.searchPoiByCategorySettings
	public List<Amenity> searchPoiByCategory(SpatialSearchContext ctx, String categoryKey, QuadRect bboxLatLon,
			int poiZoom, int limit) throws IOException {
		SpatialPoiType spatialType = null;
		if (!categoryKey.startsWith(MapPoiTypes.TOP_INDEX_ADDITIONAL_PREFIX)) {
			spatialType = ctx.poiSearch.getByKey(categoryKey);
			if (spatialType == null) {
				return Collections.emptyList();
			}
			categoryKey = spatialType.getKey();
		}
		boolean indexed = spatialType == null
				|| (spatialType.singleType instanceof PoiType poiType && !poiType.isNonIndx());
		if (!indexed) {
			return ctx.poiSearch.loadPOIObjects(ctx, spatialType, bboxLatLon, poiZoom, limit);
		}
		SpatialSearchResults res = searchAPI(NameIndexReader.POI_CATEGORY_PREFIX + categoryKey, ctx);
		List<Amenity> amenities = new ArrayList<>();
		if (res.mainResults != null) {
			for (SpatialSearchResult r : res.mainResults) {
				for (MapObject o : r.getObjects()) {
					if (o instanceof Amenity amenity) {
						amenities.add(amenity);
					}
				}
			}
		}
		return amenities;
	}

	private SpatialSearchResults searchAPIInternal(String input, SpatialSearchContext ctx) throws IOException {
		ctx.stats.requestTime.start();
		SpatialSearchResults res = new SpatialSearchResults();
		if (ctx.settings.SEARCH_SUGGESTION && !input.endsWith(CollatorStringMatcher.INCOMPLETE_DOT + "") && 
				!input.endsWith(" ")) {
			input += CollatorStringMatcher.INCOMPLETE_DOT;
		}
		ctx.initFiles(cache);
		res.input = input;
		
		// 1. prepare tokens
		if (ctx.settings.SEARCH_POI_BY_CATEGORY_ONLY) {
			res.tokens = Collections.singletonList(new SpatialSearchToken(cache.searchRules, 0, input, input, 1));
		} else {
			res.tokens = splitWords(ctx, input);
			if (ctx.settings.DEV_USE_TILE_INDEX && res.tokens.size() > SpatialPipelineObjectRes.MAX_SUPPORTED_TOKENS) {
				// the pipeline takes no more words: the atoms of the rest are not read
				res.tokens = new ArrayList<>(res.tokens.subList(0, SpatialPipelineObjectRes.MAX_SUPPORTED_TOKENS));
			}
		}
		
		// 2. read atoms & poi categories
		ctx.stats.step1Atoms.start();
		ctx.setTokens(res.tokens);
		ctx.processPoiCategories();
		ctx.readAtoms();
		if (ctx.isCancelled()) {
			// the atoms are not complete, no combinations are computed for a cancelled search
			ctx.stats.step1Atoms.finish();
			ctx.stats.requestTime.finish();
			res.combinations = Collections.emptyList();
			return res;
		}
		res.typoSuggestion = ctx.typos.suggestion(input, res.tokens);
		ctx.stats.step1Atoms.finish();

		// 3. sort tokens
		sortTokens(res.tokens);
		if (ctx.stats.printLogs) {
			System.out.printf("Token stats '%s' (counts, boundaries): %s\n", input, tokenStats(ctx, res.tokens).toString());
		}


		// 4. find combinations
		ctx.stats.step2Compute.start();
//		res.combinations = findObjCombinationsSimpleIteration(res.tokens);
		if (ctx.settings.DEV_USE_PIPELINE) {
			res.combinations = new SpatialPipelineSearch(ctx, res.tokens).runPipeline();
		} else {
			res.combinations = findLongestCombinations(ctx, res.tokens);
		}
		
		ctx.stats.step2Compute.finish();
		// 5. sort combinations, load objects, objects and filter duplicate
		res.mainResults = new ArrayList<>();
		ctx.stats.step3Sort.start();
		if (res.combinations.size() > 0) {
			combineSortFilterResults(ctx, res);
		}
		ctx.stats.step3Sort.finish();
		ctx.stats.requestTime.finish();
		res.stats = ctx.stats;
		if (ctx.stats.printLogs) {
			System.out.println(ctx.stats);
		}
		return res;
	}

	private void combineSortFilterResults(SpatialSearchContext ctx, SpatialSearchResults res) throws IOException {
		SpatialSearchResultsList main = res.combinations.get(0);
		int mainLength = main.getTokenCount();
		for (SpatialSearchResultsList m : res.combinations) {
			List<SpatialSearchResult> lst = m.getFinalResult();
			if (lst == null) {
				lst = m.sortResults(ctx, ctx.settings.DEDUPLICATE_RES);
			}
			for (SpatialSearchResult r : lst) {
				if (r.isPoiCategory() && m.getTokenCount() < mainLength) {
					continue;
				}
				res.mainResults.add(r);
			}
		}
		res.mainResults = main.sortResults(ctx, res.mainResults, ctx.settings.DEDUPLICATE_RES);
		int limitPoiCat = ctx.settings.TEST_PRINT_POI_CAT_LIMIT;
		if (res.mainResults.size() > 0) {
			int[] limits = ctx.settings.SHOW_MORE_WORDS_COUNT.clone();
			long cKey = SpatialSearchResult.compareKey(res.mainResults.get(0));
			double levelScore = res.mainResults.get(0).score;
			int ind = 0, lind = 0;
			int level = 0;
			for (SpatialSearchResult r : res.mainResults) {
				if (limitPoiCat > 0) {
					limitPoiCat = printPoiCategory(ctx, limitPoiCat, r);
				}
				long nextKey = SpatialSearchResult.compareKey(r);
				boolean scoreDrop = ctx.ranking != null && !r.isPoiCategory()
						&& (r.score < levelScore - ctx.settings.SHOW_MORE_SCORE_DROP
								|| lind < limits.length && ind >= ctx.settings.SHOW_MORE_MAX_LEVEL_TIMES * limits[lind]);
				if (cKey != nextKey || scoreDrop) {
					if (lind < limits.length && ind >= limits[lind]) {
						level++;
						levelScore = r.score;
						ind = 0;
						lind++;
					}
//					System.out.println(nextKey + " " + r);
					cKey = nextKey;
				}
				r.visibleLevel = level;
				if (!r.isPoiCategory()) {
					ind++;
				}
			}
		}
	}

	private int printPoiCategory(SpatialSearchContext ctx, int limitPoiCat, SpatialSearchResult r) throws IOException {
		SpatialPoiType type = r.getPoiCategory(ctx.poiSearch);
		if (type != null) {
			long nt = System.nanoTime();
			System.out.printf("Loading poi type '%s' - limit %d...\n", type.key, limitPoiCat);
			LatLon latLon = r.getLatLon();
			List<Amenity> interRes = ctx.poiSearch.loadPOIObjects(ctx, type,
					latLon == null ? ctx.location : latLon, ctx.settings.TEST_PRINT_POI_CAT_RADIUS_KM * 1000, limitPoiCat);
			for (Amenity a : interRes) {
				double dist = ctx.location == null ? 0 : MapUtils.getDistance(ctx.location, a.getLocation());
				System.out.printf("\t %s (%s) %.2f km %s \n", a, a.getOsmId(), dist / 1000.0, a.getLocation());
			}
			System.out.printf("... Loaded %d pois %.1f ms (%.1f ms, %d tiles, %,d KB)\n", interRes.size(), 
					(System.nanoTime() - nt) / 1e6, ctx.stats.poiByTypeTime.ms(), ctx.stats.poiByTypeBboxes, 
					ctx.stats.poiByTypeBytes / 1024);
			limitPoiCat = 0;
		}
		return limitPoiCat;
	}

	public List<SpatialSearchToken> splitWords(SpatialSearchContext ctx, String input) {
		List<String> owords = new ArrayList<String>();
		// split by hyphen as we supposed to index them separately
		List<String> words = SearchAlgorithms.splitAndNormalize(input, owords, false);
		List<SpatialSearchToken> tokens = new ArrayList<>();
		for (int ind = 0; ind < words.size(); ind++) {
			String w = words.get(ind);
			if (w.equals(SpatialSearchToken.DOT_INCOMPLETE_STRING)) {
				continue;
			}
			SpatialSearchToken token = new SpatialSearchToken(cache.searchRules, ctx.settings.MIN_CHARACTERS_INCOMPLETE, w,
					owords.get(ind), tokens.size());
			tokens.add(token);
		}
		for (SpatialSearchToken t : tokens) {
			for (SpatialSearchToken o : tokens) {
				t.numberNamedByOther |= t.mainNumber > 0 && o != t && SearchAlgorithms.letters(o.wordNoDot) > 0
						&& Algorithms.extractFirstIntegerNumber(o.wordNoDot) == t.mainNumber;
			}
		}
		return tokens;
	}

	public SpatialSearchResults searchTest(String input, SpatialSearchContext ctx, int limitPrint) throws IOException {
		
		SpatialSearchResults res = searchAPI(input, ctx);
		if (res.mainResults != null && res.mainResults.size() > 0) {
			System.out.println("--------");
			System.out.printf("Main: %s\n", res.combinations.get(0));
			int all = res.mainResults.size();
			int level = 0;
			int sz = 0;
			for (SpatialSearchResult r : res.mainResults) {
				sz++;
				if (r.visibleLevel != level) {
					level++;
					System.out.printf("### %d - NEXT LEVEL %d (%s). "
							+ " Format - 75(words) 02(objects) 0(surplus) 1(sum other) 52(rating) 72(sum types)\n",
							sz, level, SpatialSearchResult.compareKeyString(r));
					sz = 0;
				}
				if (limitPrint-- < 0) {
					System.out.println(".............");
					break;
				}
				System.out.printf("Result %d (%s) - %s\n", r.matchedTokens(), SpatialSearchResult.compareKeyString(r), 
						r.toString(ctx));
			}
			System.out.printf("------ ALL %d results ------- \n ", all);
			System.out.println("---------------------------------------");
		}

		System.out.println("\nTokens: " + res.tokens);
		System.out.printf("All Combinations - %d: \n", res.combinations.size());
		for (SpatialSearchResultsList s : res.combinations) {
			if (s.getTokenCount() >= 2) {
				s.sortResults(ctx, true);
				System.out.println("  " + s.toString(false));
//				int limit = LIMIT_PRINT;
//				for (SpatialSearchResult r : s.getResult()) {
//					if (limit-- < 0) {
//						System.out.println(".............");
//						break;
//					}
//					System.out.println(r);
//				}
			}
		}

		System.out.println(ctx.stats);
		System.out.println();
		return res;
	}

	static void initFile(List<BinaryMapIndexReader> ls, File f) throws IOException, FileNotFoundException {
		if (f.exists() && (f.getName().endsWith(".obf") || f.getName().equals(OsmandRegions.REGIONS_OCBF))) {
			BinaryMapIndexReader bir = new BinaryMapIndexReader(new RandomAccessFile(f, "r"), f);
			ls.add(bir);
		}
	}


	public static void mainTest(String[] subArgsArray) throws FileNotFoundException, IOException {
		long t = System.nanoTime();
		String query = subArgsArray[0];
		List<BinaryMapIndexReader> ls = new ArrayList<BinaryMapIndexReader>();
		for (int i = 1; i < subArgsArray.length; i++) {
			File fl = new File(subArgsArray[i]);
			if (fl.isFile()) {
				if (i == 1) {
					initFile(ls, new File(fl.getParentFile(), OsmandRegions.REGIONS_OCBF));
				}
				if (!fl.getName().equals(OsmandRegions.REGIONS_OCBF)) {
					initFile(ls, fl);
				}
			} else {
				for (File f : fl.listFiles()) {
					initFile(ls, f);
				}
			}
		}
		System.out.println(String.format("Index files %.1f ms", (System.nanoTime() - t) / 1e6));
		SpatialTextSearch a = new SpatialTextSearch();
		SpatialPoiSearch poiSearch = new SpatialPoiSearch(MapPoiTypes.getDefault());
		SpatialSearchContext searchContext = new SpatialSearchContext(SpatialTextSearchSettings.defaultSettings(), ls, poiSearch,
				null);
		a.searchTest(query, searchContext, 1000);
	}

}