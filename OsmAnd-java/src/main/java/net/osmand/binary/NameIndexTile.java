package net.osmand.binary;

import net.osmand.search.core.HashQuadTree;

public record NameIndexTile(long id) {

	public static final int ZOOM = 12;

	public static NameIndexTile of(int x16, int y16, int[] bbox31) {
		int zoom = ZOOM;
		int x = x16 >> (16 - ZOOM);
		int y = y16 >> (16 - ZOOM);
		if (bbox31 != null) {
			int diff = (bbox31[0] ^ Math.max(bbox31[0], bbox31[2])) | (bbox31[1] ^ Math.max(bbox31[1], bbox31[3]));
			zoom = Math.max(0, Math.min(Integer.numberOfLeadingZeros(diff) - 1, ZOOM));
			x = bbox31[0] >>> (31 - zoom);
			y = bbox31[1] >>> (31 - zoom);
		}
		return new NameIndexTile(HashQuadTree.encodeTileId(zoom, x, y) << 5 | zoom);
	}

	public int zoom() {
		return (int) (id & 31);
	}

	public long morton() {
		return id >>> 5;
	}

	public NameIndexTile parent(int zoom) {
		return new NameIndexTile(morton() >>> 2 * (zoom() - zoom) << 5 | zoom);
	}
}
