package net.osmand.binary;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

import com.google.protobuf.CodedInputStream;
import com.google.protobuf.WireFormat;

import net.osmand.binary.NameTileCodec.Buf;
import net.osmand.binary.NameTileCodec.EliasFano;

/**
 * OsmAndNameTileIndex of OBF.proto: the tiles and the objects of the words of one name index. The lists of words are read
 * from the file when they are asked for and are not kept.
 */
public class NameTileIndexReader {

	// OsmAndStructure.nameTileIndex
	public static final int STRUCTURE_FIELD_NUMBER = 11;
	static final int VERSION = 1;
	// a word with fewer objects has no list of tiles
	static final int MIN_TILE_LIST = 8;

	// fields of OsmAndNameTileIndex
	static final int VERSION_FIELD = 1, POI_FIELD = 2, INDEX_NUMBER_FIELD = 3, INDEX_LENGTH_FIELD = 4, TILE_ZOOM_FIELD = 5,
			OBJECTS_COUNT_FIELD = 6, TILES_COUNT_FIELD = 7, TILES_FIELD = 8, RATED_OBJECTS_FIELD = 9, BLOCKS_COUNT_FIELD = 10,
			BLOCK_SHIFTS_FIELD = 11, BLOCK_LIST_SHIFTS_FIELD = 12, COMMON_WORDS_COUNT_FIELD = 13, COMMON_WORD_SHIFTS_FIELD = 14,
			COMMON_WORDS_FIELD = 15, BLOCKS_FIELD = 16;

	private int version;
	private boolean poi;
	private int indexNumber;
	private long indexLength;
	private long indexStart;

	private int tileZoom;
	private int objectsCount;
	private int blocksCount;
	private int commonWordsCount;
	// T: key of a tile (see tileKey) and its first object, ascending
	private long[] tiles;
	private int[] tileFirstObject;
	private BitSet ratedObjects;
	private EliasFano blockShifts;
	private EliasFano blockListShifts;
	private EliasFano commonWordShifts;

	// the lists are in the file or in the memory
	private final BinaryMapIndexReader file;
	private final byte[] memory;
	private long blocksPointer;
	private long commonWordsPointer;

	private NameTileIndexReader(BinaryMapIndexReader file, byte[] memory) {
		this.file = file;
		this.memory = memory;
	}

	/** the sections of the file that belong to its indexes as they are in the file now */
	public static List<NameTileIndexReader> read(BinaryMapIndexReader r) throws IOException {
		List<NameTileIndexReader> res = new ArrayList<>();
		CodedInputStream in = r.codedIS;
		in.seek(0);
		while (true) {
			int t = in.readTag();
			if (t == 0) {
				return res;
			}
			if (WireFormat.getTagFieldNumber(t) != STRUCTURE_FIELD_NUMBER) {
				r.skipUnknownField(t);
				continue;
			}
			long length = r.readInt();
			long end = in.getTotalBytesRead() + length;
			NameTileIndexReader index = new NameTileIndexReader(r, null);
			long old = in.pushLimitLong(length);
			boolean known = index.parse(in);
			in.popLimit(old);
			in.seek(end);
			List<? extends BinaryIndexPart> parts = index.poi ? r.getPoiIndexes() : r.getAddressIndexes();
			if (known && index.indexNumber < parts.size() && parts.get(index.indexNumber).getLength() == index.indexLength) {
				index.indexStart = parts.get(index.indexNumber).getFilePointer();
				res.add(index);
			}
		}
	}

	/** @param section body of OsmAndNameTileIndex for the index */
	public static NameTileIndexReader read(byte[] section, BinaryIndexPart index) throws IOException {
		NameTileIndexReader r = new NameTileIndexReader(null, section);
		r.parse(CodedInputStream.newInstance(section));
		r.indexStart = index.getFilePointer();
		return r;
	}

	private boolean parse(CodedInputStream in) throws IOException {
		int tilesCount = 0;
		while (true) {
			int t = in.readTag();
			switch (WireFormat.getTagFieldNumber(t)) {
			case 0:
				return true;
			case VERSION_FIELD:
				version = in.readUInt32();
				if (version != VERSION) {
					return false;
				}
				break;
			case POI_FIELD:
				poi = in.readBool();
				break;
			case INDEX_NUMBER_FIELD:
				indexNumber = in.readUInt32();
				break;
			case INDEX_LENGTH_FIELD:
				indexLength = in.readUInt64();
				break;
			case TILE_ZOOM_FIELD:
				tileZoom = in.readUInt32();
				break;
			case OBJECTS_COUNT_FIELD:
				objectsCount = in.readUInt32();
				break;
			case TILES_COUNT_FIELD:
				tilesCount = in.readUInt32();
				break;
			case TILES_FIELD:
				parseTiles(readBytes(in), tilesCount);
				break;
			case RATED_OBJECTS_FIELD:
				Buf b = readBytes(in);
				ratedObjects = new BitSet();
				for (int o : b.eliasFano(b.varint(), objectsCount).toArray()) {
					ratedObjects.set(o);
				}
				break;
			case BLOCKS_COUNT_FIELD:
				blocksCount = in.readUInt32();
				break;
			case BLOCK_SHIFTS_FIELD:
				blockShifts = readBytes(in).eliasFano(blocksCount, indexLength);
				break;
			case BLOCK_LIST_SHIFTS_FIELD:
				blockListShifts = readListShifts(in, blocksCount);
				break;
			case COMMON_WORDS_COUNT_FIELD:
				commonWordsCount = in.readUInt32();
				break;
			case COMMON_WORD_SHIFTS_FIELD:
				commonWordShifts = readListShifts(in, commonWordsCount);
				break;
			case COMMON_WORDS_FIELD:
				commonWordsPointer = skipBytes(in);
				break;
			case BLOCKS_FIELD:
				blocksPointer = skipBytes(in);
				break;
			default:
				in.skipField(t);
				break;
			}
		}
	}

	private static Buf readBytes(CodedInputStream in) throws IOException {
		return new Buf(in.readRawBytes(in.readRawVarint32()), 0);
	}

	private static long skipBytes(CodedInputStream in) throws IOException {
		int length = in.readRawVarint32();
		long pointer = in.getTotalBytesRead();
		in.skipRawBytes(length);
		return pointer;
	}

	// {varint: length of the lists + 1, ef(n + 1, length of the lists + 1)}
	private static EliasFano readListShifts(CodedInputStream in, int n) throws IOException {
		Buf b = readBytes(in);
		long u = b.varlong();
		return b.eliasFano(n + 1, u);
	}

	private void parseTiles(Buf b, int count) {
		tiles = new long[count];
		tileFirstObject = new int[count + 1];
		long morton = 0;
		for (int i = 0; i < count; i++) {
			morton += b.varlong();
			tiles[i] = tileKey(morton, b.varint());
			tileFirstObject[i + 1] = tileFirstObject[i] + b.varint();
		}
	}

	private byte[] read(long pointer, EliasFano shifts, int ind) throws IOException {
		long start = shifts.get(ind);
		int length = (int) (shifts.get(ind + 1) - start);
		if (memory != null) {
			return Arrays.copyOfRange(memory, (int) (pointer + start), (int) (pointer + start + length));
		}
		file.codedIS.seek(pointer + start);
		return file.codedIS.readRawBytes(length);
	}

	/** the morton code of the top left zoom 16 tile, then the zoom: a tile is before the tiles in it */
	static long tileKey(long morton16, int zoom) {
		return (morton16 << 5) | zoom;
	}

	public static int tileKeyZoom(long key) {
		return (int) (key & 31);
	}

	public static long tileKeyMorton16(long key) {
		return key >>> 5;
	}

	/** the tile of a smaller zoom with the tile */
	public static long tileKeyParent(long key, int zoom) {
		int shift = 2 * (16 - zoom);
		return tileKey(tileKeyMorton16(key) >>> shift << shift, zoom);
	}

	public boolean isPoi() {
		return poi;
	}

	public int getIndexNumber() {
		return indexNumber;
	}

	public int getTileZoom() {
		return tileZoom;
	}

	public int getObjectsCount() {
		return objectsCount;
	}

	public int getTilesCount() {
		return tiles.length;
	}

	public int getBlocksCount() {
		return blocksCount;
	}

	public int getCommonWordsCount() {
		return commonWordsCount;
	}

	public long getTileKey(int tile) {
		return tiles[tile];
	}

	public int getTileObjectsCount(int tile) {
		return tileFirstObject[tile + 1] - tileFirstObject[tile];
	}

	private int getTile(int object) {
		int i = Arrays.binarySearch(tileFirstObject, object);
		return i >= 0 ? i : -i - 2; // every tile has an object
	}

	public boolean isRated(int object) {
		return ratedObjects.get(object);
	}

	/** @param shift of PrefixNameValue, -1 if there is no such block */
	public int getBlock(long shift) {
		int i = blockShifts.lowerBound(shift - indexStart);
		return i < blocksCount && blockShifts.get(i) == shift - indexStart ? i : -1;
	}

	public long getBlockShift(int block) {
		return blockShifts.get(block) + indexStart;
	}

	public BlockLists readBlock(int block) throws IOException {
		return new BlockLists(read(blocksPointer, blockListShifts, block));
	}

	public CommonWordLists readCommonWord(int word) throws IOException {
		return new CommonWordLists(read(commonWordsPointer, commonWordShifts, word));
	}

	/** B and B' of the words of a block of the name index */
	public class BlockLists {
		private final byte[] data;
		private final int atomsCount;
		// first list entry of a word, the sum at the end
		private final int[] wordStart;
		private final EliasFano[] tileLists;
		private final long objectsStartBit;
		private final long atomsStartBit;

		private BlockLists(byte[] data) {
			this.data = data;
			Buf b = new Buf(data, 0);
			atomsCount = b.varint();
			int words = b.varint();
			wordStart = new int[words + 1];
			for (int i = 0; i < words; i++) {
				wordStart[i + 1] = wordStart[i] + b.varint();
			}
			tileLists = new EliasFano[words];
			for (int i = 0; i < words; i++) {
				if (getWordAtomsCount(i) >= MIN_TILE_LIST) {
					tileLists[i] = b.eliasFano(b.varint(), tiles.length);
				}
			}
			objectsStartBit = 8L * b.pos;
			atomsStartBit = 8L * (b.pos + NameTileCodec.packedBytes(atomsCount, objectsCount));
		}

		public int getAtomsCount() {
			return atomsCount;
		}

		/** the entries of suffixesDictionary and one more for the names that start with none of them */
		public int getWordsCount() {
			return tileLists.length;
		}

		public int getWordAtomsCount(int word) {
			return wordStart[word + 1] - wordStart[word];
		}

		/** @param i 0..getWordAtomsCount - 1 */
		public int getWordAtom(int word, int i) {
			int width = NameTileCodec.width(atomsCount);
			return (int) NameTileCodec.bits(data, atomsStartBit + (long) (wordStart[word] + i) * width, width);
		}

		public int getObject(int atom) {
			int width = NameTileCodec.width(objectsCount);
			return (int) NameTileCodec.bits(data, objectsStartBit + (long) atom * width, width);
		}

		public int[] getWordTiles(int word) {
			if (tileLists[word] != null) {
				return tileLists[word].toArray();
			}
			int[] r = new int[getWordAtomsCount(word)];
			for (int i = 0; i < r.length; i++) {
				r[i] = getTile(getObject(getWordAtom(word, i)));
			}
			return r;
		}
	}

	/** B and B' of a word of CommonIndexedStats */
	public class CommonWordLists {
		private final EliasFano tileList;
		private final EliasFano objects;

		private CommonWordLists(byte[] data) {
			Buf b = new Buf(data, 0);
			int n = b.varint();
			tileList = n >= MIN_TILE_LIST ? b.eliasFano(b.varint(), tiles.length) : null;
			objects = b.eliasFano(n, objectsCount);
		}

		public int[] getObjects() {
			return objects.toArray();
		}

		public int[] getTiles() {
			if (tileList != null) {
				return tileList.toArray();
			}
			int[] r = objects.toArray();
			for (int i = 0; i < r.length; i++) {
				r[i] = getTile(r[i]);
			}
			return r;
		}
	}
}
