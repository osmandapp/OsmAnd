package net.osmand.data;

import com.vividsolutions.jts.algorithm.MinimumDiameter;
import com.vividsolutions.jts.geom.Coordinate;
import com.vividsolutions.jts.geom.Geometry;
import com.vividsolutions.jts.geom.GeometryFactory;
import com.vividsolutions.jts.geom.Point;
import com.vividsolutions.jts.geom.Polygon;
import com.vividsolutions.jts.simplify.DouglasPeuckerSimplifier;

import net.osmand.util.MapUtils;

/**
 * The outline of a place (park, square, car park...) as a blind walker may want it described: its shape when it is
 * clear, its size, and the side of it where a point is. Tried on about 330 parks, squares, cemeteries and car parks
 * of a city district and a small town.
 */
public class PlaceOutline {

	public enum Shape {
		ROUND, OVAL, TRIANGLE, SQUARE, RECTANGLE, FOUR_SIDES, FIVE_SIDES, SIX_SIDES,
		/** No clear shape: only the size is worth telling. */
		IRREGULAR
	}

	/** Square metres: a smaller outline is not worth describing. */
	private static final double MIN_AREA = 100;
	/** Roundness (4 pi area / perimeter²) above which the outline is a circle or an oval. */
	private static final double ROUND = 0.85;
	/** Area over convex hull area below which the outline has deep notches: irregular. */
	private static final double CONVEX = 0.85;
	/** Simplification tolerance, as a share of the square root of the area: small bends are not corners. */
	private static final double SIMPLIFY = 0.06;
	/** Degrees: a vertex with a wider interior angle is nearly flat, not a corner. */
	private static final double FLAT_ANGLE = 155;
	/** Degrees: the corners of a rectangle are within this of a right angle. */
	private static final double RIGHT_ANGLE_TOLERANCE = 15;
	/** Length over width: elongated from 2, a square below 1.25, a circle below 1.3. */
	private static final double ELONGATED = 2;
	private static final double SQUARE = 1.25;
	private static final double CIRCLE = 1.3;
	/** Metres per degree of latitude, and of longitude at the equator: precise enough over a place. */
	private static final double METRES_PER_LAT_DEGREE = 110540;
	private static final double METRES_PER_LON_DEGREE = 111320;

	private final GeometryFactory factory = new GeometryFactory();
	private final double originLat;
	private final double originLon;
	private final Polygon polygon;
	private final double length;
	private final double width;
	private final double axis;

	/**
	 * @param outer the outline, as {x0, y0, x1, y1...} in 31-bit tile coordinates, closed or not
	 */
	public PlaceOutline(int[] outer) {
		originLat = MapUtils.get31LatitudeY(outer[1]);
		originLon = MapUtils.get31LongitudeX(outer[0]);
		int n = outer.length / 2;
		boolean closed = n > 1 && outer[0] == outer[2 * n - 2] && outer[1] == outer[2 * n - 1];
		Coordinate[] ring = new Coordinate[closed ? n : n + 1];
		for (int i = 0; i < n; i++) {
			ring[i] = toMetres(MapUtils.get31LatitudeY(outer[2 * i + 1]), MapUtils.get31LongitudeX(outer[2 * i]));
		}
		ring[ring.length - 1] = ring[0];
		polygon = ring.length >= 4 ? factory.createPolygon(ring) : factory.createPolygon((Coordinate[]) null);
		// The rectangle of smallest width around the outline: for the convex places described, the same as the one
		// of smallest area to within a few percent
		Geometry rectangle = polygon.isEmpty() ? null : MinimumDiameter.getMinimumRectangle(polygon);
		Coordinate[] c = rectangle instanceof Polygon ? rectangle.getCoordinates() : null;
		if (c != null && c.length >= 3) {
			double side1 = c[0].distance(c[1]);
			double side2 = c[1].distance(c[2]);
			Coordinate a = side1 >= side2 ? c[0] : c[1];
			Coordinate b = side1 >= side2 ? c[1] : c[2];
			length = Math.max(side1, side2);
			width = Math.min(side1, side2);
			double bearing = Math.toDegrees(Math.atan2(b.x - a.x, b.y - a.y));
			axis = (bearing % 180 + 180) % 180;
		} else {
			length = 0;
			width = 0;
			axis = 0;
		}
	}

	/** Square metres. */
	public double getArea() {
		return polygon.getArea();
	}

	/** Metres, sides of the smallest rectangle around the outline. */
	public double getLength() {
		return length;
	}

	public double getWidth() {
		return width;
	}

	/** Degrees, 0 to 180, direction of the long side: 0 north-south, 90 east-west. */
	public double getAxis() {
		return axis;
	}

	/** Length over width, 0 for a degenerate outline. */
	public double getElongation() {
		return width > 0 ? length / Math.max(width, 1) : 0;
	}

	/** Whether the place is clearly longer than wide, worth telling with its shape. */
	public boolean isElongated() {
		return getElongation() >= ELONGATED;
	}

	/** The shape, or null when the outline is too small to be described. */
	public Shape getShape() {
		double area = getArea();
		if (area < MIN_AREA) {
			return null;
		}
		double elongation = getElongation();
		double round = 4 * Math.PI * area / Math.pow(polygon.getLength(), 2);
		if (round > ROUND) {
			return elongation < CIRCLE ? Shape.ROUND : Shape.OVAL;
		}
		if (area / polygon.convexHull().getArea() < CONVEX) {
			return Shape.IRREGULAR;
		}
		Geometry simplified = DouglasPeuckerSimplifier.simplify(polygon.getExteriorRing(), SIMPLIFY * Math.sqrt(area));
		Coordinate[] ring = simplified.getCoordinates();
		int corners = 0;
		boolean allRight = true;
		int n = ring.length - 1;
		for (int i = 0; i < n; i++) {
			double angle = interiorAngle(ring[(i - 1 + n) % n], ring[i], ring[(i + 1) % n]);
			if (!Double.isNaN(angle) && angle < FLAT_ANGLE) {
				corners++;
				allRight &= Math.abs(angle - 90) <= RIGHT_ANGLE_TOLERANCE;
			}
		}
		switch (corners) {
			case 3:
				return Shape.TRIANGLE;
			case 4:
				return !allRight ? Shape.FOUR_SIDES : elongation < SQUARE ? Shape.SQUARE : Shape.RECTANGLE;
			case 5:
				return Shape.FIVE_SIDES;
			case 6:
				return Shape.SIX_SIDES;
			default:
				return Shape.IRREGULAR;
		}
	}

	/**
	 * Side of the outline where a point is, seen from its centre: 0 north, 1 north-east, 2 east... 7 north-west.
	 */
	public int getSide(double lat, double lon) {
		if (polygon.isEmpty()) {
			return 0;
		}
		Point centre = polygon.getCentroid();
		Coordinate p = toMetres(lat, lon);
		double bearing = Math.toDegrees(Math.atan2(p.x - centre.getX(), p.y - centre.getY()));
		return (int) Math.round(((bearing % 360) + 360) % 360 / 45) % 8;
	}

	/** Metres east (x) and north (y) of the first point of the outline. */
	private Coordinate toMetres(double lat, double lon) {
		return new Coordinate((lon - originLon) * METRES_PER_LON_DEGREE * Math.cos(Math.toRadians(originLat)),
				(lat - originLat) * METRES_PER_LAT_DEGREE);
	}

	/** Degrees at b between a and c, NaN when two points are the same. */
	private double interiorAngle(Coordinate a, Coordinate b, Coordinate c) {
		double v1x = a.x - b.x, v1y = a.y - b.y, v2x = c.x - b.x, v2y = c.y - b.y;
		double norm = Math.hypot(v1x, v1y) * Math.hypot(v2x, v2y);
		if (norm == 0) {
			return Double.NaN;
		}
		return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, (v1x * v2x + v1y * v2y) / norm))));
	}
}
