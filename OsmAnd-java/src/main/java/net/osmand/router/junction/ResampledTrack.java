package net.osmand.router.junction;

import net.osmand.data.LatLon;
import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * A track resampled every {@link #STEP} metres, to tell a walker where they are on it and what comes next. GPX files
 * have very uneven point spacing (1 m to 200 m): resampling makes the angle and slope measures independent of it.
 */
public class ResampledTrack {

	/** Metres between samples. */
	public static final double STEP = 10;
	/** Samples on each side of a point used to measure the direction change there (3 x 10 m = 30 m). */
	private static final int TURN_HALF_WINDOW = 3;
	/** Degrees: smaller direction changes are ordinary bends of a path, not worth announcing. */
	private static final double TURN_MIN_ANGLE = 35;
	/** Metres over which the grade is measured: shorter windows follow the elevation noise of GPX files. */
	private static final double SLOPE_WINDOW = 100;
	/** Metres: a climb, descent or flat part must last at least this long to be announced. */
	private static final double SLOPE_MIN_LENGTH = 150;
	/** Percent: below this grade the way is considered flat. */
	private static final double SLOPE_MIN_GRADE = 4;
	/** Metres: named track points further from the track (a hotel off the path) are left out. */
	private static final double NAMED_POINT_MAX_DISTANCE = 200;

	/** Where a point is relative to the track. */
	public static class Projection {
		/** Metres along the track from its start. */
		public final double along;
		/** Metres from the track. */
		public final double distance;
		/** Nearest point of the track. */
		public final LatLon point;
		/** Direction of the track there, in degrees. */
		public final double bearing;

		Projection(double along, double distance, LatLon point, double bearing) {
			this.along = along;
			this.distance = distance;
			this.point = point;
			this.bearing = bearing;
		}
	}

	/** A bend of the track, at its sharpest point. */
	public static class Turn {
		/** Metres along the track. */
		public final double along;
		/** Degrees, positive to the right. */
		public final double angle;

		Turn(double along, double angle) {
			this.along = along;
			this.angle = angle;
		}
	}

	/** Where the track starts to climb, to go down or to be flat, for at least {@link #SLOPE_MIN_LENGTH} metres. */
	public static class SlopeChange {
		/** Metres along the track. */
		public final double along;
		/** 1 climb, -1 descent, 0 flat. */
		public final int direction;
		/** Average grade in percent, and length in metres, of the climb or descent; 0 when flat. */
		public final double grade;
		public final double length;

		SlopeChange(double along, int direction, double grade, double length) {
			this.along = along;
			this.direction = direction;
			this.grade = grade;
			this.length = length;
		}
	}

	/** A named point of the track (a waypoint near it). */
	public static class NamedPoint {
		public final String name;
		/** Metres along the track. */
		public final double along;

		NamedPoint(String name, double along) {
			this.name = name;
			this.along = along;
		}
	}

	private final double[] lat;
	private final double[] lon;
	/** NaN where unknown. */
	private final double[] ele;
	private final int size;
	private final double length;
	private final List<NamedPoint> namedPoints = new ArrayList<>();

	/**
	 * @param points    the track
	 * @param waypoints its waypoints: the named ones near the track become {@link #getNextNamedPoint named points}
	 */
	public ResampledTrack(List<WptPt> points, List<WptPt> waypoints) {
		int capacity = 2;
		double total = 0;
		for (int i = 1; i < points.size(); i++) {
			total += distance(points.get(i - 1), points.get(i));
		}
		capacity += (int) (total / STEP);
		lat = new double[capacity];
		lon = new double[capacity];
		ele = new double[capacity];
		int n = 0;
		double walked = 0;
		double nextSample = 0;
		WptPt prev = null;
		for (WptPt p : points) {
			if (prev == null) {
				lat[0] = p.getLatitude();
				lon[0] = p.getLongitude();
				ele[0] = p.getEle();
				n = 1;
				nextSample = STEP;
			} else {
				double d = distance(prev, p);
				while (d > 0 && nextSample <= walked + d && n < capacity) {
					double k = (nextSample - walked) / d;
					lat[n] = prev.getLatitude() + k * (p.getLatitude() - prev.getLatitude());
					lon[n] = prev.getLongitude() + k * (p.getLongitude() - prev.getLongitude());
					ele[n] = interpolate(prev.getEle(), p.getEle(), k);
					n++;
					nextSample += STEP;
				}
				walked += d;
			}
			prev = p;
		}
		size = n;
		length = walked;
		for (WptPt w : waypoints) {
			if (!Algorithms.isEmpty(w.getName()) && size > 1) {
				Projection p = project(w.getLatitude(), w.getLongitude());
				if (p.distance <= NAMED_POINT_MAX_DISTANCE) {
					namedPoints.add(new NamedPoint(w.getName(), p.along));
				}
			}
		}
	}

	/** A path without elevation, given as {lat, lon} points: the way a user walks without track. */
	ResampledTrack(List<double[]> path) {
		this(toPoints(path), new ArrayList<>());
	}

	private static List<WptPt> toPoints(List<double[]> path) {
		List<WptPt> points = new ArrayList<>(path.size());
		for (double[] p : path) {
			points.add(new WptPt(p[0], p[1]));
		}
		return points;
	}

	/** Metres. */
	public double getLength() {
		return length;
	}

	/** Number of samples; a track of less than two has no direction and nothing to describe. */
	public int size() {
		return size;
	}

	public double getLatitude(int i) {
		return lat[i];
	}

	public double getLongitude(int i) {
		return lon[i];
	}

	/** Metres along the track of a sample. */
	public double getAlong(int i) {
		return i * STEP;
	}

	/** Index of the sample at or just before a distance along the track, within the track. */
	public int indexAt(double along) {
		return Math.max(0, Math.min(size - 1, (int) Math.floor(along / STEP)));
	}

	/** Metres from the nearest sample. */
	public double getDistance(double lat, double lon) {
		double min = Double.MAX_VALUE;
		for (int i = 0; i < size; i++) {
			min = Math.min(min, MapUtils.getDistance(this.lat[i], this.lon[i], lat, lon));
		}
		return min;
	}

	/** Where a point is relative to the track. */
	public Projection project(double lat, double lon) {
		return project(lat, lon, 0, size - 1);
	}

	/** Where a point is relative to the part of the track between two samples. */
	public Projection project(double lat, double lon, int first, int last) {
		double best = Double.MAX_VALUE;
		int index = first;
		for (int i = first; i <= last; i++) {
			double d = MapUtils.getDistance(this.lat[i], this.lon[i], lat, lon);
			if (d < best) {
				best = d;
				index = i;
			}
		}
		int a = Math.max(first, index - 1);
		int b = Math.min(last, index + 1);
		if (a == b) {
			return new Projection(getAlong(a), best, new LatLon(this.lat[a], this.lon[a]), 0);
		}
		LatLon point = MapUtils.getProjection(lat, lon, this.lat[a], this.lon[a], this.lat[b], this.lon[b]);
		double distance = MapUtils.getDistance(point.getLatitude(), point.getLongitude(), lat, lon);
		double along = getAlong(a) + MapUtils.getDistance(this.lat[a], this.lon[a], point.getLatitude(), point.getLongitude());
		return new Projection(along, distance, point, bearing(a, b));
	}

	/** Direction of the track from sample a to sample b, in degrees. */
	public double bearing(int a, int b) {
		return MapUtils.getInitialBearing(lat[a], lon[a], lat[b], lon[b]);
	}

	/**
	 * The first bend of at least {@link #TURN_MIN_ANGLE} after a distance along the track, at its sharpest point: at
	 * each sample, the direction of the 30 m before is compared with the 30 m after. Null if none.
	 */
	public Turn getNextTurn(double from) {
		int start = (int) Math.ceil(from / STEP) + TURN_HALF_WINDOW;
		for (int i = start; i < size - TURN_HALF_WINDOW; i++) {
			double angle = turnAngle(i);
			if (Math.abs(angle) >= TURN_MIN_ANGLE) {
				int bend = i;
				for (int j = i + 1; j < Math.min(size - TURN_HALF_WINDOW, i + 2 * TURN_HALF_WINDOW); j++) {
					double a = turnAngle(j);
					if (Math.abs(a) > Math.abs(angle)) {
						bend = j;
						angle = a;
					}
				}
				return new Turn(getAlong(bend), angle);
			}
		}
		return null;
	}

	private double turnAngle(int i) {
		return MapUtils.degreesDiff(bearing(i, i + TURN_HALF_WINDOW), bearing(i - TURN_HALF_WINDOW, i));
	}

	/**
	 * The next place where the slope changes (climb, flat, descent) and keeps the new class for at least
	 * {@link #SLOPE_MIN_LENGTH} metres, so that small bumps are left out. Null if none or the elevation is unknown.
	 */
	public SlopeChange getNextSlopeChange(double from) {
		int start = (int) Math.ceil(from / STEP);
		Integer current = slopeClass(start);
		if (current == null) {
			return null;
		}
		int minSteps = (int) (SLOPE_MIN_LENGTH / STEP);
		int window = (int) (SLOPE_WINDOW / STEP);
		for (int i = start + 1; i < size; i++) {
			Integer c = slopeClass(i);
			if (c == null) {
				return null;
			}
			if (c.equals(current)) {
				continue;
			}
			int end = i;
			while (end + 1 < size && c.equals(slopeClass(end + 1))) {
				end++;
			}
			if (end - i < minSteps) {
				continue;
			}
			if (c == 0) {
				return new SlopeChange(getAlong(i), 0, 0, 0);
			}
			int last = Math.min(size - 1, end + window);
			double len = getAlong(last) - getAlong(i);
			double grade = Math.abs(ele[last] - ele[i]) * 100 / len;
			return new SlopeChange(getAlong(i), c, grade, len);
		}
		return null;
	}

	/** Grade class over the next {@link #SLOPE_WINDOW} metres: 1 climb, -1 descent, 0 flat, null unknown. */
	private Integer slopeClass(int i) {
		int j = i + (int) (SLOPE_WINDOW / STEP);
		if (j >= size || Double.isNaN(ele[i]) || Double.isNaN(ele[j])) {
			return null;
		}
		double grade = (ele[j] - ele[i]) * 100 / SLOPE_WINDOW;
		return grade >= SLOPE_MIN_GRADE ? 1 : grade <= -SLOPE_MIN_GRADE ? -1 : 0;
	}

	/** The first named point more than one step after a distance along the track, null if none. */
	public NamedPoint getNextNamedPoint(double from) {
		NamedPoint next = null;
		for (NamedPoint p : namedPoints) {
			if (p.along > from + STEP && (next == null || p.along < next.along)) {
				next = p;
			}
		}
		return next;
	}

	private static double distance(WptPt a, WptPt b) {
		return MapUtils.getDistance(a.getLatitude(), a.getLongitude(), b.getLatitude(), b.getLongitude());
	}

	private static double interpolate(double a, double b, double k) {
		return Double.isNaN(a) || Double.isNaN(b) ? Double.NaN : a + k * (b - a);
	}
}
