package net.osmand.search.core.spatial;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

import gnu.trove.list.array.TIntArrayList;
import net.osmand.search.core.spatial.SpatialSearchToken.NameIndexAtom;

/**
 * Finds objects that are in one place and together have the words of the query. An address of 20 words is found by
 * hundreds of sets of words ("calle san juan", "san juan de la palma", "sevilla"...), and there are millions of ways to
 * combine them, but very few of the combinations are in one place. So the bit map of tiles of every set of words is kept
 * and a combination exists only while its bit map is not empty:
 * <ol>
 * <li>tiles: the bit map of every set of words, all words of every tile;</li>
 * <li>combinations of sets: the next one has the first word that is not covered yet, the bit maps are intersected, a tile
 * stays only if it has the rest of the words;</li>
 * <li>objects: only the sets of the complete combinations are joined, only in their tiles.</li>
 * </ol>
 */
class SpatialTileCover {

	private static final int TILE_ZOOM = 14;
	// an object with more tiles is checked against the tiles of the other objects
	private static final int MAX_OBJECT_TILES = 256;
	private static final int MAX_OBJECTS = 8;
	private static final int LIMIT_COMBINATIONS = 200_000;
	private static final int LIMIT_RESULTS = 10_000;

	// the words with a weight: the others are not looked for, but stay in the objects
	private final int allWords;
	private final int[] weights;
	private final int areaWords;
	private final boolean countRefs;
	private final BooleanSupplier cancelled;
	// sets of words: mask of SpatialPipelineObjectRes, its words, its objects and their tiles
	private final long[] masks;
	private final int[] maskWords;
	private final List<List<SpatialPipelineObjectRes>> maskObjects = new ArrayList<>();
	private final BitSet[] maskTiles;
	// tile x, y of every bit and the words of the objects in it
	private final Map<Long, Integer> tileIds = new HashMap<>();
	private final TIntArrayList tileX = new TIntArrayList();
	private final TIntArrayList tileY = new TIntArrayList();
	private final int[] tileWords;
	private int combinationsCount;

	/** sets of words with a common place; missing - the words nobody has to cover */
	private static class Combination {
		final long mask;
		final int words;
		final int missing;
		final BitSet tiles;
		// how it was made: the combination before and the set added to it
		final List<Combination> before = new ArrayList<>(1);
		final TIntArrayList added = new TIntArrayList(1);
		List<SpatialPipelineObjectRes> objects;

		Combination(long mask, int words, int missing, BitSet tiles) {
			this.mask = mask;
			this.words = words;
			this.missing = missing;
			this.tiles = tiles;
		}
	}

	private record CombinationKey(long mask, int words, int missing) {
	}

	/**
	 * @param weights of the words, 0 - the word is not looked for
	 * @param areaWords bits of the words that only an area covers, and only next to one fully named street or POI
	 * @param countRefs a word covered only as a possible house number or a ref is covered
	 */
	SpatialTileCover(Collection<SpatialPipelineObjectRes> objects, int[] weights, int areaWords,
			boolean countRefs, BooleanSupplier cancelled) {
		int all = 0;
		for (int i = 0; i < weights.length; i++) {
			all |= weights[i] > 0 ? 1 << i : 0;
		}
		this.weights = weights;
		this.areaWords = areaWords;
		this.countRefs = countRefs;
		this.allWords = all;
		this.cancelled = cancelled;
		Map<Long, List<SpatialPipelineObjectRes>> byMask = new LinkedHashMap<>();
		for (SpatialPipelineObjectRes o : objects) {
			byMask.computeIfAbsent(o.mainMask, k -> new ArrayList<>()).add(o);
		}
		masks = new long[byMask.size()];
		maskWords = new int[masks.length];
		maskTiles = new BitSet[masks.length];
		createTiles(objects);
		tileWords = new int[tileX.size()];
		int i = 0;
		for (Map.Entry<Long, List<SpatialPipelineObjectRes>> e : byMask.entrySet()) {
			BitSet tiles = new BitSet(tileX.size());
			for (SpatialPipelineObjectRes o : e.getValue()) {
				addTiles(o.bbox, tiles);
			}
			boolean area = (e.getKey() & 3) == 0; // no atomic object
			int words = words(e.getKey()) & (area ? -1 : ~areaWords);
			tiles.stream().forEach(tile -> tileWords[tile] |= words);
			masks[i] = e.getKey();
			maskWords[i] = words;
			maskTiles[i++] = tiles;
			maskObjects.add(e.getValue());
		}
	}

	private int words(long mask) {
		int words = 0;
		for (int i = 0; i < SpatialPipelineObjectRes.MAX_SUPPORTED_TOKENS; i++) {
			long state = SpatialPipelineObjectRes.getTokenState(mask, i);
			if (state == SpatialPipelineObjectRes.STATE_EXACT_MATCH || countRefs && state == SpatialPipelineObjectRes.STATE_REF) {
				words |= 1 << i;
			}
		}
		return words & allWords;
	}

	/** the words that are covered only as a house number or a ref */
	private int refWords(long mask) {
		int words = 0;
		for (int i = 0; i < SpatialPipelineObjectRes.MAX_SUPPORTED_TOKENS; i++) {
			if (SpatialPipelineObjectRes.getTokenState(mask, i) == SpatialPipelineObjectRes.STATE_REF) {
				words |= 1 << i;
			}
		}
		return words & allWords;
	}

	private int weight(int words) {
		int weight = 0;
		for (; words != 0; words &= words - 1) {
			weight += weights[Integer.numberOfTrailingZeros(words)];
		}
		return weight;
	}

	/** the words of the best tile: no combination has more */
	int getMaxWords() {
		int max = 0;
		for (int words : tileWords) {
			max = Math.max(max, Integer.bitCount(words));
		}
		return max;
	}

	int getCombinationsCount() {
		return combinationsCount;
	}

	////////////////////////////// 1. TILES //////////////////////////////

	private static int tile(int coord31) {
		return coord31 >> (31 - TILE_ZOOM);
	}

	private static boolean isLarge(int[] bbox) {
		return (tile(bbox[2]) - tile(bbox[0]) + 1L) * (tile(bbox[3]) - tile(bbox[1]) + 1L) > MAX_OBJECT_TILES;
	}

	private void createTiles(Collection<SpatialPipelineObjectRes> objects) {
		Map<List<Integer>, int[]> large = new HashMap<>();
		for (SpatialPipelineObjectRes o : objects) {
			if (isLarge(o.bbox)) {
				large.put(List.of(o.bbox[0], o.bbox[1], o.bbox[2], o.bbox[3]), o.bbox);
				continue;
			}
			for (int x = tile(o.bbox[0]); x <= tile(o.bbox[2]); x++) {
				for (int y = tile(o.bbox[1]); y <= tile(o.bbox[3]); y++) {
					createTile(x, y);
				}
			}
		}
		// the top left corner of any intersection of large objects is the one of two of them
		for (int[] a : large.values()) {
			for (int[] b : large.values()) {
				if (intersects(a, b)) {
					createTile(tile(Math.max(a[0], b[0])), tile(Math.max(a[1], b[1])));
				}
			}
		}
	}

	private void createTile(int x, int y) {
		long key = ((long) x << 32) | y;
		if (!tileIds.containsKey(key)) {
			tileIds.put(key, tileX.size());
			tileX.add(x);
			tileY.add(y);
		}
	}

	private void addTiles(int[] bbox, BitSet tiles) {
		int left = tile(bbox[0]), top = tile(bbox[1]), right = tile(bbox[2]), bottom = tile(bbox[3]);
		if (isLarge(bbox)) {
			for (int i = 0; i < tileX.size(); i++) {
				int x = tileX.get(i), y = tileY.get(i);
				if (x >= left && x <= right && y >= top && y <= bottom) {
					tiles.set(i);
				}
			}
			return;
		}
		for (int x = left; x <= right; x++) {
			for (int y = top; y <= bottom; y++) {
				Integer tile = tileIds.get(((long) x << 32) | y);
				if (tile != null) {
					tiles.set(tile);
				}
			}
		}
	}

	////////////////////////////// 2. COMBINATIONS OF SETS OF WORDS //////////////////////////////

	/** combinations without words of missingWeight, the number of objects grows by one with every step */
	class Search {
		private final int missingWeight;
		private List<Combination> current;
		private int objectsCount;

		Search(int missingWeight) {
			this.missingWeight = missingWeight;
			BitSet tiles = new BitSet(tileWords.length);
			tiles.set(0, tileWords.length);
			removeTilesWithoutWords(tiles, 0, missingWeight);
			current = List.of(new Combination(0, 0, 0, tiles));
		}

		boolean hasNext() {
			return !current.isEmpty() && objectsCount < MAX_OBJECTS && !cancelled.getAsBoolean();
		}

		/** @return the objects together have the words */
		List<SpatialPipelineObjectRes> next() {
			Map<CombinationKey, Combination> next = new LinkedHashMap<>();
			for (Combination c : current) {
				if (cancelled.getAsBoolean() || next.size() > LIMIT_COMBINATIONS) {
					break;
				}
				extend(c, next);
			}
			objectsCount++;
			combinationsCount += next.size();
			List<Combination> complete = new ArrayList<>();
			current = new ArrayList<>();
			for (Combination c : next.values()) {
				int missing = weight(allWords & ~c.words);
				if (missing == missingWeight) {
					complete.add(c);
				}
				if (missing > missingWeight || refWords(c.mask) != 0) {
					current.add(c);
				}
			}
			return joinObjects(complete);
		}

		private void extend(Combination c, Map<CombinationKey, Combination> next) {
			int missing = c.missing;
			// the first word that is not covered: one of the next objects has it or it is missing
			for (int rest = allWords & ~c.words & ~missing; rest != 0; rest &= rest - 1) {
				int word = Integer.lowestOneBit(rest);
				for (int i = 0; i < masks.length; i++) {
					if ((maskWords[i] & word) != 0 && (maskWords[i] & missing) == 0
							&& (c.mask == 0 || SpatialPipelineObjectRes.allowed(c.mask, masks[i]))
							&& c.tiles.intersects(maskTiles[i])) {
						add(c, i, missing, next);
					}
				}
				missing |= word;
				if (weight(missing) > missingWeight) {
					break;
				}
			}
			if ((allWords & ~c.words & ~c.missing) == 0) {
				// all words are covered, but a word that may be a house number may be a name too
				int refs = refWords(c.mask);
				for (int i = 0; i < masks.length; i++) {
					if ((maskWords[i] & ~refWords(masks[i]) & refs) != 0 && (maskWords[i] & c.missing) == 0
							&& SpatialPipelineObjectRes.allowed(c.mask, masks[i]) && c.tiles.intersects(maskTiles[i])) {
						add(c, i, c.missing, next);
					}
				}
			}
		}

		private void add(Combination c, int set, int missing, Map<CombinationKey, Combination> next) {
			BitSet tiles = (BitSet) c.tiles.clone();
			tiles.and(maskTiles[set]);
			removeTilesWithoutWords(tiles, c.words | maskWords[set] | missing, missingWeight - weight(missing));
			if (tiles.isEmpty()) {
				return;
			}
			long mask = c.mask == 0 ? masks[set] : SpatialPipelineObjectRes.combine2BitMasks(c.mask, masks[set]);
			int words = c.words | maskWords[set];
			if ((mask & 3) == 1 && (words & areaWords) != 0) {
				return; // a repeat is the town of one street: "sevilla" of a POI, a street and "sevilla" are not one address
			}
			CombinationKey key = new CombinationKey(mask, words, missing);
			Combination res = next.get(key);
			if (res == null) {
				res = new Combination(mask, words, missing, tiles);
				next.put(key, res);
			} else {
				res.tiles.or(tiles);
			}
			res.before.add(c);
			res.added.add(set);
		}
	}

	private void removeTilesWithoutWords(BitSet tiles, int words, int missingWeight) {
		for (int i = tiles.nextSetBit(0); i >= 0; i = tiles.nextSetBit(i + 1)) {
			if (weight(allWords & ~(tileWords[i] | words)) > missingWeight) {
				tiles.clear(i);
			}
		}
	}

	////////////////////////////// 3. OBJECTS //////////////////////////////

	private List<SpatialPipelineObjectRes> joinObjects(List<Combination> complete) {
		if (complete.isEmpty()) {
			return Collections.emptyList();
		}
		BitSet tiles = new BitSet();
		for (Combination c : complete) {
			tiles.or(c.tiles);
		}
		List<SpatialPipelineObjectRes> res = new ArrayList<>();
		List<Combination> joined = new ArrayList<>();
		for (Combination c : complete) {
			res.addAll(joinObjects(c, tiles, joined));
		}
		for (Combination c : joined) {
			c.objects = null; // the next step has other tiles
		}
		return res;
	}

	private List<SpatialPipelineObjectRes> joinObjects(Combination c, BitSet tiles, List<Combination> joined) {
		if (c.objects != null) {
			return c.objects;
		}
		c.objects = new ArrayList<>();
		joined.add(c);
		for (int i = 0; i < c.before.size() && !cancelled.getAsBoolean(); i++) {
			Combination before = c.before.get(i);
			int set = c.added.get(i);
			BitSet common = (BitSet) maskTiles[set].clone();
			common.and(tiles);
			common.and(before.tiles);
			if (before.mask == 0) {
				for (SpatialPipelineObjectRes o : maskObjects.get(set)) {
					if (isIn(o.bbox, common)) {
						c.objects.add(o);
					}
				}
			} else {
				join(joinObjects(before, tiles, joined), maskObjects.get(set), common, c.objects);
			}
		}
		if (c.before.size() > 1) {
			removeSameObjects(c.objects);
		}
		return c.objects;
	}

	/** two objects that both may have the house number "155" are joined in both orders: the refs are swapped */
	private static void removeSameObjects(List<SpatialPipelineObjectRes> objects) {
		Set<List<Object>> unique = new HashSet<>();
		objects.removeIf(o -> {
			Set<List<NameIndexAtom>> refs = new HashSet<>();
			refs.add(o.refs1 == null ? null : Arrays.asList(o.refs1));
			refs.add(o.refs2 == null ? null : Arrays.asList(o.refs2));
			return !unique.add(List.of(Arrays.asList(o.atoms), refs));
		});
	}

	private boolean isIn(int[] bbox, BitSet tiles) {
		BitSet objectTiles = new BitSet();
		addTiles(bbox, objectTiles);
		return objectTiles.intersects(tiles);
	}

	private void join(List<SpatialPipelineObjectRes> first, List<SpatialPipelineObjectRes> second, BitSet tiles,
			List<SpatialPipelineObjectRes> res) {
		Map<Integer, List<SpatialPipelineObjectRes>> secondByTile = new HashMap<>();
		for (SpatialPipelineObjectRes o : second) {
			BitSet objectTiles = new BitSet();
			addTiles(o.bbox, objectTiles);
			objectTiles.and(tiles);
			objectTiles.stream().forEach(t -> secondByTile.computeIfAbsent(t, k -> new ArrayList<>()).add(o));
		}
		for (SpatialPipelineObjectRes a : first) {
			BitSet objectTiles = new BitSet();
			addTiles(a.bbox, objectTiles);
			objectTiles.and(tiles);
			Set<SpatialPipelineObjectRes> checked = Collections.newSetFromMap(new IdentityHashMap<>());
			for (int t = objectTiles.nextSetBit(0); t >= 0; t = objectTiles.nextSetBit(t + 1)) {
				for (SpatialPipelineObjectRes b : secondByTile.getOrDefault(t, List.of())) {
					if (res.size() >= LIMIT_RESULTS) {
						return;
					}
					if (checked.add(b) && intersects(a.bbox, b.bbox) && SpatialPipelineObjectRes.allowed(a.mainMask, b.mainMask)
							&& SpatialPipelineObjectRes.extraCheck(a, b)) {
						res.add(new SpatialPipelineObjectRes(
								SpatialPipelineObjectRes.combine2BitMasks(a.mainMask, b.mainMask), a, b));
					}
				}
			}
		}
	}

	private static boolean intersects(int[] a, int[] b) {
		return a[0] <= b[2] && a[2] >= b[0] && a[1] <= b[3] && a[3] >= b[1];
	}

	@Override
	public String toString() {
		return String.format("%,d sets of words, %,d tiles, best tile %d words of %d", masks.length, tileX.size(),
				getMaxWords(), Integer.bitCount(allWords));
	}
}
