package net.osmand.search.core.spatial;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import gnu.trove.iterator.TIntIterator;
import gnu.trove.list.array.TIntArrayList;
import gnu.trove.list.array.TLongArrayList;
import gnu.trove.map.hash.TIntObjectHashMap;
import gnu.trove.map.hash.TLongObjectHashMap;
import gnu.trove.set.hash.TLongHashSet;
import net.osmand.binary.BinaryMapPoiReaderAdapter;
import net.osmand.data.Amenity;
import net.osmand.data.Building;
import net.osmand.data.City;
import net.osmand.data.LatLon;
import net.osmand.data.MapObject;
import net.osmand.data.QuadRect;
import net.osmand.data.Street;
import net.osmand.search.core.HashQuadTree;
import net.osmand.search.core.HashSkipTileQuadTree;
import net.osmand.search.core.HashSkipTileQuadTreeJoiner;
import net.osmand.search.core.spatial.SpatialSearchResult.SpatialSearchResultRef;
import net.osmand.search.core.spatial.SpatialSearchToken.NameIndexAtom;
import net.osmand.search.core.spatial.SpatialTextSearch.SpatialTextSearchSettings;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;
import net.osmand.util.SearchAlgorithms;


public class SpatialSearchResultsList implements Comparable<SpatialSearchResultsList> {
	final SpatialSearchToken[] tokens; // non modifiable!
	final int tCount;
	
	int MIN_ELO_RATING = Amenity.DEFAULT_ELO;
	SpatialSearchRanking ranking;
	

	// NameIndexAtom[][] -- should be double array to store list of combinations
	List<NameIndexAtom> linearResults = new ArrayList<>();
	TIntArrayList typeIntersections = new TIntArrayList();
	TLongArrayList tileIds = new TLongArrayList();
	TIntArrayList tileZooms = new TIntArrayList();
	HashQuadTree<Integer> quadTree = new HashQuadTree<>(16);
	HashSkipTileQuadTree<Integer> quadTreeSkip = new HashSkipTileQuadTree<>();
	
	int limitIntersection = -1;

	TIntObjectHashMap<Boolean> skipResults = new TIntObjectHashMap<>();
	Map<Integer, LatLon> preciseLocations = new HashMap<>();
	Map<Integer, String> extraNameMatch = new HashMap<>();
	Map<Integer, Integer> surplusWords = new HashMap<>();
	List<SpatialSearchResult> finalResult = null;
	
	List<String> tempBuildNames1 = new ArrayList<String>();
	List<String> tempBuildNames2 = new ArrayList<String>();
	Map<String, SpatialSearchResult> extraIdsResults = new HashMap<>();
	TLongObjectHashMap<SpatialSearchResult> uniqueIdsResults = new TLongObjectHashMap<>();
	
	// how far apart two rows of the same name may be and still be one place, all three measured
	// on judged cases - see preferences.md, "What deduplication is allowed to merge"
	private static final double SAME_PLACE_M = 30;      // pref-0071, pref-0092
	private static final double SAME_FACILITY_M = 400;  // pref-0007, pref-0082
	private static final double SAME_STREET_M = 2000;   // pref-0111
	private static final int MAX_SAME_NAME = 10;        // how far back the chain is walked

	
	public SpatialSearchResultsList() {
		this(null, null, null);
	}
	
	protected SpatialSearchResultsList(SpatialSearchContext ctx, List<SpatialSearchToken> tokensList) {
	    if (tokensList == null || tokensList.isEmpty()) {
	        this.tokens = new SpatialSearchToken[0];
	    } else {
	        this.tokens = tokensList.toArray(new SpatialSearchToken[0]);
	    }
	    if (ctx != null) {
			MIN_ELO_RATING = ctx.settings.MIN_ELO_RATING;
			ranking = ctx.ranking;
		}
	    this.tCount = this.tokens.length;
	}

	public SpatialSearchResultsList(SpatialSearchContext ctx, SpatialSearchToken token, SpatialSearchResultsList parent) {
		if (token == null) {
			tokens = new SpatialSearchToken[0];
		} else {
			tokens = new SpatialSearchToken[parent.tokens.length + 1];
			tokens[0] = token;
			for (int k = 0; k < parent.tokens.length; k++) {
				tokens[k + 1] = parent.tokens[k];
			}
		}
		tCount = tokens.length;
		if (ctx != null) {
			MIN_ELO_RATING = ctx.settings.MIN_ELO_RATING;
			ranking = ctx.ranking;
		}
		if (parent != null) {
			limitIntersection = parent.limitIntersection == -1 ? (ctx.limitLocationBboxes.length) : parent.limitIntersection;
			calculateMainIntersection(ctx, token, parent);
		}
	}
	
	
	
	private void loadObjects(SpatialSearchContext ctx, int type, TLongObjectHashMap<MapObject> cache) throws IOException {
		TLongObjectHashMap<Long> lstMap = new TLongObjectHashMap<>();
		
		Map<Integer, TLongHashSet> poiBboxes = new LinkedHashMap<Integer, TLongHashSet>();
		for (NameIndexAtom a : linearResults) {
			if (a.object != null) {
				cache.put(a.id, a.object);
				continue;
			}
			if (a.type == SpatialSearchToken.POI_TYPE) {
				int indInd = ctx.getFileInd(a.id);
				if(!poiBboxes.containsKey(indInd)) {
					poiBboxes.put(indInd, new TLongHashSet());
				}
				poiBboxes.get(indInd).add(HashQuadTree.encodeTileId31(BinaryMapPoiReaderAdapter.EVAL_TAG_GROUP_ZOOM,
						a.coords.x16 << 15, a.coords.y16 << 15));
			}
			if (type == SpatialSearchToken.STREET_TYPE && a.isStreetBuilding()) {
				lstMap.put(a.id, a.parentid);
			} else if (a.type == type || (type == SpatialSearchToken.ALL_CITY_TYPE && !a.isPOI()
					&& !a.isStreetBuilding() && !a.isPoiCategory())) {
				lstMap.put(a.id, a.parentid);
			} else if (type == SpatialSearchToken.ALL_CITY_TYPE && a.isStreetBuilding()) {
				lstMap.put(a.parentid, (long) 0);
			}
		}
		for (Map.Entry<Integer, TLongHashSet> poiBoxEntry : poiBboxes.entrySet()) {
			if (ctx.isCancelled()) {
				return;
			}
			ctx.readPOIBboxes(poiBoxEntry.getKey(), poiBoxEntry.getValue());
		}
		TLongArrayList lst = new TLongArrayList(lstMap.keySet());
		lst.sort(); // sort is not correct for file ind last bits >>> 12 
		for(int i = 0; i < lst.size(); i++) {
			if(ctx.isCancelled()) {
				return;
			}
			long id = lst.get(i);
			if (type == SpatialSearchToken.POI_TYPE) {
				cache.put(id, ctx.readPoiObject(id, cache));
			} else {
				cache.put(id, ctx.readAddrObject(id, lstMap.get(id), cache));
			}
		}
		for (NameIndexAtom a : linearResults) {
			MapObject mo = cache.get(a.id);
			if (mo != null) {
				a.object = mo;
			}
		}
	}
	
	public void loadObjects(SpatialSearchContext ctx) throws IOException {
		if (ctx.isCancelled()) {
			return;
		}
		TLongObjectHashMap<MapObject> cache = new TLongObjectHashMap<MapObject>();
		loadObjects(ctx, SpatialSearchToken.POI_TYPE, cache);
		cache.clear();
		loadObjects(ctx, SpatialSearchToken.ALL_CITY_TYPE, cache);
		loadObjects(ctx, SpatialSearchToken.STREET_TYPE, cache);
	}
	
	public List<SpatialSearchToken> getMissingTokens(SpatialSearchContext ctx) {
		List<SpatialSearchToken> lst = new ArrayList<>(ctx.tokens);
		for (SpatialSearchToken s : tokens) {
			lst.remove(s);
		}
		return lst;
	}
	
	public void loadObjectsAndCalcBuildings(SpatialSearchContext ctx) throws IOException {
		ctx.stats.sub2LoadObjectsBldTime.start();
		loadObjects(ctx);
		if (ctx.isCancelled()) {
			return;
		}
		List<SpatialSearchToken> missingTokens = getMissingTokens(ctx);
		if (ctx.settings.SEARCH_POI_REF) {
			for (int indx = 0; indx < getCombinations(); indx++) {
				if (ctx.isCancelled()) {
					return;
				}
				if (!skipResults.contains(indx)) {
					checkAmenityRef(missingTokens, indx);
				}
			}
		}
		if (ctx.settings.SEARCH_BUILDINGS) {
			Map<String, BuildingCache> bldCheckCache = new HashMap<>();
			for (int indx = 0; indx < getCombinations(); indx++) {
				if (ctx.isCancelled()) {
					return;
				}
				if (!skipResults.contains(indx)) {
					calcBuilding(ctx, indx, missingTokens, bldCheckCache);
				}
//				if (!skipResults.contains(indx)) {
//					System.out.println(indx + " " + getRawAtoms(indx) + " " + skipResults.contains(indx));
//				}
			}
		}
		if (ctx.settings.SEARCH_STREET_INTERSECTIONS) {
			for (int indx = 0; indx < getCombinations(); indx++) {
				if (ctx.isCancelled()) {
					return;
				}
				if (!skipResults.contains(indx)) {
					calcStreetIntersections(ctx, indx);
				}
			}
		}
		// filter incomplete brand name if there are enough results
		filterIncompleteBrands(ctx);
		ctx.stats.sub2LoadObjectsBldTime.finish();
	}

	private void filterIncompleteBrands(SpatialSearchContext ctx) {
		for (int indx = 0; indx < getCombinations(); indx++) {
			if (!skipResults.contains(indx)) {
				int poiTypeTokens = 0;
				NameIndexAtom poiType = null;
				boolean partOnBuilding = false;
				List<String> categoryWords = new ArrayList<>();
				for (int i = 0; i < tCount; i++) {
					NameIndexAtom atom = linearResults.get(indx * tCount + i);
					if (atom.isPoiCategory()) {
						partOnBuilding |= tokens[i].likelyPartOfBuilding() || tokens[i].getMainNumber() > 0;
						poiTypeTokens++;
						poiType = atom;
						categoryWords.add(SearchAlgorithms.alignChars(tokens[i].word.toLowerCase()));
					}
				}
				// the category words must cover a name of the type they match, not the shortest name of the type
				if (poiTypeTokens > 0 && tCount > 1 && 
						ctx.poiSearch.getById((int) poiType.id).tokensInMatchedName(categoryWords) > poiTypeTokens) {
					skipResults.put(indx, true);
				}  else if(tCount > 1 && poiTypeTokens == 1 && partOnBuilding) {
					skipResults.put(indx, true);
				}
			}
		}
	}

	private void checkAmenityRef(List<SpatialSearchToken> missingTokens, int indx) {
		int refInd = 0;
		String queryRef = null;
		Set<String> objectRef = null;
		Amenity poi = null;
		for (refInd = 0; refInd < tCount; refInd++) {
			NameIndexAtom refAtom = linearResults.get(indx * tCount + refInd);
			if (refAtom.buildingOrRefInd >= 0 && refAtom.isPOI()) {
				int amenityTokenInd = getTokenByOriginalOrder(refAtom.buildingOrRefInd);
				if (amenityTokenInd < 0) {
					skipResults.put(indx, true);
					return;
				}
				boolean wrong = false;
				NameIndexAtom poiAtom  = null;
				// mix of 2 refs or not present or street
				for (int k = 0; k < tCount; k++) {
					NameIndexAtom check = linearResults.get(indx * tCount + k);
					if (check != null && check.isPOI() && !check.isPOIRef()) {
						if(check.id == refAtom.id) {
							poiAtom = check;
						} else {
							wrong = true;
							break;
						}
					}
				}
				if (poiAtom == null || poiAtom.object == null || wrong) {
					skipResults.put(indx, true);
					return;
				}
				Amenity as = (Amenity) poiAtom.object;
				poi = as;
				String ref = as.getAdditionalInfo("ref");
				if (ref == null) {
					ref = as.getAdditionalInfo("ref_post");
				}
				if (objectRef == null && ref != null) {
					objectRef = SearchAlgorithms.getBuildingCompareSet(ref, tempBuildNames2);
				} else {
					int num = Algorithms.extractIntegerNumber(as.getName());
					if (num > 0) {
						Set<String> objectSet = SearchAlgorithms.getBuildingCompareSet(poiAtom.name, tempBuildNames2);
						// don't count twice (as query already assigned)
						String numInTheName = num + "";
						if (!objectSet.contains(numInTheName)) {
							objectRef = Collections.singleton(numInTheName);
						}
					}
				}
				if (queryRef == null) {
					queryRef = tokens[refInd].word;
				} else {
					queryRef += " " + tokens[refInd].word;
				}
			}
		}
		if (queryRef != null) {
			Set<String> querySetRef = SearchAlgorithms.getBuildingCompareSet(queryRef, tempBuildNames1);
			int match = -1;
			if (objectRef != null && objectRef.size() > 0) {
				if (objectRef.equals(querySetRef)) {
					// no use case to count duplicates
					// if (tempBuildNames1.size() > objectRef.size()) {
					match = 0;
				} else if (querySetRef.size() == objectRef.size() + 1 && querySetRef.containsAll(objectRef)) {
					match = 1;
				}
			}
			if (match >= 0) {
				match += countHouseWordsNotInPoi(indx, poi, objectRef);
				extraNameMatch.put(indx, queryRef);
				if (match > 0) {
					surplusWords.put(indx, -match);
				}
			} else {
				skipResults.put(indx, true);
			}
		}
	}

	
	
	private void calcStreetIntersections(SpatialSearchContext ctx, int indx) {
		NameIndexAtom first = null;
		NameIndexAtom second = null;
		for (int i = 0; i < tCount; i++) {
			NameIndexAtom atom = linearResults.get(indx * tCount + i);
			if (atom.object instanceof Street && !atom.isCityStreetName()) {
				if (first == null || first.object.getId().equals(atom.object.getId())) {
					first = atom;
				} else {
					second = atom;
				}
			}
		}
		if (first != null && first.object instanceof Street s1 && second != null
				&& second.object instanceof Street s2) {
			LatLon insLoc = null; 
			if (insLoc == null) {
				for (Street ins : s1.getIntersectedStreets()) {
					if (ins.getName().equals(s2.getName())) {
						insLoc = ins.getLocation();
//						System.out.printf("INTERSECTION x1 %.4f, %.4f %s (%s) x %s\n", insLoc.getLatitude(),
//								insLoc.getLongitude(), second.toString(), ins.getName(), first.toString());
						break;
					}
				}
			}
			if (insLoc == null) {
				for (Street ins : s2.getIntersectedStreets()) {
					if (ins.getName().equals(s1.getName())) {
						insLoc = ins.getLocation();
//						System.out.printf("INTERSECTION x2 %.4f, %.4f %s (%s) x %s\n", ins.getLocation().getLatitude(),
//								ins.getLocation().getLongitude(), first.toString(), ins.getName(), second.toString());
						break;
					}
				}
			}
			if (insLoc == null && ctx.settings.ALLOW_VIRTUAL_STREET_INTERSECTIONS && 
					s2.getIntersectedStreets().size() > 0 && s1.getIntersectedStreets().size() > 0) {
				// some virtual streets from addr:place end up without names and with 0 intersected streets Venezia
				LatLon l1 = s1.getLocation();
				LatLon l2 = s2.getLocation();
				insLoc = new LatLon(l1.getLatitude() / 2 + l2.getLatitude() / 2, l1.getLongitude() / 2 + l2.getLongitude() / 2);
// 				System.out.printf("INTERSECTION NO %.4f %.4f %s x %s\n", insLoc.getLatitude(),
//						insLoc.getLongitude(), first.toString(), second.toString());
			}
			if (insLoc != null && !first.isCityStreetName() && !second.isCityStreetName()) {
				preciseLocations.put(indx, insLoc);
			} else {
				skipResults.put(indx, true);
			}
		}
	}
	
	private record BuildingCache(Building bld, int indx, LatLon loc, int surplus) {
		
	}
	private void calcBuilding(SpatialSearchContext ctx, int indx, List<SpatialSearchToken> missingTokens,
			Map<String, BuildingCache> bldCheckCache) {
		List<NameIndexAtom> blds = new ArrayList<>();
		String searchKey = "";
		NameIndexAtom noBldStreet = null; 
		for (int i = 0; i < tCount; i++) {
			NameIndexAtom bld = linearResults.get(indx * tCount + i);
			if (bld.buildingOrRefInd >= 0 && !bld.isPOI() && !bld.isPoiCategory()) {
				int strTokenInd = getTokenByOriginalOrder(bld.buildingOrRefInd);
				if (strTokenInd < 0) {
					skipResults.put(indx, true);
					break;
				}
				boolean missing = false;
				boolean otherStreet = false;
				for (int k = 0; k < tCount; k++) {
					NameIndexAtom streetAtom = linearResults.get(indx * tCount + k);
					if (streetAtom != null && streetAtom.isStreet()) {
						if (streetAtom.id == bld.id) {
							missing = false;
						} else {
							otherStreet = true;
							break;
						}
					}
				}
				if (missing || (otherStreet && !bld.isCityStreetName())) {
					skipResults.put(indx, true);
					return;
				}
				blds.add(bld);
				searchKey += tokens[i].word + " ";
			} else if (bld.isStreet() && bld.isCityStreetName()) {
				noBldStreet = bld;
			}
		}
		if (blds.size() == 0 && noBldStreet != null) {
			// don't display such streets
			skipResults.put(indx, true);
		}
		// check many buildings on same street possibly unit or ref
		if (blds.size() > 0) {
			NameIndexAtom bldRefObj = blds.get(0);
			String bldName = searchKey.trim();
			String cacheKey = bldRefObj.id + " " + bldName;
			BuildingCache bldObj = null;
			LatLon loc = null;
			if (bldCheckCache.containsKey(cacheKey)) {
				bldObj = bldCheckCache.get(cacheKey);
			} else {
				int[] matchExtraWord = new int[1];
				Building bldres = checkBuilding(ctx, bldRefObj, (Street) bldRefObj.object, bldName, matchExtraWord);
				loc = null;
				if (bldres != null) {
					loc = bldres.isInterpolation() ? bldres.getLocation(bldres.interpolation(bldName)) : null;
//					System.out.printf("%d Building found [%d] '%s' -'%s': %s\n", indx, matchExtraWord[0], bldres, bldName, bldRefObj.object);
				} else {
//					System.out.printf("%d No building '%s': %s\n", indx, bldName, bldRefObj.object + " " + ((Street) bldRefObj.object).getBuildings());
				}
				int maxExtraWords = Math.max(1, blds.size() - 1);
				bldObj = new BuildingCache(bldres, indx, loc, Math.max(matchExtraWord[0], -maxExtraWords));
				bldCheckCache.put(cacheKey, bldObj);
			}
			if (bldObj.bld == null) {
				// no such house in the map: offer the street under the houses found, as 18 for 18 B
				surplusWords.put(indx, -blds.size());
			} else if (!checkBuildingPoiLocation(ctx, indx, bldObj.bld, loc)) {
				skipResults.put(indx, true);
			} else {
				// assign buildings
				if (bldRefObj.bldObject == null || 
						bldRefObj.bldObject.getName().length() < bldObj.bld.getName().length()) {
					bldRefObj.bldObject = bldObj.bld;
				}
				if (bldObj.surplus != 0) {
					surplusWords.put(indx, bldObj.surplus);
				}
				if (bldObj.loc != null) {
					preciseLocations.put(indx, bldObj.loc);
					extraNameMatch.put(indx, bldName);
				}
			}
			int poiHouseWords = countPoiHouseWords(indx);
			if (poiHouseWords > 0) {
				surplusWords.merge(indx, -poiHouseWords, Integer::sum);
			}
		}
		
	}

	private int countHouseWordsNotInPoi(int indx, Amenity poi, Set<String> poiRef) {
		List<String> names = new ArrayList<>(poi.getOtherNames());
		names.add(poi.getName());
		names.addAll(poi.getAltNamesMap().values());
		String altName = poi.getAdditionalInfo("alt_name");
		if (altName != null) {
			names.add(altName);
		}
		Set<String> poiWords = new HashSet<>(poiRef);
		for (String name : names) {
			poiWords.addAll(SearchAlgorithms.getBuildingCompareSet(name, null));
		}
		int count = 0;
		for (int i = 0; i < tCount; i++) {
			NameIndexAtom atom = linearResults.get(indx * tCount + i);
			if (atom.isPOI() && !atom.isPOIRef() && tokens[i].likelyPartOfBuilding()
					&& !poiWords.containsAll(SearchAlgorithms.getBuildingCompareSet(tokens[i].word, null))) {
				count++;
			}
		}
		return count;
	}

	private int countPoiHouseWords(int indx) {
		int count = 0;
		for (int i = 0; i < tCount; i++) {
			NameIndexAtom poi = linearResults.get(indx * tCount + i);
			if (poi.isPOI() && matchesOnlyHouseWords(indx, poi)) {
				count++;
			}
		}
		return count;
	}

	private boolean matchesOnlyHouseWords(int indx, NameIndexAtom poi) {
		for (int i = 0; i < tCount; i++) {
			NameIndexAtom atom = linearResults.get(indx * tCount + i);
			if (atom.isPOI() && atom.id == poi.id && !tokens[i].likelyPartOfBuilding()) {
				return false;
			}
		}
		return true;
	}
	
	
	private boolean checkBuildingPoiLocation(SpatialSearchContext ctx, int indx, Building bld, LatLon loc) {
		if (loc == null) {
			loc = bld.getLocation();
		}
		List<NameIndexAtom> lst = getRawAtoms(indx);
		int[] bldBbox = null;
		for (NameIndexAtom p : lst) {
			if (p.isPOI()) {
				if (bldBbox == null) {
					QuadRect qr = MapUtils.calculate31BboxUsingRhumb(ctx.settings.POI_HOUSE_DEFAULT_RADIUS, loc);
					bldBbox = new int[] { (int) qr.left, (int) qr.top, (int) qr.right, (int) qr.bottom };
				}
				if (!p.coords.intersects(bldBbox)) {
					return false;
				}
			}
		}
		return true;
	}

	private Building checkBuilding(SpatialSearchContext ctx, NameIndexAtom atom, Street street, String bld, int[] matchExtraWord) {
		Building interpolation = null;
		Building partial2 = null;
		int partial2Extra = 0;
		double distPartial1 = 0;
		Building partial1 = null;
		boolean partial1First = false;
		double distExact = 0;
		Building exact = null;
		Set<String> query = SearchAlgorithms.getBuildingCompareSet(bld, tempBuildNames1);
		for (Building b : street.getBuildings()) {
			if (b.isInterpolation()) {
				// interpolation only over 1 set
				if (query.size() == 1 && b.belongsToInterpolation(query.iterator().next())) {
					interpolation = b;
				} else if (query.size() > 1 && b.belongsToInterpolation(bld)) {
					interpolation = b;
				}
			} else {
				Set<String> bldSet = SearchAlgorithms.getBuildingCompareSet(b.getName(), tempBuildNames2);
				boolean first = !tempBuildNames1.isEmpty() && !tempBuildNames2.isEmpty() && tempBuildNames1.get(0).equals(tempBuildNames2.get(0));
//				System.out.println(street + " " + original + " ?= " + cmp);
				if (bldSet.equals(query)) {
					// exact match but could be duplicates 8-8
					// duplicate could be in query or in house number
					if ((tempBuildNames2.size() > bldSet.size() || tempBuildNames1.size() > query.size()) 
							&& !tempBuildNames2.equals(tempBuildNames1)) {
						double d = ctx.location == null ? 0 : MapUtils.getDistance(ctx.location, b.getLocation());
						// just for tests makes sense
						if (first != partial1First ? first : (distPartial1 == 0 || d < distPartial1)) {
							partial1 = b;
							distPartial1 = d;
							partial1First = first;
						}
					} else {
						// just for tests makes sense
						double d = ctx.location == null ? 0 : MapUtils.getDistance(ctx.location, b.getLocation());
						if (distExact == 0 || d < distExact) {
							exact = b;
							distExact = d;
						}
//						return b;
					}
				}
				if (bldSet.size() == query.size() + 1 || bldSet.size() == query.size() + 2) {
					// case data only 18-B present, 18 searched (151 + unit Upper level)
					if (bldSet.containsAll(query)) {
						double d = ctx.location == null ? 0 : MapUtils.getDistance(ctx.location, b.getLocation());
						// just for tests makes sense
						if (first != partial1First ? first : (distPartial1 == 0 || d < distPartial1)) {
							partial1 = b;
							distPartial1 = d;
							partial1First = first;
						}
					}
				} else if (!bldSet.isEmpty() && query.containsAll(bldSet)) {
					// case data only 18 present, 18-B or 18 apt 4b searched
					int extra = query.size() - bldSet.size();
					if (partial2 == null || extra < partial2Extra || (extra == partial2Extra && first)) {
						partial2 = b;
						partial2Extra = extra;
					}
				}
			}
		}
		if (exact != null) {
			return exact;
		}
		if (partial1 != null) {
			if (tempBuildNames1.size() > query.size()) {
				matchExtraWord[0] = -1;
			}
			return partial1;
		}
		if (partial2 != null && query.size() > 1) {
			matchExtraWord[0] = -partial2Extra;
			return partial2;
		}
		if (interpolation != null) {
			if (query.size() > 1) {
				matchExtraWord[0] = -(query.size() - 1);
			}
			if (tempBuildNames1.size() > 1) {
				matchExtraWord[0] = -(tempBuildNames1.size() - 1);
			}
			return interpolation;
		}
		if (partial2 != null) {
			matchExtraWord[0] = -partial2Extra;
			return partial2;
		}
		return null;
	}

	private int getTokenByOriginalOrder(int originalOrder) {
		for(int ind = 0; ind < tokens.length; ind++) {
			if (tokens[ind].originalOrder == originalOrder) {
				return ind;
			}
		}
		return -1;
	}

	public SpatialSearchToken getFirstToken() {
		return tokens.length == 0 ? null : tokens[0];
	}
	
	public int nearbyResult(int ind) {
		int min = 0;
		for (int i = 0; i < tCount; i++) {
			NameIndexAtom ni = linearResults.get(ind * tCount + i);
			min = Math.max(ni.nearbyRadius, min);
		}
		return min;
	}
	
	public List<NameIndexAtom> getRawAtoms(int ind) {
		return linearResults.subList(ind * tCount, (ind + 1) * tCount);
	}
	
	public long getRawAtomsSumId(int ind) {
		long l = 0;
		for(NameIndexAtom a : linearResults.subList(ind * tCount, (ind + 1) * tCount)) {
			l += a.id; 
		}
		return l;
	}

	public int getCombinations() {
		return tileIds.size();
	}

	public int getTokenCount() {
		return tCount;
	}
	
	public List<SpatialSearchResult> getFinalResult() {
		return finalResult;
	}

	public List<SpatialSearchResult> sortResults(SpatialSearchContext ctx, boolean deduplicate) {
		finalResult = new ArrayList<>(tileIds.size());
		for (int i = 0; i < tileIds.size(); i++) {
			if (!skipResults.containsKey(i)) {
				finalResult.add(new SpatialSearchResult(this, i, preciseLocations.get(i), extraNameMatch.get(i),
						surplusWords.get(i)));
			}
		}		
		finalResult = sortResults(ctx, finalResult, deduplicate);
		return finalResult;
	}

	public List<SpatialSearchResult> sortResults(SpatialSearchContext ctx, List<SpatialSearchResult> finalResult, boolean deduplicate) {
		if (ctx.ranking != null) {
			for (SpatialSearchResult r : finalResult) {
				r.score = ctx.ranking.score(r, ctx.location);
			}
		}
		Collections.sort(finalResult, (o1, o2) -> SpatialSearchResult.compare(o1, o2, ctx.location, ctx.ranking));
		if (deduplicate) {
			uniqueIdsResults.clear();
			extraIdsResults.clear();
			List<SpatialSearchResult> result = new ArrayList<>();
			// the same osm object can come without wikidata from one map and with it from another (Khotiv, #25940)
			Map<Long, String> wikidataByOsmId = new HashMap<>();
			for (SpatialSearchResult s : finalResult) {
				MapObject o = s.getMainObject();
				if (o != null && !Algorithms.isEmpty(o.getWikidata()) && s.getIdDeduplication() != -1) {
					wikidataByOsmId.putIfAbsent(s.getIdDeduplication(), o.getWikidata());
				}
			}

			for (SpatialSearchResult s : finalResult) {
				boolean isUniq = true;
				long uniqueId = s.getIdDeduplication();
				if (uniqueIdsResults.containsKey(uniqueId)) {
					SpatialSearchResult unique = uniqueIdsResults.get(uniqueId);
					unique.addExtraResult(s, ctx.settings.LANG_DEDUPLICATE);
					unique.moveToNearestRouteSegment(ctx.location);
					isUniq = false;
				} else if (uniqueId != -1) {
					uniqueIdsResults.put(uniqueId, s);
				}
				List<String> extraDuplicateKeys = s.extraDeduplicateKeys(ctx);
				MapObject o = s.getMainObject();
				String wikidata = o == null || !Algorithms.isEmpty(o.getWikidata()) ? null : wikidataByOsmId.get(uniqueId);
				if (wikidata != null) {
					extraDuplicateKeys = extraDuplicateKeys == null ? new ArrayList<>() : new ArrayList<>(extraDuplicateKeys);
					extraDuplicateKeys.add(wikidata);
				}
				if (extraDuplicateKeys != null) {
					for (String key : extraDuplicateKeys) {
						if (extraIdsResults.containsKey(key)) {
							SpatialSearchResult unique = extraIdsResults.get(key);
							unique.addExtraResult(s, ctx.settings.LANG_DEDUPLICATE);
							unique.moveToNearestRouteSegment(ctx.location);
							isUniq = false;
						} else {
							extraIdsResults.put(key, s);
						}
					}
				}
				if (isUniq) {
					result.add(s);
				}
			}
			finalResult = deduplicateByProximity(result, ctx);
		}
		return finalResult;
	}


	private String dedupName(SpatialSearchResult r) {
		MapObject o = r.getMainObject();
		String name = o == null ? null : o.getName();
		if (Algorithms.isEmpty(name)) {
			return null;
		}
		String n = SearchAlgorithms.normalizeToken(SearchAlgorithms.alignChars(name));
		return Algorithms.isEmpty(n) ? null : n.trim().toLowerCase();
	}
	
	private List<SpatialSearchResult> deduplicateByProximity(List<SpatialSearchResult> sorted,
			SpatialSearchContext ctx) {
		// first pass: name every row and chain it to the previous row of that name
		Map<String, SpatialSearchResult> lastSameName = new HashMap<>();
		for (SpatialSearchResult s : sorted) {
			s.dedupName = dedupName(s);
			if (s.dedupName != null) {
				s.prevDedupSameName = lastSameName.put(s.dedupName, s);
			}
		}
		List<SpatialSearchResult> out = new ArrayList<>(sorted.size());
		// quick check - a category search asked for all the objects themselves
		int categoryId = !sorted.isEmpty() && sorted.get(0).isPoiCategory() ? (int) sorted.get(0).getFirstRef().atom.id : -1;
		for (SpatialSearchResult s : sorted) {
			SpatialSearchResult same = null;
			if (s.dedupName != null && s.getLatLon() != null && !s.isPoiCategory() && !isOfCategory(s, categoryId)) {
				SpatialSearchResult prev = s.prevDedupSameName;
				for (int i = 0; i < MAX_SAME_NAME && prev != null; i++) {
					if (prev.getLatLon() != null && isSamePlace(prev, s)) {
						same = prev;
						break;
					}
					prev = prev.prevDedupSameName;
				}
			}
			if (same != null) {
//				same.addExtraResult(s, ctx.settings.LANG_DEDUPLICATE); // could be different objects don't mix
			} else {
				out.add(s);
			}
		}
		return out;
	}

	private boolean isSamePlace(SpatialSearchResult a, SpatialSearchResult b) {
		double distance = MapUtils.getDistance(a.getLatLon(), b.getLatLon());
		boolean alikeA = SpatialSearchRanking.isSubordinateNode(a), alikeB = SpatialSearchRanking.isSubordinateNode(b);
		if (alikeA || alikeB) {
			// searched by name, what is named alike a place is absorbed by it: a stop
			// called after the street, the village, the station it stands at - pref-0001, pref-0082, pref-0103, pref-0108;
			if (alikeA != alikeB && SpatialSearchRanking.isProminent(alikeA ? a : b)) {
				return false;
			}
			return distance <= SAME_FACILITY_M;
		}
		boolean street = a.getMainObject() instanceof Street;
		if (street != (b.getMainObject() instanceof Street)) {
			return false;
		}
		if (street) {
			// a line's coordinate says little, so the city decides: pref-0107
			City c1 = ((Street) a.getMainObject()).getCity();
			City c2 = ((Street) b.getMainObject()).getCity();
			return c1 != null && c2 != null && c1.getName().equals(c2.getName()) && distance <= SAME_STREET_M;
		}
		if (isMetro(a) != isMetro(b)) {
			return false;
		}
		return distance <= SAME_PLACE_M;
	}


	private boolean isMetro(SpatialSearchResult r) {
		SpatialSearchResultRef head = r == null ? null : r.getFirstRef();
		return head != null && head.atom.object instanceof Amenity a && a.getAdditionalInfo("subway_station") != null;
	}

	private boolean isOfCategory(SpatialSearchResult r, int categoryId) {
		SpatialSearchResultRef head = r.getFirstRef();
		return categoryId != -1 && head != null && head.atom.poiTypes != null && head.atom.poiTypes.contains(categoryId);
	}


	@FunctionalInterface
	private interface IterateIntersection {

		void iterate(int parentIndx, NameIndexAtom atom, int atomIndex);

	}
	
	private void iterateIntersection(SpatialSearchResultsList parent, SpatialSearchToken token,
			SpatialTextSearchSettings settings, IterateIntersection iterate) {
		if (settings.DEV_USE_SKIP_HASH_TREE) {
			token.quadTreeSkip.build();
			HashSkipTileQuadTreeJoiner<Integer, Integer> joiner = new HashSkipTileQuadTreeJoiner<>(token.quadTreeSkip, parent.quadTreeSkip);
			joiner.joinAllBuckets((i1, i2) -> {
				iterate.iterate(i2.obj, token.atoms.get(i1.obj), i1.obj);
			}, null, null);
			quadTreeSkip.build();
			return;
		}
		// 1. iterate parent objects and find all objects from <parent>
		//    that are fully inside object <token> or have same the same tile
		for (int i = 0; i < parent.tileIds.size(); i++) {
			long tileId = parent.tileIds.get(i);
			int zoom = parent.tileZooms.get(i);
			final int indx = i;
			token.quadTree.forEachMatch(zoom, tileId, atoms -> {
				for (int ij = 0; ij < atoms.size(); ij++) {
					Integer indxAtom = atoms.get(ij);
					iterate.iterate(indx, token.atoms.get(indxAtom), indxAtom);
				}
			});
		}
		// 2. reverse search quad tree from <token> and find objects
		//    that are fully inside any object <parent> and not the same the same tile!
		for(int indxAtom = 0; indxAtom < token.atoms.size(); indxAtom++) {
			final int findxAtom = indxAtom;
			NameIndexAtom atom = token.atoms.get(indxAtom);
			parent.quadTree.forEachMatchHigherZoom(atom.coords.bboxTileZoom, atom.coords.bboxTileId, indxs -> {
				for (int indx : indxs) {
					iterate.iterate(indx, atom, findxAtom);
				}
			});
		}
	}
 	
	private void calculateMainIntersection(SpatialSearchContext ctx, SpatialSearchToken token, SpatialSearchResultsList parent) {
		if (parent.getTokenCount() == 0) {
			for (int indxAtom = 0; indxAtom < token.atoms.size(); indxAtom++) {
				NameIndexAtom atom = token.atoms.get(indxAtom);
				if (token.deletedAtoms.contains(indxAtom)) {
					continue;
				}
				addResult(null, 0, atom, 0, ctx.settings);
			}
		} else if (parent.getCombinations() > 0) {
			long nt = System.nanoTime();
			TIntArrayList[] intersections = new TIntArrayList[limitIntersection + 1];
			TIntArrayList[] interPoiStreet = new TIntArrayList[limitIntersection + 1]; // type 1
			TIntArrayList[] interPoiPoiOrStreetStreet = new TIntArrayList[limitIntersection + 1]; // type 2
			for(int i = 0; i < intersections.length; i++) {
				intersections[i] = new TIntArrayList();
				interPoiPoiOrStreetStreet[i] = new TIntArrayList();
				interPoiStreet[i] = new TIntArrayList();
			}
			int originalLimit = limitIntersection;
			int[] typeIntersection = new int[] { 0 };
			iterateIntersection(parent, token, ctx.settings , (parentIndx, atom,  indxAtom) -> {
				if (token.deletedAtoms.contains(indxAtom)) {
					return;
				}
				int level = Math.max(atom.nearbyRadius, parent.nearbyResult(parentIndx));
				if (level > limitIntersection) {
					return;
				}
				
				boolean acceptIntersection = false;
				acceptIntersection = acceptIntersection(ctx, parent, parentIndx, token, atom, typeIntersection);
//				long intId = atom.id + parent.getRawAtomsSumId(parentIndx);
//				if (intId == 81305567235l) {
//					System.out.println(intId + " " + atom + " " + parent.getRawAtoms(parentIndx) + " == " + acceptIntersection);
//				}
				if (acceptIntersection) {
					TIntArrayList c = intersections[level];
					if (typeIntersection[0] == 2) {
						c = interPoiPoiOrStreetStreet[level];
					} else if (typeIntersection[0] == 1) {
						c = interPoiStreet[level];
					}
					c.add(parentIndx);
					c.add(indxAtom);
					c.add(typeIntersection[0]);
				}
			});
			List<String> sizes = new ArrayList<String>();
			for (int k = 0; k < intersections.length; k++) {
				sizes.add(String.format("%,d/%,d/%,d", intersections[k].size() / 3,
						interPoiStreet[k].size() /3, interPoiPoiOrStreetStreet[k].size() /3));
			}
			int newLevel = 0;
			TIntArrayList res = new TIntArrayList();
			newLevel = addResIntersections(ctx.settings.OPTIM_LIMIT_INTERSECTIONS * 3, intersections, limitIntersection, res);
			addResIntersections(ctx.settings.OPTIM_LIMIT_INTERSECTIONS * 3, interPoiStreet, newLevel, res);
			addResIntersections(ctx.settings.OPTIM_LIMIT_INTERSECTIONS * 3, interPoiPoiOrStreetStreet, newLevel, res);
			
			if (ctx.stats.printLogs) {
				System.out.printf("Intersect (%.0f ms) /\\: %s (%d) -> %,d (%,d): '%s' (%,d) + %s (%,d)\n", 
					(System.nanoTime() - nt) / 1e6, sizes, originalLimit, res.size() / 3, newLevel,  
					token.originalWord, token.atoms.size(),
					parent.wordTokens(), parent.getCombinations());
				
			}
			limitIntersection = newLevel;
			TIntIterator it = res.iterator();
			while (it.hasNext()) {
				int parentIndx = it.next();
				int indxAtom = it.next();
				int type = it.next();
				addResult(parent, parentIndx, token.atoms.get(indxAtom), type, ctx.settings);
//				System.out.println(getRawAtoms(getCombinations() - 1));
			}
		}
		if (ctx.settings.DEV_USE_SKIP_HASH_TREE) {
			quadTreeSkip.build();
		}
	}

	private int addResIntersections(int limit, TIntArrayList[] intersections, int maxLevel, TIntArrayList res) {
		int newLevel = 0;
		for (int level = 0; level <= maxLevel; level++) {
			TIntArrayList toAdd = intersections[level];
			if (res.size() == 0 || (level == 0 && maxLevel > 0) || res.size() + toAdd.size() < limit) {
				res.addAll(toAdd);
				newLevel = level;
			} else {
				break;
			}
		}
		return newLevel;
	}


	public int sumTokenAtomSize() {
		int sum = 0;
		for (SpatialSearchToken s : tokens) {
			sum += s.atoms.size();
		}
		return sum;
	}
	
	boolean addResult(SpatialSearchResultsList parent, int pindx, NameIndexAtom a, int typeIntersection,
			SpatialTextSearchSettings settings) {
		finalResult = null;
		int pzoom = parent == null ? 0 : parent.tileZooms.get(pindx);
		int zoom = Math.max(pzoom, a.coords.bboxTileZoom);
		long tileId = pzoom > a.coords.bboxTileZoom ? parent.tileIds.get(pindx) : a.coords.bboxTileId;
		int insIndx = this.tileIds.size();
		this.linearResults.add(a);
		for (int i = 0; parent != null && i < parent.tCount; i++) {
			this.linearResults.add(parent.linearResults.get(pindx * parent.tCount + i));
		}
		this.typeIntersections.add(typeIntersection);
		this.tileIds.add(tileId);
		this.tileZooms.add(zoom);
		quadTree.put(zoom, tileId, insIndx);
		if (settings.DEV_USE_SKIP_HASH_TREE) {
			int[] target = new int[] { a.coords.bbox31[0], a.coords.bbox31[1], a.coords.bbox31[2], a.coords.bbox31[3] };
			for (int i = 0; parent != null && i < parent.tCount; i++) {
				NameIndexAtom pa = parent.linearResults.get(pindx * parent.tCount + i);
				clipBbox(target, pa.coords.bbox31);
			}
			quadTreeSkip.addObject(insIndx, target, insIndx);
		}
		return true;
	}

	public static void clipBbox(int[] srcAndTarget, int[] bbox31) {
		srcAndTarget[0] = Math.max(srcAndTarget[0], bbox31[0]); // xleft
	    srcAndTarget[1] = Math.max(srcAndTarget[1], bbox31[1]); // ytop
	    srcAndTarget[2] = Math.min(srcAndTarget[2], bbox31[2]); // xright
	    srcAndTarget[3] = Math.min(srcAndTarget[3], bbox31[3]); // ybottom
	}

	private boolean acceptIntersection(SpatialSearchContext ctx,  SpatialSearchResultsList parent, int pindx, SpatialSearchToken token, NameIndexAtom a,
			int[] typeIntersection) {
		SpatialTextSearchSettings settings = ctx.settings;
		typeIntersection[0] = -1;
		// 1. speed up for same id
		// Don't allow intersect potential building with other object
		for (int i = 0; parent != null && i < parent.tCount; i++) {
			NameIndexAtom pa = parent.linearResults.get(pindx * parent.tCount + i);
			if (pa.id == a.id) {
				typeIntersection[0] = parent.typeIntersections.get(pindx);
				continue;
			}
			// pa and a using same tokens for street & house but different streets / poi same as below
			if (parent.tokens[i].originalOrder == a.buildingOrRefInd) {
				return false;
			} else if (pa.buildingOrRefInd == token.originalOrder) {
				return false;
			}
			// don't intersect building with other street except if street-building is city
			if ((pa.buildingOrRefInd >= 0) && a.isStreetBuilding() && !pa.isCityStreetName()) {
				return false;
			} else if ((a.buildingOrRefInd >= 0) && pa.isStreetBuilding() && !a.isCityStreetName()) {
				return false; 
			}
			// if poi doesn't have bbox don't intersect or add bbox! (transport stops take street names)
			if (!ctx.settings.ALLOW_HOUSE_POI_TYPE_INTERSECTION) {
				if ((pa.buildingOrRefInd >= 0) && a.isPOI() && a.coords.bbox31 == null) {
					return false;
				} else if ((a.buildingOrRefInd >= 0) && pa.isPOI() && pa.coords.bbox31 == null) {
					return false;
				}
			}
//			
		}
		// 2. Duplicate words in query
		for (int i = 0; parent != null && i < parent.tCount; i++) {
			NameIndexAtom pa = parent.linearResults.get(pindx * parent.tCount + i);
			if (pa.id == a.id && tokens[0].word.equals(tokens[i + 1].word) && 
					!pa.isBuilding() && !a.isBuilding()) {
				// NameIndexAtom supports "<word> <...> <word>" but it's not present in DATA now
				int indexOf = a.name.indexOf(tokens[0].word, pindx);
				if (indexOf != -1 && a.name.indexOf(tokens[0].word, indexOf + 1) >= 0) {
					// duplicate name in object
//					System.out.println("Duplicate word  " + a.name);
				} else {
					return false;
				}
			}
		}
		SpatialSearchToken poiTypeToken = tokens[0];
		NameIndexAtom poiType = a.isPoiCategory() ? a : null;
		boolean buildingPresent = a.isBuilding();
		for (int i = 0; parent != null && i < parent.tCount; i++) {
			NameIndexAtom pa = parent.linearResults.get(pindx * parent.tCount + i);
			if (pa.isBuilding()) {
				buildingPresent = true;
			} else if (pa.isPoiCategory()) {
				if (poiType == null || pa.id == poiType.id) {
					poiType = pa;
					poiTypeToken = parent.tokens[i];
				} else {
					// no 2 poi categories for now (vegan cafe)
					return false;
				}
			}
		}
		if (poiType != null && buildingPresent) {
			return false;
		}
		// speed up for same id checks
		// It affects correctness [results on duplicate words (buildings - unit test) see below] 
		if (typeIntersection[0] >= 0) {
			return true;
		}
		typeIntersection[0] = 0;
		// 3. Precise intersection
		// no cache for parent now needed
		if (!settings.DEV_USE_SKIP_HASH_TREE) {
			// not needed for skip hash tree to be deleted
			boolean intersect = true;
			for (int i = 0; parent != null && i < parent.tCount; i++) {
				NameIndexAtom pa = parent.linearResults.get(pindx * parent.tCount + i);
				if (!pa.coords.intersects(a.coords)) {
					intersect = false;
					break;
				}
			}
			if (!intersect) {
				return false;
			}
		}
		// 4. New intersection check the limits
		HashMap<Long, NameIndexAtom> atomObjs = new HashMap<>(4);
		// we check that poi category is complete in the end 
		boolean poiCategoryOnMatchingWord = false;
		boolean poiCategoryOnNumber = false;
		if (a.atomicObject()) {
			atomObjs.put(a.id, a);
		}
		if (!a.isPoiCategory()) {
			poiCategoryOnMatchingWord |= token.hasPoiCategoryKeys();
		} else {
			poiCategoryOnNumber = token.likelyPartOfBuilding() || token.getMainNumber() > 0;
		}
		
		boolean duplicateWord = false;
		for (int i = 0; parent != null && i < parent.tCount; i++) {
			NameIndexAtom pa = parent.linearResults.get(pindx * parent.tCount + i);
			if (pa.id == a.id) {
				continue;
			}
			// check that token is reused in parent
			// ignore every object that has this name already (except duplicate words && numbers assigned to building)
			if (!tokens[0].word.equals(parent.tokens[i].word) && !duplicateWord) {
				NameIndexAtom existing = parent.tokens[i].index.get(a.id);
				// it might be duplicate word which is not explored yet see test 'SW Summit Valley Ln, Lee's Summit'
				// 'valley' x 'ln' x 'lee' (already has combination of 2) x 'summit' (breaks here) 'summit'
				if (existing != null && !existing.isBuilding() && !existing.isPOIRef()) {
					return false;
				}
				existing = tokens[0].index.get(pa.id);
				if (existing != null && !existing.isBuilding() && !existing.isPOIRef()) {
					return false;
				}
			} else {
				duplicateWord = true;
			}
			SpatialSearchToken parentToken = parent.tokens[i];
			if (!pa.isPoiCategory()) {
				poiCategoryOnMatchingWord |= parentToken.hasPoiCategoryKeys();
			} else {
				poiCategoryOnNumber |= parentToken.likelyPartOfBuilding() || parentToken.getMainNumber() > 0;
			}
			if (pa.atomicObject()) {
				atomObjs.put(pa.id, pa);
			}
			if (atomObjs.size() > settings.LIMIT_ATOMIC_OBJECTS) {
				return false;
			}
			// allow intersection for Buildings associated with place
			// Don't intersect <City Street> ('<Salt Lake City>') with Street ('Pennsylvania street')
//			if ((a.isCityStreetName() && pa.id != a.id) || (pa.isCityStreetName() && a.id != pa.id)) {
//				return false;
//			}
		}

		if (poiType != null && poiCategoryOnMatchingWord) {
			// don't add intersection poi type on common word (not search apple city)
			return false;
		}
		// investigate to find types
		if (poiType != null && atomObjs.size() > 0) {
			NameIndexAtom p = atomObjs.values().iterator().next();
			if (poiTypeToken.incomplete) {
				return false;
			}
			if (p.isPOI()) {
				if (p.poiTypes == null) {
					return false;
				}
				boolean match = false;
				for (int k = 0; k < p.poiTypes.size(); k++) {
					int pType = p.poiTypes.get(k);
//					if ( pType == poiType.id) { should be handled by atom associated directly
					if (ctx.poiSearch.getById(pType).isPlace()) {
						match = true;
						break;
					}
				}
				if (!match) {
					return false;
				}
			} else if (poiCategoryOnNumber) {
				return false;
			}

		}
		if (atomObjs.size() > 1) {
			Iterator<NameIndexAtom> it = atomObjs.values().iterator();
			NameIndexAtom a1 = it.next();
			NameIndexAtom a2 = it.next();
			// if one object is same as city name don't intersect with street poi...
			if (a1.sameNameAreaObj != null || a2.sameNameAreaObj != null) {
				return false;
			}
			if ((a1.isStreetBuilding() != a2.isStreetBuilding()) && !it.hasNext()) {
				typeIntersection[0] = 1;
			} else {
				typeIntersection[0] = 2;
				boolean twoStreets = a1.isStreetBuilding() && a2.isStreetBuilding();
				boolean twoPOIs = !a1.isStreetBuilding() && !a2.isStreetBuilding();
				if (!settings.SEARCH_STREET_INTERSECTIONS && twoStreets) {
					return false;
				} else if (!settings.SEARCH_POI_INTERSECTIONS && twoPOIs) {
					return false;
				}
			}
		}
		
		
		return true;
	}
	

	@Override
	public int compareTo(SpatialSearchResultsList o) {
		int s1 = tCount;
		int s2 = o.tCount;
		if (s1 != s2) {
			return -Integer.compare(s1, s2);
		}
		s1 = sumTokenAtomSize();
		s2 = o.sumTokenAtomSize();
		return Integer.compare(s1, s2);
	}

	public String toString(boolean extended) {
		List<String> words = wordTokens();
		return String.format("Results %d tokens %,d%s - %s %s", tCount, getCombinations(),
				finalResult == null ? "" : String.format(" (%,d unique)", finalResult.size()), 
				words, !extended ? "" : (" results: " + linearResults));
	}

	public List<String> wordTokens() {
		List<String> words = new ArrayList<>();
		for (SpatialSearchToken t : tokens) {
			words.add(t.originalWord);
		}
		return words;
	}
	
	

	@Override
	public String toString() {
		return toString(false);
	}

	

	
}