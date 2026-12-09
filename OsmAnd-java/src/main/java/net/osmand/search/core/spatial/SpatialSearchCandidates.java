package net.osmand.search.core.spatial;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;

import gnu.trove.list.array.TIntArrayList;
import gnu.trove.list.array.TLongArrayList;
import gnu.trove.map.hash.TIntObjectHashMap;
import net.osmand.CollatorStringMatcher;
import net.osmand.CollatorStringMatcher.StringMatcherMode;
import net.osmand.binary.BinaryIndexPart;
import net.osmand.binary.BinaryMapAddressReaderAdapter.CityBlocks;
import net.osmand.binary.BinaryMapIndexReader;
import net.osmand.binary.NameIndexReader;
import net.osmand.binary.NameIndexReader.PrefixNameValue;
import net.osmand.binary.NameTileIndexBuilder;
import net.osmand.binary.NameTileIndexReader;
import net.osmand.binary.NameTileIndexReader.BlockLists;
import net.osmand.search.core.spatial.SpatialTextSearch.SpatialSearchFileCache;
import net.osmand.util.MapUtils;
import net.osmand.util.SearchAlgorithms;

/**
 * Reads the atoms of a query with OsmAndNameTileIndex (OBF.proto): the lists of the index say which objects have the words
 * of the query, the best objects of all maps are chosen and only their atoms are read. Nothing is kept for the next search.
 * <ol>
 * <li>A, B': the words of the maps that match the tokens, the tokens found in every tile, the number of atoms;</li>
 * <li>B, only if there are more atoms than TILE_INDEX_LIMIT_ATOMS: how many atoms every {@link #score} has, so the score
 * from which the atoms fit the limit is known before any atom is read;</li>
 * <li>B, C: the atoms of the objects with that score, parsed by SpatialSearchContext as before.</li>
 * </ol>
 * The lists of a map without the index are built in the memory from the blocks of the query.
 */
class SpatialSearchCandidates {

	private static final int MAX_MASK_TOKENS = 31;
	private static final int DISTANCE_LEVELS = 64;
	private static final int SCORES = (MAX_MASK_TOKENS + 1) * (MAX_MASK_TOKENS + 1) * 2 * DISTANCE_LEVELS;

	// types of the names of an index: the forms of a token depend on the owner of the name
	private static final int[] POI_TYPES = { SpatialSearchToken.POI_TYPE };
	private static final int[] ADDRESS_TYPES = { CityBlocks.STREET_TYPE.index, CityBlocks.BOUNDARY_TYPE.index,
			CityBlocks.POSTCODES_TYPE.index, CityBlocks.CITY_TOWN_TYPE.index };

	private final SpatialSearchContext ctx;
	private final List<SpatialSearchToken> tokens;
	private final List<Index> indexes = new ArrayList<>();
	// tokens found in the tiles of all maps. The keys are NameTileIndexReader.tileKey, sorted before the scores are
	// counted: the tiles in a tile follow it
	private final TLongArrayList tileKeys = new TLongArrayList();
	private final TIntArrayList tileMasks = new TIntArrayList();
	private long[] sortedTileKeys;
	private int[] sortedTileMasks;
	private long atomsCount;
	// the first token with the same word ("q 6 q 7"): its words are found once
	private int[] sameToken;

	/** one name index of a map with the words found in it */
	private class Index {
		final BinaryMapIndexReader file;
		final NameIndexReader names;
		final int indInd;
		final String locale;
		final boolean poi;
		// section of the file, null for a map without it: the lists of the query are built then
		NameTileIndexReader lists;
		// keys of the blocks with words of the query
		final TIntObjectHashMap<String> keys = new TIntObjectHashMap<>();
		// keys of the blocks of every token read by checkBroadIncompleteWords, null if not read
		final List<List<PrefixNameValue>> tokenKeys = new ArrayList<>();
		// block << 32 | word << 1 | 1 if the token is the word, for every token
		final TLongArrayList[] words = new TLongArrayList[tokens.size()];
		final TIntArrayList[] commonWords = new TIntArrayList[tokens.size()];
		// tokens an object may take without the word in its name: a house number of a street, a ref of a poi
		int numberMask;

		Index(BinaryMapIndexReader file, NameIndexReader names, int indInd, String locale) {
			this.file = file;
			this.names = names;
			this.indInd = indInd;
			this.locale = locale;
			this.poi = names.poiRegion != null;
			for (int i = 0; i < words.length; i++) {
				words[i] = new TLongArrayList();
				commonWords[i] = new TIntArrayList();
				tokenKeys.add(null);
				SpatialSearchToken t = tokens.get(i);
				if (poi ? ctx.settings.SEARCH_POI_REF && t.likelyRef()
						: ctx.settings.SEARCH_BUILDINGS && t.likelyPartOfBuilding(locale)) {
					numberMask |= mask(i);
				}
			}
		}

		BinaryIndexPart part() {
			return poi ? names.poiRegion : names.addressRegion;
		}

		int number() {
			return (poi ? file.getPoiIndexes() : file.getAddressIndexes()).indexOf(part());
		}
	}

	SpatialSearchCandidates(SpatialSearchContext ctx) {
		this.ctx = ctx;
		this.tokens = ctx.tokens;
	}

	private static int mask(int token) {
		return 1 << Math.min(token, MAX_MASK_TOKENS - 1);
	}

	void readAtoms() throws IOException {
		ctx.sortTokensToRead(tokens);
		openIndexes();
		checkBroadIncompleteWords();
		findSameTokens();
		for (Index index : indexes) {
			if (ctx.isCancelled()) {
				return;
			}
			findWords(index);
		}
		for (int token = 0; token < tokens.size(); token++) {
			if (sameToken[token] != token) {
				ctx.typos.copyNeighbours(tokens.get(sameToken[token]), tokens.get(token));
			}
		}
		int minScore = -1;
		int[] minScoreAtoms = { 0 };
		if (atomsCount > ctx.settings.TILE_INDEX_LIMIT_ATOMS) {
			sortTiles();
			long[] scoreAtoms = new long[SCORES];
			for (Index index : indexes) {
				if (ctx.isCancelled()) {
					return;
				}
				scoreObjects(index, (object, score, atoms) -> scoreAtoms[score] += atoms);
			}
			int left = ctx.settings.TILE_INDEX_LIMIT_ATOMS;
			minScore = SCORES - 1;
			while (minScore > 0 && scoreAtoms[minScore] <= left) {
				left -= scoreAtoms[minScore--];
			}
			minScoreAtoms[0] = left;
		}
		for (Index index : indexes) {
			if (ctx.isCancelled()) {
				return;
			}
			readAtoms(index, minScore, minScoreAtoms);
			ctx.addBytesStat(index.names);
		}
	}

	private void openIndexes() throws IOException {
		int indInd = 0;
		for (int fileInd = 0; fileInd < ctx.files.size(); fileInd++) {
			SpatialSearchFileCache cache = ctx.internalFile.get(fileInd);
			BinaryMapIndexReader file = ctx.files.get(fileInd);
			List<NameTileIndexReader> sections = NameTileIndexReader.read(file);
			for (NameIndexReader names : cache.indexReaders) {
				if (ctx.isIndexSearched(names)) {
					names.clearPrefixes();
					Index index = new Index(file, names, indInd, cache.locale);
					for (NameTileIndexReader section : sections) {
						if (section.isPoi() == index.poi && section.getIndexNumber() == index.number()) {
							index.lists = section;
						}
					}
					indexes.add(index);
				}
				indInd++;
			}
		}
	}

	/** the blocks of the index with the words of a token */
	private List<PrefixNameValue> readKeys(Index index, SpatialSearchToken t) throws IOException {
		ctx.stats.sub1FileAtomsTime.start();
		NameIndexReader names = index.names.setKeysOnly(true);
		try {
			List<PrefixNameValue> keys = index.file.readFullNameIndex(
					names.setQuery(t.word, t.getPrefixMatcher(ctx.stats, index.locale)));
			return keys == null ? List.of() : keys;
		} finally {
			names.clearQuery();
			names.clearPrefixes();
			names.setKeysOnly(false);
			ctx.stats.sub1FileAtomsTime.finish();
		}
	}

	/** as SpatialSearchContext.readAndCheckBroadIncompleteWords, the sizes are read without the blocks */
	private void checkBroadIncompleteWords() throws IOException {
		for (int token = 0; token < tokens.size(); token++) {
			SpatialSearchToken t = tokens.get(token);
			if (!t.incomplete || t.isOnlyFullMatch() || ctx.settings.LIMIT_INCOMPLETE_BYTES <= 0) {
				continue;
			}
			long bytes = 0;
			for (Index index : indexes) {
				if (ctx.isCancelled() || bytes > ctx.settings.LIMIT_INCOMPLETE_BYTES) {
					break;
				}
				List<PrefixNameValue> keys = readKeys(index, t);
				index.tokenKeys.set(token, keys);
				for (PrefixNameValue key : keys) {
					bytes += index.file.readNameIndexBlockLength(key.shift);
				}
			}
			t.broad = bytes > ctx.settings.LIMIT_INCOMPLETE_BYTES;
			if (t.broad) {
				// a broad word is matched whole: its keys are other ones
				for (Index index : indexes) {
					index.tokenKeys.set(token, null);
				}
				t.localeRules.clear();
				t.noRules.fastPrefMatchCheck.clear();
			}
		}
	}

	/** tokens with the same word match the same words of the maps */
	private void findSameTokens() {
		sameToken = new int[tokens.size()];
		for (int token = 0; token < tokens.size(); token++) {
			sameToken[token] = token;
			SpatialSearchToken t = tokens.get(token);
			for (int first = 0; first < token; first++) {
				SpatialSearchToken f = tokens.get(first);
				if (f.word.equals(t.word) && f.broad == t.broad
						&& f.poiCategoryKeysToAutocomplete.equals(t.poiCategoryKeysToAutocomplete)) {
					sameToken[token] = first;
					break;
				}
			}
		}
	}

	////////////////////////////// 1. WORDS AND TILES //////////////////////////////

	private void findWords(Index index) throws IOException {
		List<List<PrefixNameValue>> keys = new ArrayList<>();
		for (int token = 0; token < tokens.size(); token++) {
			List<PrefixNameValue> read = index.tokenKeys.get(token);
			keys.add(sameToken[token] != token ? List.of() : read != null ? read : readKeys(index, tokens.get(token)));
		}
		if (index.lists == null) {
			index.lists = buildLists(index, keys);
		}
		int[] masks = new int[index.lists.getTilesCount()];
		long[] tokenAtoms = new long[tokens.size()];
		for (int token = 0; token < tokens.size(); token++) {
			if (sameToken[token] != token) {
				copyWords(index, sameToken[token], token, masks, tokenAtoms[sameToken[token]]);
				continue;
			}
			long atomsBefore = atomsCount;
			List<PrefixNameValue> tokenKeys = new ArrayList<>(keys.get(token));
			tokenKeys.sort(Comparator.comparingLong(key -> key.shift));
			// the names and the lists are far from each other in the file: each are read in their order
			List<List<String>> suffixes = new ArrayList<>(tokenKeys.size());
			for (PrefixNameValue key : tokenKeys) {
				suffixes.add(index.file.readNameIndexSuffixes(index.names, key.shift));
			}
			for (int i = 0; i < tokenKeys.size(); i++) {
				findWords(index, token, tokenKeys.get(i), suffixes.get(i), masks);
			}
			findCommonWords(index, token, masks);
			tokenAtoms[token] = atomsCount - atomsBefore;
		}
		for (int tile = 0; tile < masks.length; tile++) {
			if (masks[tile] != 0) {
				tileKeys.add(index.lists.getTileKey(tile));
				tileMasks.add(masks[tile]);
			}
		}
	}

	/** a token repeated in the query has the words, the tiles and the atoms of its first occurrence */
	private void copyWords(Index index, int from, int to, int[] tileMasks, long atoms) {
		index.words[to].addAll(index.words[from]);
		index.commonWords[to].addAll(index.commonWords[from]);
		atomsCount += atoms;
		for (int tile = 0; tile < tileMasks.length; tile++) {
			if ((tileMasks[tile] & mask(from)) != 0) {
				tileMasks[tile] |= mask(to);
			}
		}
	}

	private void findWords(Index index, int token, PrefixNameValue key, List<String> words,
			int[] tileMasks) throws IOException {
		SpatialSearchToken t = tokens.get(token);
		int block = index.lists.getBlock(key.shift);
		if (block < 0) {
			throw new IOException("No lists of '" + key.key + "' in " + index.file.getFile().getName());
		}
		words.replaceAll(suffix -> key.key + suffix);
		BlockLists lists = index.lists.readBlock(block);
		for (int word = 0; word < lists.getWordsCount(); word++) {
			int atoms = lists.getWordAtomsCount(word);
			if (atoms == 0) {
				continue;
			}
			// the last one has the names that start with no word of the block: only the atom tells
			boolean unknown = word >= words.size();
			boolean whole = !unknown && matchWord(index, t, words.get(word));
			if (!whole && !unknown && !matchWordPart(index, t, words.get(word))) {
				continue;
			}
			index.keys.put(block, key.key);
			index.words[token].add(((long) block << 32) | ((long) word << 1) | (whole ? 1 : 0));
			// an atom is copied to the tokens that may be its house number or ref
			atomsCount += (long) atoms * (1 + Integer.bitCount(index.numberMask));
			if (whole) {
				addTiles(tileMasks, lists.getWordTiles(word), token);
			}
		}
		ctx.typos.countNeighbours(t, words, lists::getWordAtomsCount);
	}

	/** the words that are not keys count for the objects found by other words ("straße" of "bach straße") */
	private void findCommonWords(Index index, int token, int[] tileMasks) throws IOException {
		SpatialSearchToken t = tokens.get(token);
		boolean beginning = t.incomplete && !t.isOnlyFullMatch();
		List<String> forms = new ArrayList<>();
		forms.add(t.wordNoDot);
		CollatorStringMatcher[] prefixMatch = t.localeRules(index.locale).prefixMatch;
		if (prefixMatch != null) {
			for (CollatorStringMatcher form : prefixMatch) {
				forms.add(SearchAlgorithms.alignChars(form.getPart()));
			}
		}
		int count = Math.min(index.lists.getCommonWordsCount(), index.names.getCommonIndexedCount());
		for (int i = 0; i < count; i++) {
			String word = index.names.getCommonIndexed(i);
			if (forms.contains(word) || (beginning && word.startsWith(t.wordNoDot))) {
				index.commonWords[token].add(i);
				addTiles(tileMasks, index.lists.readCommonWord(i).getTiles(), token);
			}
		}
	}

	private static void addTiles(int[] tileMasks, int[] tiles, int token) {
		for (int tile : tiles) {
			tileMasks[tile] |= mask(token);
		}
	}

	private NameTileIndexReader buildLists(Index index, List<List<PrefixNameValue>> keys) throws IOException {
		TreeSet<Long> blocks = new TreeSet<>();
		for (List<PrefixNameValue> tokenKeys : keys) {
			for (PrefixNameValue key : tokenKeys) {
				blocks.add(key.shift);
			}
		}
		NameTileIndexBuilder builder = new NameTileIndexBuilder(index.part(), index.number());
		for (long shift : blocks) {
			builder.addBlock(shift, index.file.readNameIndexBlock(index.names, shift));
		}
		return NameTileIndexReader.read(builder.build(), index.part());
	}

	/** the token is the word, or the word is the token and another one written together ("q" "6" - "q6") */
	private boolean matchWord(Index index, SpatialSearchToken t, String word) {
		if (word.startsWith(NameIndexReader.POI_CATEGORY_PREFIX) && !t.categoryMatchMode) {
			return t.hasPoiCategoryKeys();
		}
		for (int type : index.poi ? POI_TYPES : ADDRESS_TYPES) {
			if (t.matchName(word, null, index.locale, type)) {
				return true;
			}
		}
		String[] split = tokens.size() > 1 ? t.matchSplitName(word) : null;
		if (split != null) {
			for (SpatialSearchToken other : tokens) {
				if (other != t && other.matchName(split[1], null, index.locale, index.poi ? POI_TYPES[0] : ADDRESS_TYPES[0])) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * The token may be the word and the next words of the name ("weberstrasse" - "weber straße"), or the beginning of the
	 * word ("bach" "strasse" - "bachstraße"): only the atom tells, see SpatialSearchContext.matchName and matchPartName.
	 */
	private boolean matchWordPart(Index index, SpatialSearchToken t, String word) {
		if (tokens.size() > 1 && t.matchSplitName(word) != null) {
			return true;
		}
		if (t.categoryMatchMode || word.isEmpty()) {
			return false;
		}
		if (startsWith(t, t.wordNoDot, word)) {
			return true;
		}
		CollatorStringMatcher[] forms = t.localeRules(index.locale).prefixMatch;
		if (forms != null) {
			for (CollatorStringMatcher form : forms) {
				if (startsWith(t, form.getPart(), word)) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean startsWith(SpatialSearchToken t, String full, String word) {
		return CollatorStringMatcher.cmatches(t.getMainCollator().getCollator(), full, word,
				StringMatcherMode.CHECK_ONLY_STARTS_WITH);
	}

	////////////////////////////// 2. SCORES //////////////////////////////

	private interface AtomVisitor {
		void visit(int token, int block, int atom, int object, boolean wholeWord) throws IOException;
	}

	/** the atoms of the words of every token, block after block */
	private void forEachAtom(Index index, AtomVisitor visitor) throws IOException {
		for (int token = 0; token < tokens.size(); token++) {
			int block = -1;
			BlockLists lists = null;
			TLongArrayList words = index.words[token];
			for (int i = 0; i < words.size(); i++) {
				int wordBlock = (int) (words.get(i) >>> 32);
				if (wordBlock != block) {
					block = wordBlock;
					lists = index.lists.readBlock(block);
				}
				int word = (int) words.get(i) >>> 1;
				boolean whole = (words.get(i) & 1) != 0;
				for (int k = 0; k < lists.getWordAtomsCount(word); k++) {
					int atom = lists.getWordAtom(word, k);
					visitor.visit(token, block, atom, lists.getObject(atom), whole);
				}
			}
		}
	}

	private interface ObjectVisitor {
		/** @param atoms number of atoms the tokens get from the object */
		void visit(int object, int score, int atoms);
	}

	/** the objects with atoms for the tokens in the order of their numbers */
	private void scoreObjects(Index index, ObjectVisitor visitor) throws IOException {
		NameTileIndexReader lists = index.lists;
		// tokens an object has in its name
		int[] masks = new int[lists.getObjectsCount()];
		BitSet found = new BitSet();
		forEachAtom(index, (token, block, atom, object, whole) -> {
			masks[object] |= whole ? mask(token) : 0;
			found.set(object);
		});
		for (int token = 0; token < tokens.size(); token++) {
			for (int i = 0; i < index.commonWords[token].size(); i++) {
				for (int object : lists.readCommonWord(index.commonWords[token].get(i)).getObjects()) {
					masks[object] |= mask(token);
				}
			}
		}
		boolean basemap = index.poi && index.names.poiRegion.isBasemap();
		int firstObject = 0;
		for (int tile = 0; tile < lists.getTilesCount(); tile++) {
			int end = firstObject + lists.getTileObjectsCount(tile);
			int object = found.nextSetBit(firstObject);
			firstObject = end;
			if (object < 0) {
				break;
			} else if (object >= end) {
				continue;
			}
			long key = lists.getTileKey(tile);
			int near = nearMask(key);
			int distance = distanceLevel(key);
			boolean large = NameTileIndexReader.tileKeyZoom(key) < lists.getTileZoom();
			for (; object >= 0 && object < end; object = found.nextSetBit(object + 1)) {
				int own = masks[object] | index.numberMask;
				if (masks[object] != 0) {
					visitor.visit(object, score(Integer.bitCount(own | near), Integer.bitCount(own),
							large || basemap || lists.isRated(object), distance), Integer.bitCount(own));
				} else {
					// only a part of the word: most of the atoms give nothing
					visitor.visit(object, distanceScore(distance), Integer.bitCount(own) + 1);
				}
			}
		}
	}

	/**
	 * Weak objects have a small score: first the tokens found in the object and around it, as a result may be a street of
	 * a city, then the tokens of the object itself, then known places, then the distance to the search location.
	 */
	private static int score(int nearTokens, int ownTokens, boolean known, int distance) {
		return ((nearTokens * (MAX_MASK_TOKENS + 1) + ownTokens) * 2 + (known ? 1 : 0)) * DISTANCE_LEVELS
				+ distanceScore(distance);
	}

	private void sortTiles() {
		int bits = 32 - Integer.numberOfLeadingZeros(tileKeys.size());
		long[] order = new long[tileKeys.size()];
		for (int i = 0; i < order.length; i++) {
			order[i] = (tileKeys.get(i) << bits) | i;
		}
		Arrays.sort(order);
		sortedTileKeys = new long[order.length];
		sortedTileMasks = new int[order.length];
		for (int i = 0; i < order.length; i++) {
			sortedTileKeys[i] = order[i] >>> bits;
			sortedTileMasks[i] = tileMasks.get((int) (order[i] & ((1L << bits) - 1)));
		}
	}

	private int firstTile(long key) {
		int i = Arrays.binarySearch(sortedTileKeys, key);
		while (i > 0 && sortedTileKeys[i - 1] == key) {
			i--; // the tile of another map
		}
		return i >= 0 ? i : -i - 1;
	}

	private static int distanceScore(int distance) {
		return DISTANCE_LEVELS - 1 - distance;
	}

	/** tokens of the objects in the tile, in the tiles in it and of the objects that are larger than the tile */
	private int nearMask(long key) {
		int zoom = NameTileIndexReader.tileKeyZoom(key);
		long end = (NameTileIndexReader.tileKeyMorton16(key) >>> (2 * (16 - zoom))) + 1;
		int res = 0;
		for (int i = firstTile(key); i < sortedTileKeys.length
				&& NameTileIndexReader.tileKeyMorton16(sortedTileKeys[i]) >>> (2 * (16 - zoom)) < end; i++) {
			res |= sortedTileMasks[i];
		}
		for (int z = zoom - 1; z >= 0; z--) {
			long parent = NameTileIndexReader.tileKeyParent(key, z);
			for (int i = firstTile(parent); i < sortedTileKeys.length && sortedTileKeys[i] == parent; i++) {
				res |= sortedTileMasks[i];
			}
		}
		return res;
	}

	/** 0 - the location is in the tile, then 4 levels for every doubling of the distance in km */
	private int distanceLevel(long key) {
		if (ctx.location == null) {
			return 0;
		}
		int zoom = NameTileIndexReader.tileKeyZoom(key);
		long morton = NameTileIndexReader.tileKeyMorton16(key) >>> (2 * (16 - zoom));
		double x = MapUtils.deinterleaveX(morton), y = MapUtils.deinterleaveY(morton);
		double lat = ctx.location.getLatitude(), lon = ctx.location.getLongitude();
		double nearX = Math.max(x, Math.min(x + 1, MapUtils.getTileNumberX(zoom, lon)));
		double nearY = Math.max(y, Math.min(y + 1, MapUtils.getTileNumberY(zoom, lat)));
		double km = MapUtils.getDistance(lat, lon, MapUtils.getLatitudeFromTile(zoom, nearY),
				MapUtils.getLongitudeFromTile(zoom, nearX)) / 1000;
		return Math.min(DISTANCE_LEVELS - 1, (int) (4 * Math.log(1 + km) / Math.log(2)));
	}

	////////////////////////////// 3. ATOMS //////////////////////////////

	/**
	 * @param minScore      -1 to read all atoms
	 * @param minScoreAtoms how many atoms with the minimal score are still read
	 */
	private void readAtoms(Index index, int minScore, int[] minScoreAtoms) throws IOException {
		BitSet chosen = minScore < 0 ? null : new BitSet();
		if (chosen != null) {
			scoreObjects(index, (object, score, count) -> {
				if (score == minScore) {
					minScoreAtoms[0] -= count;
				}
				if (score > minScore || (score == minScore && minScoreAtoms[0] >= 0)) {
					chosen.set(object);
				}
			});
		}
		BitSet atoms = new BitSet();
		int[] last = { -1, -1 }; // token, block
		forEachAtom(index, (token, block, atom, object, whole) -> {
			if (token != last[0] || block != last[1]) {
				parseAtoms(index, last[0], last[1], atoms);
				atoms.clear();
				last[0] = token;
				last[1] = block;
			}
			if (chosen == null || chosen.get(object)) {
				atoms.set(atom);
			}
		});
		parseAtoms(index, last[0], last[1], atoms);
	}

	private void parseAtoms(Index index, int token, int block, BitSet atoms) throws IOException {
		if (atoms.isEmpty() || ctx.isCancelled()) {
			return;
		}
		ctx.stats.sub1FileAtomsTime.start();
		PrefixNameValue data = index.file.readNameIndexBlock(index.names, index.keys.get(block),
				index.lists.getBlockShift(block), atoms);
		ctx.stats.sub1FileAtomsTime.finish();
		ctx.parseAtomSuffixes(tokens.get(token), index.indInd, index.names, data, tokens, index.locale);
	}
}
