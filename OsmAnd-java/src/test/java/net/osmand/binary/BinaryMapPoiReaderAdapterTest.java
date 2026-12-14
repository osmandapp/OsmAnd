package net.osmand.binary;

import com.google.protobuf.ByteString;
import com.google.protobuf.CodedOutputStream;

import net.osmand.binary.BinaryMapIndexReader.SearchRequest;
import net.osmand.binary.BinaryMapPoiReaderAdapter.PoiRegion;
import net.osmand.data.Amenity;
import net.osmand.osm.MapPoiTypes;
import net.osmand.util.MapUtils;

import org.junit.Assert;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import gnu.trove.set.hash.TLongHashSet;

public class BinaryMapPoiReaderAdapterTest {

	private static final int SEARCH_ZOOM = 12;
	private static final int SKIP_ZOOM = SEARCH_ZOOM + 3; // zSkip that searchPoiIndex passes to readPoiData
	private static final int BOX_SHIFT = 31 - 12; // a box of zoom 12
	private static final int PRECISION_Y_PLUS_3_STEPS = 0b0101; // final y = base y + 3 * 32, x unchanged

	// Below search zoom 16 one point per skip tile is kept. A point whose base position falls into a taken
	// tile only by double rounding at the tile border must still be read and kept with its name:
	// precisionXY moves it into the next, free tile.
	@Test
	public void pointMovedByPrecisionIntoFreeSkipTileIsKept() throws IOException {
		int y = findBorderRoundedIntoTileAbove();
		int boxX = 1_200_000_000 >> BOX_SHIFT << BOX_SHIFT;
		int boxY = y >> BOX_SHIFT << BOX_SHIFT;
		int dy = y - boxY;
		byte[] box = box(boxX, boxY,
				atom("A", 0, dy - 128, 0),                    // takes the tile above the border
				atom("B", 0, dy, PRECISION_Y_PLUS_3_STEPS),   // base rounds into A's tile, final is below it
				atom("C", 0, dy - 256, 0));                   // A's tile: dropped
		List<Amenity> found = readPoiData(box);

		List<String> names = new ArrayList<>();
		for (Amenity amenity : found) {
			names.add(amenity.getName());
		}
		Assert.assertEquals(Arrays.asList("A", "B"), names);
		Assert.assertEquals(MapUtils.get31LatitudeY(y + 3 * 32), found.get(1).getLocation().getLatitude(), 0);
	}

	private static int findBorderRoundedIntoTileAbove() {
		for (int tile = 10_000; tile < 12_000; tile++) {
			int y = tile << (31 - SKIP_ZOOM);
			if (skipTileY(y) == tile - 1 && skipTileY(y + 32) == tile) {
				return y;
			}
		}
		throw new AssertionError("no skip tile border with rounding into the tile above");
	}

	private static int skipTileY(int y31) {
		return (int) MapUtils.getTileNumberY(SKIP_ZOOM, MapUtils.get31LatitudeY(y31));
	}

	private static List<Amenity> readPoiData(byte[] box) throws IOException {
		File file = File.createTempFile("poi-box", ".obf");
		file.deleteOnExit();
		try (FileOutputStream out = new FileOutputStream(file)) {
			out.write(box);
		}
		try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
			BinaryMapIndexReader reader = new BinaryMapIndexReader(raf, file, false);
			PoiRegion region = new PoiRegion();
			region.categoriesType.add(MapPoiTypes.getDefault().getPoiCategoryByName("shop"));
			region.subcategories.add(Collections.singletonList("supermarket"));
			SearchRequest<Amenity> req = BinaryMapIndexReader.buildSearchPoiRequest(
					0, Integer.MAX_VALUE, 0, Integer.MAX_VALUE, SEARCH_ZOOM, null, null);
			new BinaryMapPoiReaderAdapter(reader).readPoiData(0, Integer.MAX_VALUE, 0, Integer.MAX_VALUE,
					req, region, -1, new TLongHashSet(), SKIP_ZOOM);
			return req.getSearchResults();
		}
	}

	private static byte[] box(int boxX31, int boxY31, ByteString... atoms) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		CodedOutputStream out = CodedOutputStream.newInstance(bytes);
		out.writeUInt32(OsmandOdb.OsmAndPoiBoxData.ZOOM_FIELD_NUMBER, 31 - BOX_SHIFT);
		out.writeUInt32(OsmandOdb.OsmAndPoiBoxData.X_FIELD_NUMBER, boxX31 >> BOX_SHIFT);
		out.writeUInt32(OsmandOdb.OsmAndPoiBoxData.Y_FIELD_NUMBER, boxY31 >> BOX_SHIFT);
		for (ByteString atom : atoms) {
			out.writeBytes(OsmandOdb.OsmAndPoiBoxData.POIDATA_FIELD_NUMBER, atom);
		}
		out.flush();
		return bytes.toByteArray();
	}

	// a point relative to its box, fields in the order the OBF writer stores them
	private static ByteString atom(String name, int dx31, int dy31, int precisionXY) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		CodedOutputStream out = CodedOutputStream.newInstance(bytes);
		out.writeSInt32(OsmandOdb.OsmAndPoiBoxDataAtom.DX_FIELD_NUMBER, dx31 >> 7);
		out.writeSInt32(OsmandOdb.OsmAndPoiBoxDataAtom.DY_FIELD_NUMBER, dy31 >> 7);
		out.writeUInt32(OsmandOdb.OsmAndPoiBoxDataAtom.CATEGORIES_FIELD_NUMBER, 0); // shop=supermarket
		out.writeString(OsmandOdb.OsmAndPoiBoxDataAtom.NAME_FIELD_NUMBER, name);
		if (precisionXY != 0) {
			out.writeInt32(OsmandOdb.OsmAndPoiBoxDataAtom.PRECISIONXY_FIELD_NUMBER, precisionXY);
		}
		out.flush();
		return ByteString.copyFrom(bytes.toByteArray());
	}
}
