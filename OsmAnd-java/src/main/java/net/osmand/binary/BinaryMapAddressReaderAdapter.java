package net.osmand.binary;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

import com.google.protobuf.CodedInputStream;
import com.google.protobuf.WireFormat;

import gnu.trove.list.array.TIntArrayList;
import gnu.trove.list.array.TLongArrayList;
import gnu.trove.set.TIntSet;
import gnu.trove.set.hash.TIntHashSet;
import net.osmand.CollatorStringMatcher;
import net.osmand.StringMatcher;
import net.osmand.binary.BinaryMapIndexReader.SearchRequest;
import net.osmand.binary.BinaryMapIndexReaderStats.PoiReadMetricSet;
import net.osmand.binary.NameIndexReader.PrefixNameValue;
import net.osmand.binary.OsmandOdb.AddressNameIndexDataAtom;
import net.osmand.binary.OsmandOdb.CommonIndexedStats;
import net.osmand.binary.OsmandOdb.OsmAndAddressIndex.CitiesIndex;
import net.osmand.binary.OsmandOdb.OsmAndAddressNameIndexData;
import net.osmand.binary.OsmandOdb.OsmAndAddressNameIndexData.AddressNameIndexData;
import net.osmand.data.Building;
import net.osmand.data.Building.BuildingInterpolation;
import net.osmand.data.City;
import net.osmand.data.City.CityType;
import net.osmand.data.LatLon;
import net.osmand.data.MapObject;
import net.osmand.data.Postcode;
import net.osmand.data.Street;
import net.osmand.util.MapUtils;
import net.osmand.util.SearchAlgorithms;
import net.osmand.util.TransliterationHelper;

public class BinaryMapAddressReaderAdapter {
	
	public enum CityBlocks {
		UNKNOWN_TYPE(-1, false), // unsupported block types will be parsed as unknown
		BOUNDARY_TYPE(0, false), // to avoid crash < 5.2 assign to 0
//		UNKNOWN_TYPE(0, false), // for future versions
		CITY_TOWN_TYPE(1, true),
		// the correct type is -1, this is order in sections for postcode
		POSTCODES_TYPE(2, true),
		VILLAGES_TYPE(3, true),
		STREET_TYPE(4, false),
//		BOUNDARY_TYPE(5, true), // crash ?
		;

		public final int index;
		public final boolean cityGroupType;

		CityBlocks(int index, boolean cityGroupType) {
			this.index = index;
			this.cityGroupType = cityGroupType;
		}
		
		public static CityBlocks getByType(int index) {
			for (CityBlocks c : values()) {
				if (c.index == index) {
					return c;
				}
			}
			return UNKNOWN_TYPE;
		}
		
		
		public static List<CityBlocks> allTypes() {
			List<CityBlocks> lst = new ArrayList<CityBlocks>();
			for (CityBlocks c : values()) {
				if (c != UNKNOWN_TYPE) {
					lst.add(c);
				}
			}
			return lst;
		}
		
	}
	
	

	public static class AddressRegion extends BinaryIndexPart {
		String enName;
		long indexNameOffset = -1;
		List<String> attributeTagsTable = new ArrayList<String>();
		List<CitiesBlock> cities = new ArrayList<BinaryMapAddressReaderAdapter.CitiesBlock>();

		LatLon calculatedCenter = null;
		// should be written to osmand.indexes cache
//		int bottom31;
//		int top31;
//		int right31;
//		int left31;

		public String getEnName() {
			return enName;
		}

		public List<CitiesBlock> getCities() {
			return cities;
		}

		public List<String> getAttributeTagsTable() {
			return attributeTagsTable;
		}

		public long getIndexNameOffset() {
			return indexNameOffset;
		}

		public String getPartName() {
			return "Address";
		}

		public int getFieldNumber() {
			return OsmandOdb.OsmAndStructure.ADDRESSINDEX_FIELD_NUMBER;
		}
	}

	public static class CitiesBlock extends BinaryIndexPart {
		int type;

		public int getType() {
			return type;
		}
		
		public String getPartName() {
			return "City";
		}

		public int getFieldNumber() {
			return OsmandOdb.OsmAndAddressIndex.CITIES_FIELD_NUMBER;
		}
	}

	private CodedInputStream codedIS;
	private final BinaryMapIndexReader map;

	protected BinaryMapAddressReaderAdapter(BinaryMapIndexReader map) {
		this.codedIS = map.codedIS;
		this.map = map;
	}

	private void skipUnknownField(int t) throws IOException {
		map.skipUnknownField(t);
	}

	private long readInt() throws IOException {
		return map.readInt();
	}
	
	private void readBoundariesIndex(AddressRegion region) throws IOException {
		while (true) {
			int t = codedIS.readTag();
			int tag = WireFormat.getTagFieldNumber(t);
			switch (tag) {
			case 0:
				return;
			case OsmandOdb.OsmAndTileBox.LEFT_FIELD_NUMBER:
				// should be written to osmand.indexes cache
//				region.left31 = codedIS.readUInt32();
				codedIS.readUInt32();
				break;
			case OsmandOdb.OsmAndTileBox.RIGHT_FIELD_NUMBER:
//				region.right31 = codedIS.readUInt32();
				codedIS.readUInt32();
				break;
			case OsmandOdb.OsmAndTileBox.TOP_FIELD_NUMBER:
//				region.top31 = codedIS.readUInt32();
				codedIS.readUInt32();
				break;
			case OsmandOdb.OsmAndTileBox.BOTTOM_FIELD_NUMBER:
//				region.bottom31 = codedIS.readUInt32();
				codedIS.readUInt32();
				break;
			default:
				skipUnknownField(t);
				break;
			}
		}
	}


	protected void readAddressIndex(AddressRegion region) throws IOException {
		while (true) {
			int t = codedIS.readTag();
			int tag = WireFormat.getTagFieldNumber(t);
			long length;
			long oldLimit;
			switch (tag) {
			case 0:
				if (region.enName == null || region.enName.length() == 0) {
					region.enName = region.name == null ? "" : TransliterationHelper.transliterate(region.name);
				}
				return;
			case OsmandOdb.OsmAndAddressIndex.NAME_FIELD_NUMBER:
				region.name = codedIS.readString();
				break;
			case OsmandOdb.OsmAndAddressIndex.NAME_EN_FIELD_NUMBER:
				region.enName = codedIS.readString();
				break;
			case OsmandOdb.OsmAndAddressIndex.BOUNDARIES_FIELD_NUMBER:
				length = codedIS.readRawVarint32();
				oldLimit = codedIS.pushLimitLong((long) length);
				readBoundariesIndex(region);
				codedIS.popLimit(oldLimit);
				region.enName = codedIS.readString();
				break;
			case OsmandOdb.OsmAndAddressIndex.ATTRIBUTETAGSTABLE_FIELD_NUMBER:
				length = codedIS.readRawVarint32();
				oldLimit = codedIS.pushLimitLong((long) length);
				region.attributeTagsTable = map.readStringTable();
				codedIS.popLimit(oldLimit);
				break;
			case OsmandOdb.OsmAndAddressIndex.CITIES_FIELD_NUMBER:
				CitiesBlock block = new CitiesBlock();
				region.cities.add(block);
				block.type = 1;
				block.length = readInt();
				block.filePointer = codedIS.getTotalBytesRead();
				while (true) {
					int tt = codedIS.readTag();
					int ttag = WireFormat.getTagFieldNumber(tt);
					if (ttag == 0) {
						break;
					} else if (ttag == CitiesIndex.TYPE_FIELD_NUMBER) {
						block.type = codedIS.readUInt32();
						break;
					} else {
						skipUnknownField(tt);
					}
				}

				codedIS.seek(block.filePointer + block.length);

				break;
			case OsmandOdb.OsmAndAddressIndex.NAMEINDEX_FIELD_NUMBER:
				region.indexNameOffset = codedIS.getTotalBytesRead();
				length = readInt();
				codedIS.seek(region.indexNameOffset + length + 4);
				break;
			default:
				skipUnknownField(t);
				break;
			}
		}
	}


	protected void readCities(List<City> cities, SearchRequest<City> resultMatcher, StringMatcher matcher,
			List<String> additionalTagsTable) throws IOException {
		while (true) {
			int t = codedIS.readTag();
			int tag = WireFormat.getTagFieldNumber(t);
			switch (tag) {
			case 0:
				return;
			case CitiesIndex.CITIES_FIELD_NUMBER:
				long fp = codedIS.getTotalBytesRead();
				long length = codedIS.readRawVarint32();
				long oldLimit = codedIS.pushLimitLong((long) length);
				City c = readCityHeader(resultMatcher, new DefaultCityMatcher(matcher), fp, additionalTagsTable);
				if (c != null) {
					if (resultMatcher == null || resultMatcher.publish(c)) {
						cities.add(c);
					}
				}
				codedIS.popLimit(oldLimit);
				if (resultMatcher != null && resultMatcher.isCancelled()) {
					codedIS.skipRawBytes(codedIS.getBytesUntilLimit());
				}
				break;
			default:
				skipUnknownField(t);
				break;
			}
		}
	}


	protected void readCityStreets(SearchRequest<Street> resultMatcher, City city, boolean loadBuildings, List<String> attributeTagsTable) throws IOException {
		int x = MapUtils.get31TileNumberX(city.getLocation().getLongitude());
		int y = MapUtils.get31TileNumberY(city.getLocation().getLatitude());
		while (true) {
			int t = codedIS.readTag();
			int tag = WireFormat.getTagFieldNumber(t);
			switch (tag) {
			case 0:
				return;
			case OsmandOdb.CityBlockIndex.STREETS_FIELD_NUMBER:
				Street s = new Street(city);
				s.setFileOffset(codedIS.getTotalBytesRead());
				long length = codedIS.readRawVarint32();
				long oldLimit = codedIS.pushLimitLong((long) length);
				readStreet(s, null, loadBuildings, x >> 7, y >> 7, city.isPostcode() ? city.getName() : null,
						attributeTagsTable);
				publishRawData(resultMatcher, s);
				if (resultMatcher == null || resultMatcher.publish(s)) {
					city.registerStreet(s);
				}
				if (resultMatcher != null && resultMatcher.isCancelled()) {
					codedIS.skipRawBytes(codedIS.getBytesUntilLimit());
				}
				codedIS.popLimit(oldLimit);
				break;
			case OsmandOdb.CityBlockIndex.BUILDINGS_FIELD_NUMBER:
				// buildings for the town are not used now
				skipUnknownField(t);
			default:
				skipUnknownField(t);
				break;
			}
		}
	}

	interface CityMatcher {
		boolean matches(City city);
	}

	private class DefaultCityMatcher implements CityMatcher {
		private StringMatcher stringMatcher = null;

		DefaultCityMatcher(StringMatcher stringMatcher) {
			this.stringMatcher = stringMatcher;
		}

		@Override
		public boolean matches(City city) {
			if (stringMatcher == null) {
				return true;
			}
			boolean matches = stringMatcher.matches(city.getName());
			if (!matches) {
				for (String n : city.getOtherNames()) {
					matches = stringMatcher.matches(n);
					if (matches) {
						break;
					}
				}
			}
			return matches;
		}
	}

	protected City readCityHeader(SearchRequest<? super City> resultMatcher, CityMatcher matcher, long filePointer, List<String> additionalTagsTable) throws IOException {
		int x = 0;
		int y = 0;
		City c = null;
		LinkedList<String> additionalTags = null;
		while (true) {
			int t = codedIS.readTag();
			int tag = WireFormat.getTagFieldNumber(t);
			switch (tag) {
			case 0:
				if (c != null) {
					c.setLocation(MapUtils.get31LatitudeY(y), MapUtils.get31LongitudeX(x));
					publishRawData(resultMatcher, c);
				}
				return c != null && (matcher == null || matcher.matches(c)) ? c : null;
			case OsmandOdb.CityIndex.CITY_TYPE_FIELD_NUMBER:
				int type = codedIS.readUInt32();
				CityType[] vls = CityType.values();
				if (type <= CityType.POSTCODE.ordinal()) {
					c = new City(vls[type]);
				}
				// Since 5.2 we skip unsupported city types c == null
				break;
			case OsmandOdb.CityIndex.ID_FIELD_NUMBER:
				long id = codedIS.readUInt64();
				if (c != null) {
					c.setId(id);
				}
				break;
			case OsmandOdb.CityIndex.ATTRIBUTETAGIDS_FIELD_NUMBER:
				int tgid = codedIS.readUInt32();
				if (additionalTags == null) {
					additionalTags = new LinkedList<String>();
				}
				if (additionalTagsTable != null && tgid < additionalTagsTable.size()) {
					additionalTags.add(additionalTagsTable.get(tgid));
				}
				break;
			case OsmandOdb.CityIndex.ATTRIBUTEVALUES_FIELD_NUMBER:
				String nm = codedIS.readString();
				if (c != null && additionalTags != null && additionalTags.size() > 0) {
					String tg = additionalTags.pollFirst();
					if (tg.startsWith("name:")) {
						c.setName(tg.substring("name:".length()), nm);
					}
				}
				break;
			case OsmandOdb.CityIndex.NAME_EN_FIELD_NUMBER:
				String enName = codedIS.readString();
				if (c != null) {
					c.setEnName(enName);
				}
				break;
			case OsmandOdb.CityIndex.BOUNDARY_FIELD_NUMBER:
				int size = codedIS.readRawVarint32();
				long old = codedIS.pushLimitLong((long) size);
				TIntArrayList lst = new TIntArrayList();
				while (codedIS.getBytesUntilLimit() > 0) {
					lst.add(codedIS.readRawVarint32());
				}
				codedIS.popLimit(old);
				if (c != null) {
					c.setBbox31(lst.toArray());
				}
				break;
			case OsmandOdb.CityIndex.NAME_FIELD_NUMBER:
				String name = codedIS.readString();
				if (c == null) {
					// TODO should be deleted in 5.3 (as server side assigns 6)
					c = City.createPostcode(name);
				}
				if (c != null) {
					c.setName(name);
				}
				break;
			case OsmandOdb.CityIndex.X_FIELD_NUMBER:
				x = codedIS.readUInt32();
				break;
			case OsmandOdb.CityIndex.Y_FIELD_NUMBER:
				y = codedIS.readUInt32();
				break;
			case OsmandOdb.CityIndex.SHIFTTOCITYBLOCKINDEX_FIELD_NUMBER:
				long offset = readInt();
				offset += filePointer;
				if (c != null) {
					c.setFileOffset(offset);
				}
				break;
			default:
				skipUnknownField(t);
				break;
			}
		}
	}

	protected void readStreetOffsetsByBuilding(City city, LatLon point, int streetRadius, int buildingRadius,
			TLongArrayList offsets) throws IOException {
		int city24X = MapUtils.get31TileNumberX(city.getLocation().getLongitude()) >> 7;
		int city24Y = MapUtils.get31TileNumberY(city.getLocation().getLatitude()) >> 7;
		int x = MapUtils.get31TileNumberX(point.getLongitude()) >> 7;
		int y = MapUtils.get31TileNumberY(point.getLatitude()) >> 7;
		double tileSize = MapUtils.getTileDistanceWidth(point.getLatitude(), 24);
		int streetTiles = (int) Math.ceil(streetRadius / tileSize) + 1;
		int buildingTiles = (int) Math.ceil(buildingRadius / tileSize) + 1;
		while (true) {
			int t = codedIS.readTag();
			int tag = WireFormat.getTagFieldNumber(t);
			if (tag == 0) {
				return;
			} else if (tag == OsmandOdb.CityBlockIndex.STREETS_FIELD_NUMBER) {
				long offset = codedIS.getTotalBytesRead();
				long oldLimit = codedIS.pushLimitLong((long) codedIS.readRawVarint32());
				if (hasBuildingAround(x - city24X, y - city24Y, streetTiles, buildingTiles)) {
					offsets.add(offset);
				}
				codedIS.skipRawBytes(codedIS.getBytesUntilLimit());
				codedIS.popLimit(oldLimit);
			} else {
				skipUnknownField(t);
			}
		}
	}

	private boolean hasBuildingAround(int x, int y, int streetTiles, int buildingTiles) throws IOException {
		int sx = 0;
		int sy = 0;
		while (true) {
			int t = codedIS.readTag();
			switch (WireFormat.getTagFieldNumber(t)) {
			case 0:
				return false;
			case OsmandOdb.StreetIndex.X_FIELD_NUMBER:
				sx = codedIS.readSInt32();
				if (Math.abs(sx - x) > streetTiles) {
					return false;
				}
				break;
			case OsmandOdb.StreetIndex.Y_FIELD_NUMBER:
				sy = codedIS.readSInt32();
				if (Math.abs(sy - y) > streetTiles) {
					return false;
				}
				break;
			case OsmandOdb.StreetIndex.BUILDINGS_FIELD_NUMBER:
				long oldLimit = codedIS.pushLimitLong((long) codedIS.readRawVarint32());
				boolean around = isBuildingAround(x - sx, y - sy, buildingTiles);
				codedIS.popLimit(oldLimit);
				if (around) {
					return true;
				}
				break;
			default:
				skipUnknownField(t);
				break;
			}
		}
	}

	private boolean isBuildingAround(int x, int y, int tiles) throws IOException {
		int bx = 0;
		int by = 0;
		int bx2 = 0;
		int by2 = 0;
		boolean interpolated = false;
		while (true) {
			int t = codedIS.readTag();
			switch (WireFormat.getTagFieldNumber(t)) {
			case 0:
				if (!interpolated) {
					bx2 = bx;
					by2 = by;
				}
				return x >= Math.min(bx, bx2) - tiles && x <= Math.max(bx, bx2) + tiles
						&& y >= Math.min(by, by2) - tiles && y <= Math.max(by, by2) + tiles;
			case OsmandOdb.BuildingIndex.X_FIELD_NUMBER:
				bx = codedIS.readSInt32();
				break;
			case OsmandOdb.BuildingIndex.Y_FIELD_NUMBER:
				by = codedIS.readSInt32();
				break;
			case OsmandOdb.BuildingIndex.X2_FIELD_NUMBER:
				bx2 = codedIS.readSInt32();
				interpolated = true;
				break;
			case OsmandOdb.BuildingIndex.Y2_FIELD_NUMBER:
				by2 = codedIS.readSInt32();
				interpolated = true;
				break;
			default:
				skipUnknownField(t);
				break;
			}
		}
	}

	protected Street readStreet(Street s, SearchRequest<Building> buildingsMatcher,
			boolean loadBuildingsAndIntersected, int city24X, int city24Y, String postcodeFilter,
			List<String> additionalTagsTable) throws IOException {
		int x = 0;
		int y = 0;
		LinkedList<String> additionalTags = null;
		boolean loadLocation = city24X != 0 || city24Y != 0;
		while (true) {
			int t = codedIS.readTag();
			int tag = WireFormat.getTagFieldNumber(t);
			switch (tag) {
			case 0:
				if (loadLocation) {
					s.setLocation(MapUtils.getLatitudeFromTile(24, y), MapUtils.getLongitudeFromTile(24, x));
				}
				return s;
			case OsmandOdb.StreetIndex.ID_FIELD_NUMBER:
				s.setId(codedIS.readUInt64());
				break;
			case OsmandOdb.StreetIndex.ATTRIBUTETAGIDS_FIELD_NUMBER:
				int tgid = codedIS.readUInt32();
				if (additionalTags == null) {
					additionalTags = new LinkedList<String>();
				}
				if (additionalTagsTable != null && tgid < additionalTagsTable.size()) {
					additionalTags.add(additionalTagsTable.get(tgid));
				}
				break;
			case OsmandOdb.StreetIndex.ATTRIBUTEVALUES_FIELD_NUMBER:
				String nm = codedIS.readString();
				if (additionalTags != null && additionalTags.size() > 0) {
					String tg = additionalTags.pollFirst();
					if (tg.startsWith("name:")) {
						s.setName(tg.substring("name:".length()), nm);
					}
				}
				break;
			case OsmandOdb.StreetIndex.NAME_EN_FIELD_NUMBER:
				s.setEnName(codedIS.readString());
				break;
			case OsmandOdb.StreetIndex.NAME_FIELD_NUMBER:
				s.setName(codedIS.readString());
				break;
			case OsmandOdb.StreetIndex.X_FIELD_NUMBER:
				int sx = codedIS.readSInt32();
				if (loadLocation) {
					x = sx + city24X;
				} else {
					x = (int) MapUtils.getTileNumberX(24, s.getLocation().getLongitude());
				}
				break;
			case OsmandOdb.StreetIndex.Y_FIELD_NUMBER:
				int sy = codedIS.readSInt32();
				if (loadLocation) {
					y = sy + city24Y;
				} else {
					y = (int) MapUtils.getTileNumberY(24, s.getLocation().getLatitude());
				}
				break;
			case OsmandOdb.StreetIndex.INTERSECTIONS_FIELD_NUMBER:
				long length = codedIS.readRawVarint32();
				if (loadBuildingsAndIntersected) {
					long oldLimit = codedIS.pushLimitLong((long) length);
					Street si = readIntersectedStreet(s.getCity(), x, y, additionalTagsTable);
					s.addIntersectedStreet(si);
					codedIS.popLimit(oldLimit);
				} else {
					codedIS.skipRawBytes(length);
				}
				break;
			case OsmandOdb.StreetIndex.BUILDINGS_FIELD_NUMBER:
				long offset = codedIS.getTotalBytesRead();
				length = codedIS.readRawVarint32();
				if (loadBuildingsAndIntersected) {
					long oldLimit = codedIS.pushLimitLong((long) length);
					Building b = readBuilding(offset, x, y, additionalTagsTable);
					publishRawData(buildingsMatcher, b);
					if (postcodeFilter == null || postcodeFilter.equalsIgnoreCase(b.getPostcode())) {
						if (buildingsMatcher == null || buildingsMatcher.publish(b)) {
							s.addBuilding(b);
						}
					}
					codedIS.popLimit(oldLimit);
				} else {
					codedIS.skipRawBytes(length);
				}
				break;
			default:
				skipUnknownField(t);
				break;
			}
		}
	}

	protected Street readIntersectedStreet(City c, int street24X, int street24Y, List<String> additionalTagsTable) throws IOException {
		int x = 0;
		int y = 0;
		Street s = new Street(c);
		LinkedList<String> additionalTags = null;
		while (true) {
			int t = codedIS.readTag();
			int tag = WireFormat.getTagFieldNumber(t);
			switch (tag) {
			case 0:
				s.setLocation(MapUtils.getLatitudeFromTile(24, y), MapUtils.getLongitudeFromTile(24, x));
				return s;
			case OsmandOdb.BuildingIndex.ID_FIELD_NUMBER:
				s.setId(codedIS.readUInt64());
				break;
			case OsmandOdb.StreetIntersection.NAME_EN_FIELD_NUMBER:
				s.setEnName(codedIS.readString());
				break;
			case OsmandOdb.StreetIntersection.NAME_FIELD_NUMBER:
				s.setName(codedIS.readString());
				break;
			case OsmandOdb.StreetIntersection.ATTRIBUTETAGIDS_FIELD_NUMBER:
				int tgid = codedIS.readUInt32();
				if (additionalTags == null) {
					additionalTags = new LinkedList<String>();
				}
				if (additionalTagsTable != null && tgid < additionalTagsTable.size()) {
					additionalTags.add(additionalTagsTable.get(tgid));
				}
				break;
			case OsmandOdb.StreetIntersection.ATTRIBUTEVALUES_FIELD_NUMBER:
				String nm = codedIS.readString();
				if (additionalTags != null && additionalTags.size() > 0) {
					String tg = additionalTags.pollFirst();
					if (tg.startsWith("name:")) {
						s.setName(tg.substring("name:".length()), nm);
					}
				}
				break;
			case OsmandOdb.StreetIntersection.INTERSECTEDX_FIELD_NUMBER:
				x = codedIS.readSInt32() + street24X;
				break;
			case OsmandOdb.StreetIntersection.INTERSECTEDY_FIELD_NUMBER:
				y = codedIS.readSInt32() + street24Y;
				break;
			default:
				skipUnknownField(t);
				break;
			}
		}
	}

	protected Building readBuilding(long fileOffset, int street24X, int street24Y, List<String> additionalTagsTable) throws IOException {
		int x = 0;
		int y = 0;
		int x2 = 0;
		int y2 = 0;
		LinkedList<String> additionalTags = null;
		Building b = new Building();
		b.setFileOffset(fileOffset);
		while (true) {
			int t = codedIS.readTag();
			int tag = WireFormat.getTagFieldNumber(t);
			switch (tag) {
			case 0:
				b.setLocation(MapUtils.getLatitudeFromTile(24, y), MapUtils.getLongitudeFromTile(24, x));
				if (x2 != 0 && y2 != 0) {
					b.setLatLon2(new LatLon(MapUtils.getLatitudeFromTile(24, y2), MapUtils.getLongitudeFromTile(24, x2)));
				}
				return b;
			case OsmandOdb.BuildingIndex.ID_FIELD_NUMBER:
				b.setId(codedIS.readUInt64());
				break;
			case OsmandOdb.BuildingIndex.NAME_EN_FIELD_NUMBER:
				b.setEnName(codedIS.readString());
				break;
			case OsmandOdb.BuildingIndex.NAME_FIELD_NUMBER:
				b.setName(codedIS.readString());
				break;
			case OsmandOdb.BuildingIndex.ATTRIBUTETAGIDS_FIELD_NUMBER:
				int tgid = codedIS.readUInt32();
				if (additionalTags == null) {
					additionalTags = new LinkedList<String>();
				}
				if (additionalTagsTable != null && tgid < additionalTagsTable.size()) {
					additionalTags.add(additionalTagsTable.get(tgid));
				}
				break;
			case OsmandOdb.BuildingIndex.ATTRIBUTEVALUES_FIELD_NUMBER:
				String nm = codedIS.readString();
				if (additionalTags != null && additionalTags.size() > 0) {
					String tg = additionalTags.pollFirst();
					if (tg.startsWith("name:")) {
						b.setName(tg.substring("name:".length()), nm);
					}
				}
				break;
			case OsmandOdb.BuildingIndex.NAME_EN2_FIELD_NUMBER:
				// no where to set now
				codedIS.readString();
				break;
			case OsmandOdb.BuildingIndex.NAME2_FIELD_NUMBER:
				b.setName2(codedIS.readString());
				break;
			case OsmandOdb.BuildingIndex.INTERPOLATION_FIELD_NUMBER:
				int sint = codedIS.readSInt32();
				if (sint > 0) {
					b.setInterpolationInterval(sint);
				} else {
					b.setInterpolationType(BuildingInterpolation.fromValue(sint));
				}
				break;
			case OsmandOdb.BuildingIndex.X_FIELD_NUMBER:
				x = codedIS.readSInt32() + street24X;
				break;
			case OsmandOdb.BuildingIndex.X2_FIELD_NUMBER:
				x2 = codedIS.readSInt32() + street24X;
				break;
			case OsmandOdb.BuildingIndex.Y_FIELD_NUMBER:
				y = codedIS.readSInt32() + street24Y;
				break;
			case OsmandOdb.BuildingIndex.Y2_FIELD_NUMBER:
				y2 = codedIS.readSInt32() + street24Y;
				break;
			case OsmandOdb.BuildingIndex.POSTCODE_FIELD_NUMBER:
				b.setPostcode(codedIS.readString());
				break;
			default:
				skipUnknownField(t);
				break;
			}
		}
	}

	public void searchAddressDataByName(AddressRegion reg, SearchRequest<MapObject> req, List<CityBlocks> typeFilter) throws IOException {
		if (typeFilter == null) {
			typeFilter = CityBlocks.allTypes();
		}
		TIntArrayList loffsets = new TIntArrayList();
		CollatorStringMatcher stringMatcher = new CollatorStringMatcher(req.nameQuery, req.matcherMode);
		QueryToken queryToken = null;
		String postcode = Postcode.normalize(req.nameQuery, map.getCountryName());
		final CityMatcher postcodeMatcher = new DefaultCityMatcher(new CollatorStringMatcher(postcode, req.matcherMode));
		final CityMatcher cityMatcher = new DefaultCityMatcher(stringMatcher);
		final CityMatcher cityPostcodeMatcher = new CityMatcher() {
			@Override
			public boolean matches(City city) {
				return city.isPostcode() ? postcodeMatcher.matches(city) : cityMatcher.matches(city);
			}
		};
		long indexOffset = 0;
		while (true) {
			if (req.isCancelled()) {
				return;
			}
			final long subStart = req.beginSubSearchStats(), bytes = codedIS.getBytesCounter();
			int t = codedIS.readTag();
			int tag = WireFormat.getTagFieldNumber(t);
			switch (tag) {
			case 0:
				return;
			case OsmAndAddressNameIndexData.TABLE_FIELD_NUMBER:
				long length = readInt();
				indexOffset = codedIS.getTotalBytesRead();
				long oldLimit = codedIS.pushLimitLong((long) length);
				List<QueryToken.Prefix> prefixCandidates = map.readIndexedStringTablePrefixes(
						stringMatcher.getCollator(), Collections.singletonList(req.nameQuery)).get(0);
				queryToken = new QueryToken(req.nameQuery, stringMatcher.getCollator(), req.matcherMode,
						prefixCandidates);
				TIntHashSet uniqueOffsets = new TIntHashSet();
				for (QueryToken.Prefix prefix : queryToken.prefixes) {
					if (uniqueOffsets.add(prefix.offset())) {
						loffsets.add(prefix.offset());
					}
				}
				codedIS.popLimit(oldLimit);
				req.endSubSearchStats(subStart, BinaryMapIndexReaderStats.BinaryMapIndexReaderApiName.ADDRESS_BY_NAME,
						BinaryMapIndexReaderStats.BinaryMapIndexReaderSubApiName.ADDRESS_NAME_INDEX, map.getFile().getName(), codedIS.getBytesCounter() - bytes);
				break;
			case OsmAndAddressNameIndexData.ATOM_FIELD_NUMBER:
				PoiReadMetricSet metrics = req.searchStat == null ? null : new PoiReadMetricSet();
				TIntArrayList[] refs = new TIntArrayList[CityBlocks.STREET_TYPE.index + 1];
				TIntArrayList[] refsToCities = new TIntArrayList[CityBlocks.STREET_TYPE.index + 1];
				for (int i = 0; i < refs.length; i++) {
					refs[i] = new TIntArrayList();
					refsToCities[i] = new TIntArrayList();
				}

//				LOG.info("Searched address structure in " + (System.currentTimeMillis() - time) + "ms. Found " + loffsets.size()
//						+ " subtress");
				for (int j = 0; j < loffsets.size(); j++) {
					long fp = indexOffset + loffsets.get(j);
					codedIS.seek(fp);
					long len = codedIS.readRawVarint32();
					long oldLim = codedIS.pushLimitLong((long) len);
					QueryToken.Prefix matchedPrefix = null;
					if (queryToken != null) {
						for (QueryToken.Prefix prefix : queryToken.prefixes) {
							if (prefix.offset() == loffsets.get(j)) {
								matchedPrefix = prefix;
								break;
							}
						}
					}
					boolean suffixDictionaryInitialized = false;
					List<String> suffixDictionary = null;
					QueryToken.SuffixMask suffixMask = null;
					if (queryToken != null && matchedPrefix != null) {
						suffixMask = queryToken.new SuffixMask(matchedPrefix);
					}
					int stag = 0;
					boolean emptySuffixes = false;
					loopAtoms: do {
						int st = codedIS.readTag();
						stag = WireFormat.getTagFieldNumber(st);
						if (stag == AddressNameIndexData.SUFFIXESDICTIONARY_FIELD_NUMBER) {
							if (suffixDictionary == null) {
								suffixDictionary = new ArrayList<>();
							}
							String encodedSuffix = codedIS.readString();
							if (SearchAlgorithms.OLD_EMPTY_SUFFIX_DICTIONARY_SENTINEL.equals(encodedSuffix)) {
								emptySuffixes = true;
								continue;
							}
							
							String previousSuffix = suffixDictionary.isEmpty() ? null : suffixDictionary.get(suffixDictionary.size() - 1);
							String decodedSuffix = SearchAlgorithms.nameIndexDecodeDictionarySuffix(previousSuffix, encodedSuffix);
							suffixDictionary.add(decodedSuffix);
						} else if (stag == AddressNameIndexData.ATOM_FIELD_NUMBER) {
							if (emptySuffixes || (suffixDictionary  != null && suffixDictionary.size() == 1
									&& suffixDictionary.get(0).equals(SearchAlgorithms.EMPTY_SUFFIX_DICTIONARY_SENTINEL))) {
								if (matchedPrefix != null && queryToken != null && !queryToken.matchFullPrefix(matchedPrefix.key())) {
									codedIS.skipRawBytes(codedIS.getBytesUntilLimit());
									break loopAtoms;
								}
							}
							if (!suffixDictionaryInitialized && suffixMask != null) {
								suffixMask.setDictionary(suffixDictionary);
								suffixDictionaryInitialized = true;
							}
							long slen = codedIS.readRawVarint32();
							long soldLim = codedIS.pushLimitLong((long) slen);
							readAddressNameData(req, refs, refsToCities, fp, suffixMask);
							codedIS.popLimit(soldLim);
						} else if (stag != 0) {
							skipUnknownField(st);
						}
					} while (stag != 0 && !req.isCancelled());

					codedIS.popLimit(oldLim);
					if (req.isCancelled()) {
						req.endSubSearchStats(subStart, BinaryMapIndexReaderStats.BinaryMapIndexReaderApiName.ADDRESS_BY_NAME,
								BinaryMapIndexReaderStats.BinaryMapIndexReaderSubApiName.ADDRESS_NAME_INDEX, map.getFile().getName(), codedIS.getBytesCounter() - bytes);
						return;
					}
				}
				req.endSubSearchStats(subStart, BinaryMapIndexReaderStats.BinaryMapIndexReaderApiName.ADDRESS_BY_NAME,
						BinaryMapIndexReaderStats.BinaryMapIndexReaderSubApiName.ADDRESS_NAME_REFERENCES, map.getFile().getName(), codedIS.getBytesCounter() - bytes);


				for (CityBlocks block : typeFilter) {
					if (req.isCancelled()) {
						break;
					}
					TIntArrayList list = refs[block.index];
					TIntArrayList listCities = refsToCities[block.index];
					if (block == CityBlocks.STREET_TYPE) {
						Map<Integer, City> streetGroups = new HashMap<>();
						TIntArrayList sortedCities = new TIntArrayList(listCities);
						sortedCities.sort();
						for (int j = 0; j < sortedCities.size() && !req.isCancelled(); j++) {
							int offset = sortedCities.get(j);
							if (j > 0 && offset == sortedCities.get(j - 1)) {
								continue;
							}
							codedIS.seek(offset);
							long len = codedIS.readRawVarint32();
							long old = codedIS.pushLimitLong((long) len);
							City obj = readCityHeader(req, null, offset, reg.attributeTagsTable);
							codedIS.popLimit(old);
							streetGroups.put(offset, obj);
						}
						for (int j = 0; j < list.size(); j++) {
							streetGroups.put(list.get(j), streetGroups.get(listCities.get(j)));
						}
						list.sort();
						for (int j = 0; j < list.size() && !req.isCancelled(); j++) {
							int offset = list.get(j);
							if (j > 0 && offset == list.get(j - 1)) {
								continue;
							}
							City obj = streetGroups.get(offset);
							if (obj != null) {
								codedIS.seek(offset);
								if (metrics != null) metrics.beginLoadObject(codedIS);
								
								long len = codedIS.readRawVarint32();
								long old = codedIS.pushLimitLong((long) len);
								LatLon l = obj.getLocation();
								Street s = new Street(obj);
								s.setFileOffset(offset);
								long decodeStartNs = metrics == null ? 0 : System.nanoTime();
								readStreet(s, null, false, MapUtils.get31TileNumberX(l.getLongitude()) >> 7,
										MapUtils.get31TileNumberY(l.getLatitude()) >> 7, obj.isPostcode() ? obj.getName() : null,
										reg.attributeTagsTable);
								if (metrics != null) {
									metrics.decodeTimeNs += System.nanoTime() - decodeStartNs;
									metrics.objectsLoaded++;
								}
								publishRawData(req, s);
								long matcherStartNs = metrics == null ? 0 : System.nanoTime();
								boolean matches = stringMatcher.matches(s.getName());
								if (!matches) {
									for (String n : s.getOtherNames()) {
										matches = stringMatcher.matches(n);
										if (matches) {
											break;
										}
									}
								}
								if (metrics != null) metrics.matcherTimeNs += System.nanoTime() - matcherStartNs;
								if (matches) {
									req.publish(s);
									if (metrics != null) metrics.matchedObjectsLoaded++;
								}
								codedIS.popLimit(old);
								if (metrics != null) metrics.endLoadObject(codedIS);
							}
						}
					} else {
						list.sort();
						TIntSet published = new TIntHashSet();
						for (int j = 0; j < list.size() && !req.isCancelled(); j++) {
							int offset = list.get(j);
							if (j > 0 && offset == list.get(j - 1)) {
								continue;
							}
							codedIS.seek(offset);
							if (metrics != null) metrics.beginLoadObject(codedIS);
							
							long len = codedIS.readRawVarint32();
							long old = codedIS.pushLimitLong((long) len);
							long decodeStartNs = metrics == null ? 0 : System.nanoTime();
							City obj = readCityHeader(req, cityPostcodeMatcher, list.get(j), reg.attributeTagsTable);
							if (metrics != null) {
								metrics.decodeTimeNs += System.nanoTime() - decodeStartNs;
								metrics.objectsLoaded++;
							}
							publishRawData(req, obj);
							if (obj != null && !published.contains(offset)) {
								req.publish(obj);
								published.add(offset);
								if (metrics != null) metrics.matchedObjectsLoaded++;
							}
							codedIS.popLimit(old);
							if (metrics != null) metrics.endLoadObject(codedIS);
						}
					}
				}
//				LOG.info("Whole address search by name is done in " + (System.currentTimeMillis() - time) + "ms. Found "
//						+ req.getSearchResults().size());
				req.endSubSearchStats(subStart, BinaryMapIndexReaderStats.BinaryMapIndexReaderApiName.ADDRESS_BY_NAME,
						BinaryMapIndexReaderStats.BinaryMapIndexReaderSubApiName.ADDRESS_NAME_OBJECTS, map.getFile().getName(), codedIS.getBytesCounter() - bytes, metrics);
				return;
			default:
				skipUnknownField(t);
				break;
			}
		}

	}
	
	protected List<PrefixNameValue> readNameIndex(NameIndexReader nameIndex) throws IOException {
		List<PrefixNameValue> res = null;
		while (true) {
			int t = codedIS.readTag();
			int tag = WireFormat.getTagFieldNumber(t);
			switch (tag) {
			case 0:
				return res;
			case OsmandOdb.OsmAndAddressIndex.NAMEINDEX_FIELD_NUMBER:
				long length = readInt();
				long oldLimit = codedIS.pushLimitLong((long) length);
				res = readNameIndexInternal(nameIndex);
				codedIS.popLimit(oldLimit);
				return res;
			default:
				skipUnknownField(t);
				break;
			}
		}
	}
	
	protected List<PrefixNameValue> readNameIndexInternal(NameIndexReader pi) throws IOException {
		List<PrefixNameValue> res = null;
		TLongArrayList loffsets = pi.readAll() ? null : new TLongArrayList();
		int ind = -1;
		while (true) {
			int t = codedIS.readTag();
			int tag = WireFormat.getTagFieldNumber(t);
			switch (tag) {
			case 0:
				return res;
			case OsmAndAddressNameIndexData.TABLE_FIELD_NUMBER :
				long length = readInt();
				long oldLimit = codedIS.pushLimitLong((long) length);
				pi.setTablePointer(codedIS.getTotalBytesRead());
				pi.readTableBytes(length);
				map.readNameIndexInspector(null, pi);
				codedIS.popLimit(oldLimit);
				break;
			case OsmAndAddressNameIndexData.COMMONSTATS_FIELD_NUMBER:
				length = codedIS.readRawVarint32();
				oldLimit = codedIS.pushLimitLong(length);
				if (pi.getCommonStats() != null) {
					codedIS.skipRawBytes(codedIS.getBytesUntilLimit());
				} else {
					pi.readTableBytes(length);
					CommonIndexedStats stat = OsmandOdb.CommonIndexedStats.parseFrom(codedIS);
					pi.setCommonIndexed(stat);
				}
				codedIS.popLimit(oldLimit);
				break;
			case OsmAndAddressNameIndexData.ATOM_FIELD_NUMBER :
				long shift = codedIS.getTotalBytesRead();
				if (ind == -1 && loffsets != null) {
					res = pi.getAtomsToLoad(loffsets);
					loffsets.sort();
					ind = 0;
				}
				if (loffsets != null) {
					if (ind >= loffsets.size()) {
						codedIS.skipRawBytes(codedIS.getBytesUntilLimit());
						break;
					} else if (loffsets.get(ind) != shift) {
						long skip = loffsets.get(ind) - shift;
						pi.skipAtomsBytes(skip);
						codedIS.skipRawBytes(skip);
						shift = codedIS.getTotalBytesRead();
					}
					ind++;
				}
				int len = codedIS.readRawVarint32();
				oldLimit = codedIS.pushLimitLong((long) len);
				pi.readAtomsBytes(len);
				PrefixNameValue prefix = pi.isCacheRawBlocks() ? pi.addData(codedIS.readRawBytes(len), shift)
						: pi.addData(AddressNameIndexData.parseFrom(codedIS), shift);
				if (res != null) {
					res.add(prefix);
				}
				codedIS.popLimit(oldLimit);
				break;

			default:
				skipUnknownField(t);
				break;
			}
		}
	}

	private void readAddressNameData(SearchRequest<MapObject> req, TIntArrayList[] refs,
			TIntArrayList[] refsToCities, long fp, QueryToken.SuffixMask suffixMask) throws IOException {
		TIntArrayList toAdd = null;
		TIntArrayList toAddCity = null;
		int shiftindex = 0;
		int shiftcityindex = 0;
		boolean add = true; 
		boolean matched = false;
		boolean noBisetIndex = true;
		int maskIndex = 0;
		while (true) {
			if (req.isCancelled()) {
				return;
			}
			int t = codedIS.readTag();
			int tag = WireFormat.getTagFieldNumber(t);
			if(tag == 0 || tag == AddressNameIndexDataAtom.SHIFTTOINDEX_FIELD_NUMBER) {
				if (suffixMask != null && suffixMask.shouldPassThrough() || noBisetIndex) {
					// intermediate version ignore 
					matched = true;
				}
				if (toAdd != null && add && matched) {
					if (shiftindex != 0) {
						toAdd.add(shiftindex);
					}
					if (shiftcityindex != 0) {
						toAddCity.add(shiftcityindex);
					}
				}
			}
			switch (tag) {
			case 0:
				return;
			case AddressNameIndexDataAtom.SUFFIXESBITSETINDEX_FIELD_NUMBER:
				noBisetIndex = false;
				int mask = codedIS.readUInt32();
				if (!matched && suffixMask != null && suffixMask.isMatched(maskIndex, mask)) {
					matched = true;
				}
				maskIndex++;
				break;
			case AddressNameIndexDataAtom.SHIFTTOCITYINDEX_FIELD_NUMBER:
				if (toAddCity != null) {
					shiftcityindex = (int) (fp - codedIS.readInt32());
				}
				break;
			case AddressNameIndexDataAtom.XY16_FIELD_NUMBER:
				int in32 = codedIS.readInt32();
				int x16 = (in32 >>> 16) << 15;
				int y16 = (in32 & ((1 << 16) - 1)) << 15;
				add = !req.isBboxSpecified() || req.contains(x16, y16, x16, y16);
				break;
			case AddressNameIndexDataAtom.SHIFTTOINDEX_FIELD_NUMBER:
				shiftindex = (int) (fp - codedIS.readInt32());
				break;
			case AddressNameIndexDataAtom.TYPE_FIELD_NUMBER:
				int type = codedIS.readInt32();
				if (type >= 0 && type < refs.length) {
					toAdd = refs[type];
					toAddCity = refsToCities[type];
				}
				break;
			default:
				skipUnknownField(t);
				break;
			}
		}
	}

	private <T> void publishRawData(SearchRequest<T> resultMatcher, T obj) {
		if (resultMatcher != null && obj != null) {
			resultMatcher.collectRawData(obj);
		}
	}
}
