package net.osmand.search.core.spatial;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import gnu.trove.list.array.TLongArrayList;
import net.osmand.CollatorStringMatcher;
import net.osmand.CollatorStringMatcher.StringMatcherMode;
import net.osmand.binary.BinaryMapAddressReaderAdapter.CityBlocks;
import net.osmand.binary.BinaryMapIndexReader;
import net.osmand.binary.NameIndexReader;
import net.osmand.binary.NameIndexReader.PrefixNameValue;
import net.osmand.binary.NameIndexReader.ValueFreq;
import net.osmand.binary.NameIndexTile;
import net.osmand.util.MapUtils;
import net.osmand.util.SearchAlgorithms;

class SpatialTileAtoms {

	private static final int ATOM_BYTES = 34;
	private static final int MAX_TOKENS = 31;
	private static final int DISTANCE_LEVELS = 64;
	private static final int[] ADDRESS_TYPES = { CityBlocks.STREET_TYPE.index, CityBlocks.BOUNDARY_TYPE.index,
			CityBlocks.POSTCODES_TYPE.index, CityBlocks.CITY_TOWN_TYPE.index };
	private static final int[] POI_TYPES = { SpatialSearchToken.POI_TYPE };

	private final SpatialSearchContext ctx;
	private final List<Block> blocks = new ArrayList<>();
	private final Map<NameIndexTile, Integer> tileTokens = new HashMap<>();
	private final Map<NameIndexTile, Integer> innerTokens = new HashMap<>();
	private int everywhereTokens;
	private int houseTokens;

	private record Block(BinaryMapIndexReader file, NameIndexReader names, int indInd, String locale, String key, long shift,
			int[] wordTokens, int[] wholeWordTokens, TLongArrayList tiles) {

		int tokens(int i) {
			return wordTokens[(int) tiles.get(i + 3)];
		}

		NameIndexTile tile(int i) {
			return new NameIndexTile(tiles.get(i + 2));
		}

		int wholeTokens(int i) {
			return wholeWordTokens[(int) tiles.get(i + 3)];
		}

		long atoms(int i) {
			return Math.max(1, (tiles.get(i + 1) - tiles.get(i)) / ATOM_BYTES) * Integer.bitCount(tokens(i));
		}
	}

	SpatialTileAtoms(SpatialSearchContext ctx) {
		this.ctx = ctx;
	}

	boolean readAtoms() throws IOException {
		if (ctx.settings.LIMIT_READ_ATOMS <= 0 || ctx.settings.SEARCH_POI_BY_CATEGORY_ONLY || ctx.tokens.size() > MAX_TOKENS) {
			return false;
		}
		ctx.sortTokensToRead();
		for (int token = 0; token < ctx.tokens.size(); token++) {
			houseTokens |= ctx.settings.SEARCH_BUILDINGS && ctx.tokens.get(token).likelyPartOfBuilding() ? 1 << token : 0;
		}
		List<Block> keys = new ArrayList<>();
		if (findKeys(keys) / ATOM_BYTES <= ctx.settings.LIMIT_READ_ATOMS) {
			return false;
		}
		for (Block block : keys) {
			if (ctx.isCancelled()) {
				return true;
			}
			block.names.clearPrefixes();
			readTiles(block);
		}
		int minScore = findMinScore();
		for (int from = 0, to; from < blocks.size(); from = to) {
			to = from + 1;
			while (to < blocks.size() && blocks.get(to).indInd == blocks.get(from).indInd) {
				to++;
			}
			for (int token = 0; token < ctx.tokens.size(); token++) {
				for (int i = from; i < to && !ctx.isCancelled(); i++) {
					readAtoms(blocks.get(i), token, minScore);
				}
			}
		}
		blocks.stream().map(Block::names).distinct().forEach(ctx::addBytesStat);
		return true;
	}

	private long findKeys(List<Block> res) throws IOException {
		long bytes = 0;
		int indInd = 0;
		for (int i = 0; i < ctx.files.size(); i++) {
			BinaryMapIndexReader file = ctx.files.get(i);
			String locale = ctx.internalFile.get(i).locale;
			for (NameIndexReader names : ctx.internalFile.get(i).indexReaders) {
				Map<Long, PrefixNameValue> keys = new TreeMap<>();
				Map<Long, Integer> keyTokens = new HashMap<>();
				for (int token = 0; token < ctx.tokens.size() && ctx.isIndexSearched(names); token++) {
					SpatialSearchToken t = ctx.tokens.get(token);
					for (PrefixNameValue key : readKeys(file, names, t, locale)) {
						keys.put(key.shift, key);
						keyTokens.merge(key.shift, 1 << token, (a, b) -> a | b);
						bytes += file.readNameIndexBlockLength(key.shift);
					}
					ValueFreq common = names.getCommonWordsStats() == null ? null : names.getCommonWordsStats().get(t.wordNoDot);
					if (common != null && common.freq > common.extra) {
						everywhereTokens |= 1 << token;
					}
				}
				for (PrefixNameValue key : keys.values()) {
					res.add(new Block(file, names, indInd, locale, key.key, key.shift, new int[] { keyTokens.get(key.shift) }, null, null));
				}
				indInd++;
			}
		}
		return bytes;
	}

	private List<PrefixNameValue> readKeys(BinaryMapIndexReader file, NameIndexReader names, SpatialSearchToken t,
			String locale) throws IOException {
		String query = t.broad ? t.word + " " : t.word;
		List<PrefixNameValue> keys = names.getMatchedPrefixes(query);
		if (keys == null) {
			names.setKeysOnly(true);
			try {
				keys = file.readFullNameIndex(names.setQuery(query, t.getPrefixMatcher(ctx.stats, locale)));
			} finally {
				names.setKeysOnly(false);
				names.forgetMatchedKeys(query);
			}
		}
		return keys == null ? List.of() : keys;
	}

	private void readTiles(Block b) throws IOException {
		PrefixNameValue header = b.file.readNameIndexAtoms(b.names, b.key, b.shift, new TLongArrayList());
		List<String> suffixes = header.getAddr() != null ? header.getAddr().getSuffixesDictionaryList()
				: header.getPoi().getSuffixesDictionaryList();
		int[] wordTokens = new int[suffixes.size() + 1];
		wordTokens[suffixes.size()] = b.wordTokens[0];
		int[] wholeWordTokens = wordTokens.clone();
		String suffix = null;
		for (int word = 0; word < suffixes.size(); word++) {
			suffix = SearchAlgorithms.nameIndexDecodeDictionarySuffix(suffix, suffixes.get(word));
			for (int token = 0; token < ctx.tokens.size(); token++) {
				if ((b.wordTokens[0] & 1 << token) == 0) {
					continue;
				}
				if (matchWord(b, ctx.tokens.get(token), b.key + suffix)) {
					wordTokens[word] |= 1 << token;
					wholeWordTokens[word] |= 1 << token;
				} else if (matchWordPart(b, ctx.tokens.get(token), b.key + suffix)) {
					wordTokens[word] |= 1 << token;
				}
			}
		}
		TLongArrayList tiles = b.file.readNameIndexTiles(b.names, b.shift, wordTokens);
		Block block = new Block(b.file, b.names, b.indInd, b.locale, b.key, b.shift, wordTokens, wholeWordTokens, tiles);
		blocks.add(block);
		for (int i = 0; i < tiles.size(); i += 4) {
			addTile(block.tile(i), block.wholeTokens(i));
		}
	}

	private boolean matchWord(Block b, SpatialSearchToken t, String word) {
		if (word.startsWith(NameIndexReader.POI_CATEGORY_PREFIX) && !t.categoryMatchMode) {
			return t.hasPoiCategoryKeys();
		}
		for (int type : b.names.poiRegion != null ? POI_TYPES : ADDRESS_TYPES) {
			if (t.matchName(word, null, b.locale, type)) {
				return true;
			}
		}
		return false;
	}

	private boolean matchWordPart(Block b, SpatialSearchToken t, String word) {
		if (t.categoryMatchMode || word.startsWith(NameIndexReader.POI_CATEGORY_PREFIX)) {
			return false;
		}
		if ((ctx.tokens.size() > 1 && t.matchSplitName(word) != null) || startsWith(t, t.wordNoDot, word)) {
			return true;
		}
		CollatorStringMatcher[] forms = t.localeRules(b.locale).prefixMatch;
		for (int i = 0; forms != null && i < forms.length; i++) {
			if (startsWith(t, forms[i].getPart(), word)) {
				return true;
			}
		}
		return false;
	}

	private boolean startsWith(SpatialSearchToken t, String name, String word) {
		return CollatorStringMatcher.cmatches(t.getMainCollator().getCollator(), name, word,
				StringMatcherMode.CHECK_ONLY_STARTS_WITH);
	}

	private void addTile(NameIndexTile tile, int tokens) {
		tileTokens.merge(tile, tokens, (a, b) -> a | b);
		for (int zoom = tile.zoom(); zoom >= 0; zoom--) {
			innerTokens.merge(tile.parent(zoom), tokens, (a, b) -> a | b);
		}
	}

	private int findMinScore() {
		long[] atoms = new long[(MAX_TOKENS + 1) * (MAX_TOKENS + 1) * 2 * DISTANCE_LEVELS];
		for (Block b : blocks) {
			for (int i = 0; i < b.tiles.size(); i += 4) {
				atoms[score(b, i)] += b.atoms(i);
			}
		}
		int score = atoms.length - 1;
		long left = ctx.settings.LIMIT_READ_ATOMS - atoms[score];
		while (score > 0 && left >= atoms[score - 1]) {
			left -= atoms[--score];
		}
		return score;
	}

	private int score(Block b, int i) {
		NameIndexTile tile = b.tile(i);
		int distanceScore = DISTANCE_LEVELS - 1 - distanceLevel(tile);
		if (b.wholeTokens(i) == 0) {
			return distanceScore;
		}
		int own = b.wholeTokens(i) | (b.names.poiRegion == null ? houseTokens : 0);
		int near = own | innerTokens.get(tile) | everywhereTokens;
		for (int zoom = tile.zoom() - 1; zoom >= 0; zoom--) {
			near |= tileTokens.getOrDefault(tile.parent(zoom), 0);
		}
		int large = tile.zoom() < NameIndexTile.ZOOM ? 1 : 0;
		return ((Integer.bitCount(near) * (MAX_TOKENS + 1) + Integer.bitCount(own)) * 2 + large) * DISTANCE_LEVELS + distanceScore;
	}

	private int distanceLevel(NameIndexTile tile) {
		if (ctx.location == null) {
			return 0;
		}
		int zoom = tile.zoom();
		double lat = ctx.location.getLatitude(), lon = ctx.location.getLongitude();
		long x = MapUtils.deinterleaveX(tile.morton()), y = MapUtils.deinterleaveY(tile.morton());
		double nearX = Math.max(x, Math.min(x + 1, MapUtils.getTileNumberX(zoom, lon)));
		double nearY = Math.max(y, Math.min(y + 1, MapUtils.getTileNumberY(zoom, lat)));
		double km = MapUtils.getDistance(lat, lon, MapUtils.getLatitudeFromTile(zoom, nearY),
				MapUtils.getLongitudeFromTile(zoom, nearX)) / 1000;
		return Math.min(DISTANCE_LEVELS - 1, (int) (4 * Math.log(1 + km) / Math.log(2)));
	}

	private void readAtoms(Block b, int token, int minScore) throws IOException {
		TLongArrayList ranges = new TLongArrayList();
		for (int i = 0; i < b.tiles.size(); i += 4) {
			if ((b.tokens(i) & 1 << token) != 0 && score(b, i) >= minScore) {
				ranges.add(b.tiles.get(i));
				ranges.add(b.tiles.get(i + 1));
			}
		}
		if (!ranges.isEmpty()) {
			PrefixNameValue data = b.file.readNameIndexAtoms(b.names, b.key, b.shift, ranges);
			ctx.parseAtomSuffixes(ctx.tokens.get(token), b.indInd, b.names, data, ctx.tokens, b.locale);
		}
	}
}
