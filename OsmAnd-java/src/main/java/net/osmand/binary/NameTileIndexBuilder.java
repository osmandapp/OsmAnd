package net.osmand.binary;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.WireFormat;

import gnu.trove.list.array.TIntArrayList;
import gnu.trove.list.array.TLongArrayList;
import net.osmand.binary.BinaryMapPoiReaderAdapter.PoiRegion;
import net.osmand.binary.OsmandOdb.AddressNameIndexDataAtom;
import net.osmand.binary.OsmandOdb.OsmAndAddressNameIndexData.AddressNameIndexData;
import net.osmand.binary.OsmandOdb.OsmAndPoiNameIndex.OsmAndPoiNameIndexData;
import net.osmand.binary.OsmandOdb.OsmAndPoiNameIndexDataAtom;
import net.osmand.util.MapUtils;
import net.osmand.util.SearchAlgorithms;

/**
 * Builds OsmAndNameTileIndex (OBF.proto) from blocks of a name index: from all blocks for the file, or from the blocks of
 * a query in the memory for a map without the section.
 */
public class NameTileIndexBuilder {

	static final int TILE_ZOOM = 12;

	private final BinaryIndexPart index;
	private final boolean poi;
	private final int indexNumber;

	// atoms of all blocks: the object is the same if the key is, the native tile (zoom <= 16) << 1 | has elo rating
	private final TLongArrayList objectKeys = new TLongArrayList();
	private final TLongArrayList objectTiles = new TLongArrayList();

	private final List<Block> blocks = new ArrayList<>();
	// common word << 32 | atom of all blocks
	private final TLongArrayList commonWords = new TLongArrayList();
	private int commonWordsCount;

	// the first atom among the atoms of all blocks, number of atoms of a word, the atoms of the first word, of the second...
	private record Block(long shift, int firstAtom, int atomsCount, int[] wordSizes, int[] wordAtoms) {
	}

	/** @param indexNumber of the index among the address or among the poi indexes of the file */
	public NameTileIndexBuilder(BinaryIndexPart index, int indexNumber) {
		this.index = index;
		this.poi = index instanceof PoiRegion;
		this.indexNumber = indexNumber;
	}

	/** @param data AddressNameIndexData or OsmAndPoiNameIndexData; the blocks are added in the order of the file */
	public void addBlock(long shift, byte[] data) throws IOException {
		int dictionaryField = poi ? OsmAndPoiNameIndexData.SUFFIXESDICTIONARY_FIELD_NUMBER
				: AddressNameIndexData.SUFFIXESDICTIONARY_FIELD_NUMBER;
		int commonField = poi ? OsmAndPoiNameIndexData.SUFFIXESCOMMONDICTIONARY_FIELD_NUMBER
				: AddressNameIndexData.SUFFIXESCOMMONDICTIONARY_FIELD_NUMBER;
		int atomField = poi ? OsmAndPoiNameIndexData.ATOMS_FIELD_NUMBER : AddressNameIndexData.ATOM_FIELD_NUMBER;
		int dictionary = 0;
		TIntArrayList common = new TIntArrayList();
		int firstAtom = objectKeys.size();
		TLongArrayList words = new TLongArrayList(); // word << 32 | atom
		CodedInputStream in = CodedInputStream.newInstance(data);
		for (int t = in.readTag(); t != 0; t = in.readTag()) {
			int field = WireFormat.getTagFieldNumber(t);
			if (field == dictionaryField) {
				dictionary++;
				in.skipField(t);
			} else if (field == commonField) {
				common.add(in.readUInt32());
			} else if (field == atomField) {
				int length = in.readRawVarint32();
				long old = in.pushLimitLong(length);
				if (poi) {
					OsmAndPoiNameIndexDataAtom a = OsmAndPoiNameIndexDataAtom.parseFrom(in);
					addWords(a.getSuffixesBitsetIndexList(), dictionary, common, firstAtom, words);
					addPoi(a, shift);
				} else {
					AddressNameIndexDataAtom a = AddressNameIndexDataAtom.parseFrom(in);
					addWords(a.getSuffixesBitsetIndexList(), dictionary, common, firstAtom, words);
					addAddress(a, shift);
				}
				in.popLimit(old);
			} else {
				in.skipField(t);
			}
		}
		words.sort();
		int[] sizes = new int[dictionary + 1];
		TIntArrayList atoms = new TIntArrayList(words.size());
		for (int i = 0; i < words.size(); i++) {
			if (i > 0 && words.get(i) == words.get(i - 1)) {
				continue; // two names of the object start with the word
			}
			sizes[(int) (words.get(i) >>> 32)]++;
			atoms.add((int) words.get(i));
		}
		blocks.add(new Block(shift - index.getFilePointer(), firstAtom, objectKeys.size() - firstAtom, sizes, atoms.toArray()));
	}

	/** the first word of every name is a word of the block, see SpatialSearchContext.parseSuffixes */
	private void addWords(List<Integer> codes, int dictionary, TIntArrayList common, int firstAtom, TLongArrayList words) {
		int atom = objectKeys.size();
		boolean first = true;
		for (int code : codes) {
			int ind = code % 2 == 0 ? code / 2 - 1 : -1;
			if (code == 0) {
				first = true;
				continue;
			}
			if (first) {
				words.add(((long) (ind >= 0 && ind < dictionary ? ind : dictionary) << 32) | (atom - firstAtom));
				first = false;
			}
			if (ind >= dictionary) {
				int word = common.get(ind - dictionary);
				commonWordsCount = Math.max(commonWordsCount, word + 1);
				commonWords.add(((long) word << 32) | atom);
			}
		}
	}

	private void addAddress(AddressNameIndexDataAtom a, long shift) {
		int x16 = 0, y16 = 0;
		int[] bbox31 = null;
		if (a.getXy16Count() > 0) {
			x16 = a.getXy16(0) >>> 16;
			y16 = a.getXy16(0) & 0xffff;
			bbox31 = a.hasBbox() ? SearchAlgorithms.decodeBboxForNameAtomsBytes(a.getBbox(), x16, y16) : null;
		}
		addObject(shift - a.getShiftToIndex(0), x16, y16, bbox31, false);
	}

	private void addPoi(OsmAndPoiNameIndexDataAtom a, long shift) {
		// an atom without poiIndInBlock is not read by the search
		long key = a.getPoiIndInBlockCount() == 0 ? Long.MIN_VALUE + objectKeys.size()
				: ((long) BinaryMapIndexReader.convertFixed32ToRef(a.getShiftTo()) << 20) | a.getPoiIndInBlock(0);
		// the search takes a poi as a point too
		addObject(key, a.getX(), a.getY(), null, a.getEloRatingCount() > 0 && a.getEloRating(0) > 0);
	}

	private void addObject(long key, int x16, int y16, int[] bbox31, boolean rated) {
		int zoom = 16, x = x16, y = y16;
		if (bbox31 != null) {
			// as SpatialSearchToken.NameIndexAtomXY.calcTileFromBbox
			int diff = (bbox31[0] ^ Math.max(bbox31[0], bbox31[2])) | (bbox31[1] ^ Math.max(bbox31[1], bbox31[3]));
			zoom = Math.max(0, Math.min(Integer.numberOfLeadingZeros(diff) - 1, 16));
			x = bbox31[0] >>> (31 - zoom);
			y = bbox31[1] >>> (31 - zoom);
		}
		int shift = 16 - zoom;
		long tile = NameTileIndexReader.tileKey(MapUtils.interleaveBits((long) x << shift, (long) y << shift), zoom);
		objectKeys.add(key);
		objectTiles.add((tile << 1) | (rated ? 1 : 0));
	}

	/** @return body of OsmAndNameTileIndex */
	public byte[] build() throws IOException {
		long[] keys = objectKeys.toArray();
		Arrays.sort(keys);
		int objectsCount = 0;
		for (int i = 0; i < keys.length; i++) {
			if (i == 0 || keys[i] != keys[i - 1]) {
				keys[objectsCount++] = keys[i];
			}
		}
		int[] objects = new int[objectKeys.size()]; // of the atoms
		int objectBits = NameTileCodec.width(Math.max(2, objectsCount));
		// native tiles keep the objects that are close together in a tile of T too
		long[] order = new long[objectsCount];
		boolean[] ratedObjects = new boolean[objectsCount];
		for (int i = 0; i < objects.length; i++) {
			int object = Arrays.binarySearch(keys, 0, objectsCount, objectKeys.get(i));
			objects[i] = object;
			order[object] = (objectTiles.get(i) >>> 1 << objectBits) | object;
			ratedObjects[object] = (objectTiles.get(i) & 1) != 0;
		}
		Arrays.sort(order);
		int[] number = new int[objectsCount];
		int[] tileOfObject = new int[objectsCount];
		ByteArrayOutputStream tiles = new ByteArrayOutputStream();
		TLongArrayList rated = new TLongArrayList();
		int tilesCount = 0;
		long prevMorton = 0;
		for (int i = 0; i < objectsCount; ) {
			long tile = tileOfT(order[i] >>> objectBits);
			int start = i;
			for (; i < objectsCount && tileOfT(order[i] >>> objectBits) == tile; i++) {
				int object = (int) (order[i] & ((1L << objectBits) - 1));
				number[object] = i;
				tileOfObject[i] = tilesCount;
				if (ratedObjects[object]) {
					rated.add(i);
				}
			}
			long morton = NameTileIndexReader.tileKeyMorton16(tile);
			NameTileCodec.writeVarint(tiles, morton - prevMorton);
			NameTileCodec.writeVarint(tiles, NameTileIndexReader.tileKeyZoom(tile));
			NameTileCodec.writeVarint(tiles, i - start);
			prevMorton = morton;
			tilesCount++;
		}
		for (int i = 0; i < objects.length; i++) {
			objects[i] = number[objects[i]];
		}

		ByteArrayOutputStream blockLists = new ByteArrayOutputStream();
		long[] blockShifts = new long[blocks.size()];
		long[] blockListShifts = new long[blocks.size() + 1];
		for (int i = 0; i < blocks.size(); i++) {
			blockShifts[i] = blocks.get(i).shift;
			writeBlock(blocks.get(i), objects, tileOfObject, tilesCount, blockLists);
			blockListShifts[i + 1] = blockLists.size();
		}

		ByteArrayOutputStream commonLists = new ByteArrayOutputStream();
		long[] commonShifts = writeCommonWords(objects, tileOfObject, tilesCount, commonLists);

		ByteArrayOutputStream res = new ByteArrayOutputStream();
		CodedOutputStream out = CodedOutputStream.newInstance(res);
		out.writeUInt32(NameTileIndexReader.VERSION_FIELD, NameTileIndexReader.VERSION);
		out.writeBool(NameTileIndexReader.POI_FIELD, poi);
		out.writeUInt32(NameTileIndexReader.INDEX_NUMBER_FIELD, indexNumber);
		out.writeUInt64(NameTileIndexReader.INDEX_LENGTH_FIELD, index.getLength());
		out.writeUInt32(NameTileIndexReader.TILE_ZOOM_FIELD, TILE_ZOOM);
		out.writeUInt32(NameTileIndexReader.OBJECTS_COUNT_FIELD, objectsCount);
		out.writeUInt32(NameTileIndexReader.TILES_COUNT_FIELD, tilesCount);
		writeBytes(out, NameTileIndexReader.TILES_FIELD, tiles);
		ByteArrayOutputStream list = new ByteArrayOutputStream();
		NameTileCodec.writeVarint(list, rated.size());
		NameTileCodec.writeEliasFano(rated.toArray(), rated.size(), objectsCount, list);
		writeBytes(out, NameTileIndexReader.RATED_OBJECTS_FIELD, list);
		out.writeUInt32(NameTileIndexReader.BLOCKS_COUNT_FIELD, blocks.size());
		list = new ByteArrayOutputStream();
		NameTileCodec.writeEliasFano(blockShifts, blockShifts.length, index.getLength(), list);
		writeBytes(out, NameTileIndexReader.BLOCK_SHIFTS_FIELD, list);
		writeListShifts(out, NameTileIndexReader.BLOCK_LIST_SHIFTS_FIELD, blockListShifts);
		out.writeUInt32(NameTileIndexReader.COMMON_WORDS_COUNT_FIELD, commonWordsCount);
		writeListShifts(out, NameTileIndexReader.COMMON_WORD_SHIFTS_FIELD, commonShifts);
		writeBytes(out, NameTileIndexReader.COMMON_WORDS_FIELD, commonLists);
		writeBytes(out, NameTileIndexReader.BLOCKS_FIELD, blockLists);
		out.flush();
		return res.toByteArray();
	}

	private static long tileOfT(long nativeTile) {
		return NameTileIndexReader.tileKeyZoom(nativeTile) <= TILE_ZOOM ? nativeTile
				: NameTileIndexReader.tileKeyParent(nativeTile, TILE_ZOOM);
	}

	private static void writeBytes(CodedOutputStream out, int field, ByteArrayOutputStream bytes) throws IOException {
		out.writeTag(field, WireFormat.WIRETYPE_LENGTH_DELIMITED);
		out.writeRawVarint32(bytes.size());
		out.writeRawBytes(bytes.toByteArray());
	}

	private static void writeListShifts(CodedOutputStream out, int field, long[] shifts) throws IOException {
		ByteArrayOutputStream list = new ByteArrayOutputStream();
		long u = shifts[shifts.length - 1] + 1;
		NameTileCodec.writeVarint(list, u);
		NameTileCodec.writeEliasFano(shifts, shifts.length, u, list);
		writeBytes(out, field, list);
	}

	private void writeBlock(Block b, int[] objects, int[] tileOfObject, int tilesCount, ByteArrayOutputStream out) {
		NameTileCodec.writeVarint(out, b.atomsCount);
		NameTileCodec.writeVarint(out, b.wordSizes.length);
		for (int size : b.wordSizes) {
			NameTileCodec.writeVarint(out, size);
		}
		int pos = 0;
		for (int size : b.wordSizes) {
			if (size >= NameTileIndexReader.MIN_TILE_LIST) {
				long[] wordTiles = new long[size];
				for (int i = 0; i < size; i++) {
					wordTiles[i] = tileOfObject[objects[b.firstAtom + b.wordAtoms[pos + i]]];
				}
				writeTiles(wordTiles, tilesCount, out);
			}
			pos += size;
		}
		writePacked(Arrays.copyOfRange(objects, b.firstAtom, b.firstAtom + b.atomsCount), tileOfObject.length, out);
		writePacked(b.wordAtoms, b.atomsCount, out);
	}

	private long[] writeCommonWords(int[] objects, int[] tileOfObject, int tilesCount, ByteArrayOutputStream out) {
		for (int i = 0; i < commonWords.size(); i++) {
			long v = commonWords.get(i);
			commonWords.set(i, v >>> 32 << 32 | objects[(int) v]);
		}
		commonWords.sort();
		long[] shifts = new long[commonWordsCount + 1];
		int pos = 0;
		for (int word = 0; word < commonWordsCount; word++) {
			TLongArrayList wordObjects = new TLongArrayList();
			for (; pos < commonWords.size() && commonWords.get(pos) >>> 32 == word; pos++) {
				int object = (int) commonWords.get(pos);
				if (wordObjects.isEmpty() || wordObjects.get(wordObjects.size() - 1) != object) {
					wordObjects.add(object);
				}
			}
			NameTileCodec.writeVarint(out, wordObjects.size());
			if (wordObjects.size() >= NameTileIndexReader.MIN_TILE_LIST) {
				long[] wordTiles = new long[wordObjects.size()];
				for (int i = 0; i < wordTiles.length; i++) {
					wordTiles[i] = tileOfObject[(int) wordObjects.get(i)];
				}
				writeTiles(wordTiles, tilesCount, out);
			}
			NameTileCodec.writeEliasFano(wordObjects.toArray(), wordObjects.size(), tileOfObject.length, out);
			shifts[word + 1] = out.size();
		}
		return shifts;
	}

	private static void writeTiles(long[] tiles, int tilesCount, ByteArrayOutputStream out) {
		Arrays.sort(tiles);
		int n = 0;
		for (int i = 0; i < tiles.length; i++) {
			if (i == 0 || tiles[i] != tiles[i - 1]) {
				tiles[n++] = tiles[i];
			}
		}
		NameTileCodec.writeVarint(out, n);
		NameTileCodec.writeEliasFano(tiles, n, tilesCount, out);
	}

	private static void writePacked(int[] values, int u, ByteArrayOutputStream out) {
		int width = NameTileCodec.width(u);
		byte[] b = new byte[NameTileCodec.packedBytes(values.length, u)];
		for (int i = 0; i < values.length; i++) {
			NameTileCodec.setBits(b, (long) i * width, width, values[i]);
		}
		out.write(b, 0, b.length);
	}
}
