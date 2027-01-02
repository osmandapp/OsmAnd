package net.osmand.plus.download.ui;

import android.graphics.PointF;

import androidx.annotation.NonNull;

import net.osmand.binary.BinaryMapDataObject;
import net.osmand.data.RotatedTileBox;
import net.osmand.map.OsmandRegions;

import java.util.ArrayList;
import java.util.List;

public class RegionBorder {

	private final List<BinaryMapDataObject> polygons;
	private final List<Boolean> inwardOnRight = new ArrayList<>();

	public RegionBorder(@NonNull List<BinaryMapDataObject> polygons) {
		this.polygons = polygons;
		for (BinaryMapDataObject polygon : polygons) {
			inwardOnRight.add(isClockwise(polygon) != isHole(polygon));
		}
	}

	public boolean contains31(int x31, int y31) {
		boolean inside = false;
		for (BinaryMapDataObject polygon : polygons) {
			inside ^= OsmandRegions.contain(polygon, x31, y31);
		}
		return inside;
	}

	public float getDepth(@NonNull RotatedTileBox tileBox) {
		double distance = Double.MAX_VALUE;
		for (BinaryMapDataObject polygon : polygons) {
			float[] ring = project(polygon, tileBox);
			for (int i = 2; i < ring.length; i += 2) {
				distance = Math.min(distance, getDistance(ring[i - 2], ring[i - 1], ring[i], ring[i + 1]));
			}
		}
		return (float) (contains31(tileBox.getCenter31X(), tileBox.getCenter31Y()) ? distance : -distance);
	}

	@NonNull
	public PointF getShift(@NonNull RotatedTileBox tileBox, float radius, float maxShift) {
		double sumX = 0;
		double sumY = 0;
		double sum = 0;
		double nearest = radius;
		for (int p = 0; p < polygons.size(); p++) {
			float[] ring = project(polygons.get(p), tileBox);
			int side = inwardOnRight.get(p) ? 1 : -1;
			for (int i = 2; i < ring.length; i += 2) {
				float x1 = ring[i - 2];
				float y1 = ring[i - 1];
				float dx = ring[i] - x1;
				float dy = ring[i + 1] - y1;
				double distance = getDistance(x1, y1, ring[i], ring[i + 1]);
				double length = Math.hypot(dx, dy);
				if (distance >= radius || length == 0) {
					continue;
				}
				double weight = getLengthInRadius(x1, y1, dx, dy, length, radius) * (radius - distance);
				sumX -= side * weight * dy / length;
				sumY += side * weight * dx / length;
				sum += weight;
				nearest = Math.min(nearest, distance);
			}
		}
		if (sum == 0) {
			return new PointF();
		}
		boolean inside = contains31(tileBox.getCenter31X(), tileBox.getCenter31Y());
		double closeness = inside ? 1 - nearest / radius : 1;
		double shift = maxShift * closeness * closeness * (3 - 2 * closeness) / sum;
		return new PointF((float) (sumX * shift), (float) (sumY * shift));
	}

	@NonNull
	private float[] project(@NonNull BinaryMapDataObject polygon, @NonNull RotatedTileBox tileBox) {
		int count = polygon.getPointsLength();
		float[] ring = new float[count * 2];
		for (int i = 0; i < count; i++) {
			int x31 = polygon.getPoint31XTile(i);
			int y31 = polygon.getPoint31YTile(i);
			ring[i * 2] = tileBox.getPixXFrom31(x31, y31) - tileBox.getCenterPixelX();
			ring[i * 2 + 1] = tileBox.getPixYFrom31(x31, y31) - tileBox.getCenterPixelY();
		}
		return ring;
	}

	private double getDistance(float x1, float y1, float x2, float y2) {
		float dx = x2 - x1;
		float dy = y2 - y1;
		float squaredLength = dx * dx + dy * dy;
		float position = squaredLength == 0 ? 0 : -(x1 * dx + y1 * dy) / squaredLength;
		position = Math.max(0, Math.min(1, position));
		return Math.hypot(x1 + position * dx, y1 + position * dy);
	}

	private double getLengthInRadius(float x1, float y1, float dx, float dy, double length, float radius) {
		double middle = -(x1 * dx + y1 * dy) / length;
		double distance = (x1 * dy - y1 * dx) / length;
		double half = Math.sqrt(Math.max(0, radius * radius - distance * distance));
		return Math.max(0, Math.min(length, middle + half) - Math.max(0, middle - half));
	}

	private boolean isClockwise(@NonNull BinaryMapDataObject polygon) {
		double area = 0;
		int count = polygon.getPointsLength();
		double x0 = polygon.getPoint31XTile(0);
		double y0 = polygon.getPoint31YTile(0);
		for (int i = 1; i < count; i++) {
			area += (polygon.getPoint31XTile(i - 1) - x0) * (polygon.getPoint31YTile(i) - y0)
					- (polygon.getPoint31XTile(i) - x0) * (polygon.getPoint31YTile(i - 1) - y0);
		}
		return area > 0;
	}

	private boolean isHole(@NonNull BinaryMapDataObject polygon) {
		boolean hole = false;
		for (BinaryMapDataObject other : polygons) {
			hole ^= other != polygon
					&& OsmandRegions.contain(other, polygon.getPoint31XTile(0), polygon.getPoint31YTile(0));
		}
		return hole;
	}
}
