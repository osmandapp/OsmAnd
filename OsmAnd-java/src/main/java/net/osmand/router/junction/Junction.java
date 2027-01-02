package net.osmand.router.junction;

import net.osmand.data.LatLon;
import net.osmand.util.MapUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * A junction met on the way, as a blind walker needs it described: its branches with their direction, the branch the
 * user comes from and the one they take. Directions are given as clock positions by the caller: 12 o'clock straight
 * ahead, 3 o'clock on the right.
 * <p>
 * Built by {@link JunctionLocator}; the wording is done by the application.
 */
public class Junction {

	// Degrees, used by getShape(), tried on 3,000 arrivals at junctions of named streets in a city district and in a
	// small town: about 1 in 9 fits no shape and is then described by its number of branches only.
	/** A branch this close to straight ahead continues the way. */
	private static final double STRAIGHT = 30;
	/** With four branches, the way across may bend a bit more. */
	private static final double STRAIGHT_CROSSING = 35;
	/** A side branch leaves between these angles from straight ahead; beyond, it goes back. */
	private static final double SIDE_MIN = 45;
	private static final double SIDE_MAX = 135;
	/** The side branches of a crossroads, a bit bent, stay within this angle. */
	private static final double CROSSING_SIDE_MAX = 145;
	/** A crossroads has its side branches within this of a right angle; otherwise it is an X. */
	private static final double RIGHT_ANGLE_TOLERANCE = 30;
	/** The way followed bends a little, up to SIDE_MIN, while another one leaves to the side from this angle. */
	private static final double BENT_SIDE_MIN = 60;
	/** The two branches of a fork are ahead, within this of straight, and at least FORK_MIN_GAP apart. */
	private static final double FORK_MAX = 75;
	private static final double FORK_MIN_GAP = 20;
	/** Branches of a goose foot are all ahead, within this of straight (4 branches; 100 for 5 or more). */
	private static final double FAN_MAX = 80;
	private static final double FAN_MAX_MANY = 100;
	/** Five branches or more are a star when no gap between neighbour branches exceeds this share of an even gap. */
	private static final double STAR_MAX_GAP_RATIO = 1.8;
	/**
	 * The only branch within this of straight ahead is told at 12 o'clock, though it bends: a street going on with a
	 * bend of 28 degrees was told at 11 o'clock, and the walker looked for a street on the left. The same angle as the
	 * branch a track takes in JunctionLocator.
	 */
	private static final double GOING_ON_MAX = 40;

	/** A way leaving the junction. */
	public static class Branch {

		private final double bearing;
		private final String name;
		private final String highway;
		private final String footway;
		private final String service;
		private final String ref;
		private final LatLon probe;
		private final String alongStreet;
		private final String leadsTo;

		Branch(double bearing, String name, String highway, String footway, String service, String ref,
		       LatLon probe, String alongStreet, String leadsTo) {
			this.bearing = bearing;
			this.name = name;
			this.highway = highway;
			this.footway = footway;
			this.service = service;
			this.ref = ref;
			this.probe = probe;
			this.alongStreet = alongStreet;
			this.leadsTo = leadsTo;
		}

		/** Direction the branch leaves in, in degrees, measured past the rounded corner of the junction. */
		public double getBearing() {
			return bearing;
		}

		/** Name of the way, null if it has none. */
		public String getName() {
			return name;
		}

		/** OSM highway value, null if unknown. */
		public String getHighway() {
			return highway;
		}

		/** OSM footway value (sidewalk, crossing...), null if none. */
		public String getFootway() {
			return footway;
		}

		/** OSM service value (alley, parking_aisle...), null if none. */
		public String getService() {
			return service;
		}

		/** Road reference (D 12), null if none. */
		public String getRef() {
			return ref;
		}

		/** A point of the way past the junction, where the application reads what the way goes through. */
		public LatLon getProbe() {
			return probe;
		}

		/** For an unnamed way: the named street it runs beside, null if none. */
		public String getAlongStreet() {
			return alongStreet;
		}

		/** For an unnamed way: the first named way it reaches, null if none or if it runs beside a street. */
		public String getLeadsTo() {
			return leadsTo;
		}
	}

	private final long id;
	private final LatLon location;
	private final double distance;
	private final List<Branch> branches;
	private final Branch origin;
	private final Branch taken;
	private final double arrivalBearing;
	private final double departureBearing;
	private final boolean roundabout;
	private final String roundaboutName;

	Junction(long id, LatLon location, double distance, List<Branch> branches, Branch origin, Branch taken, double arrivalBearing,
	         double departureBearing, boolean roundabout, String roundaboutName) {
		this.id = id;
		this.location = location;
		this.distance = distance;
		this.branches = Collections.unmodifiableList(branches);
		this.origin = origin;
		this.taken = taken;
		this.arrivalBearing = arrivalBearing;
		this.departureBearing = departureBearing;
		this.roundabout = roundabout;
		this.roundaboutName = roundaboutName;
	}

	/** Identifies the junction (one of its map nodes), so that it is announced once. */
	public long getId() {
		return id;
	}

	/** Centre of the junction: the node, or the middle of a roundabout. */
	public LatLon getLocation() {
		return location;
	}

	/** Metres along the track from its start, or from the user when walking freely. */
	public double getDistance() {
		return distance;
	}

	/** All the branches, the one the user comes from included. */
	public List<Branch> getBranches() {
		return branches;
	}

	/** The branch the user comes from, null when unknown (the nearest junction around the user). */
	public Branch getOrigin() {
		return origin;
	}

	/**
	 * The branch the track takes, null when walking freely or when the track leaves the roads here (then
	 * {@link #getArrivalBearing()} and the track give the direction).
	 */
	public Branch getTaken() {
		return taken;
	}

	/** Direction the user walks in when arriving, in degrees: 12 o'clock of a roundabout and of the list ahead. */
	public double getArrivalBearing() {
		return arrivalBearing;
	}

	/**
	 * Direction the track leaves the junction in, in degrees, when it takes none of its branches (it goes off the
	 * roads); NaN otherwise, and when walking freely, without track.
	 */
	public double getDepartureBearing() {
		return departureBearing;
	}

	public boolean isRoundabout() {
		return roundabout;
	}

	/** Name of the roundabout ring, null if none. */
	public String getRoundaboutName() {
		return roundaboutName;
	}

	/** The branches but the one come from and the one taken. */
	public List<Branch> getOthers() {
		List<Branch> others = new ArrayList<>(branches);
		others.remove(origin);
		others.remove(taken);
		return others;
	}

	/**
	 * Clock position of a branch, 12 o'clock opposite the branch the user comes from: along the street they arrive
	 * by. Measured at the centre and not from the user: 13 m before the centre, a street going straight on was told at
	 * 11 o'clock and one at right angle at 10 o'clock (walk of 28/12/2026). Without that branch, from the arrival. The
	 * only branch ahead is at 12 o'clock, see GOING_ON_MAX.
	 */
	public int getClockHour(Branch branch) {
		double reference = origin != null && !roundabout ? origin.getBearing() + 180 : arrivalBearing;
		if (!roundabout && isGoingOn(branch, reference)) {
			return 12;
		}
		return MapUtils.getClockHour(branch.getBearing(), reference);
	}

	/** Whether the branch is the only one ahead, within GOING_ON_MAX; two, as in a fork, keep their hours apart. */
	private boolean isGoingOn(Branch branch, double reference) {
		for (Branch b : branches) {
			boolean ahead = b != origin && Math.abs(MapUtils.degreesDiff(b.getBearing(), reference)) < GOING_ON_MAX;
			if (ahead != (b == branch)) {
				return false;
			}
		}
		return true;
	}

	/** The shape of the junction seen from the branch the user comes from, null if it has none or is a roundabout. */
	public JunctionShape getShape() {
		if (origin == null || roundabout) {
			return null;
		}
		double arrival = origin.getBearing() + 180;
		double[] r = new double[branches.size() - 1];
		int i = 0;
		for (Branch b : branches) {
			if (b != origin) {
				r[i++] = MapUtils.degreesDiff(b.getBearing(), arrival);
			}
		}
		Arrays.sort(r);
		if (r.length == 2) {
			return shapeOfThree(r[0], r[1]);
		} else if (r.length == 3) {
			return shapeOfFour(r);
		} else if (r.length >= 4) {
			return shapeOfMany(r);
		}
		return null;
	}

	/** @param a, b directions of the two branches ahead, from straight ahead, positive to the right, a <= b */
	private JunctionShape shapeOfThree(double a, double b) {
		double[] r = {a, b};
		int straight = 0, side = -1, back = -1;
		for (int i = 0; i < 2; i++) {
			double abs = Math.abs(r[i]);
			if (abs <= STRAIGHT) {
				straight++;
			} else if (abs >= SIDE_MIN && abs <= SIDE_MAX) {
				side = i;
			} else if (abs > SIDE_MAX) {
				back = i;
			}
		}
		if (straight == 1 && side >= 0) {
			return r[side] > 0 ? JunctionShape.SIDE_RIGHT : JunctionShape.SIDE_LEFT;
		}
		if (straight == 1 && back >= 0) {
			return r[back] > 0 ? JunctionShape.BACK_RIGHT : JunctionShape.BACK_LEFT;
		}
		// One branch on each side and none ahead: the bar of the T, straight or a bit bent
		if (a < 0 && b > 0 && Math.min(-a, b) >= SIDE_MIN && Math.max(-a, b) <= SIDE_MAX) {
			return JunctionShape.T;
		}
		if (Math.abs(a) < FORK_MAX && Math.abs(b) < FORK_MAX && b - a >= FORK_MIN_GAP) {
			return JunctionShape.FORK;
		}
		for (int i = 0; i < 2; i++) {
			double other = r[1 - i];
			if (Math.abs(r[i]) <= SIDE_MIN && Math.abs(other) >= BENT_SIDE_MIN && Math.abs(other) <= SIDE_MAX) {
				return other > 0 ? JunctionShape.SIDE_RIGHT : JunctionShape.SIDE_LEFT;
			}
		}
		return null;
	}

	private JunctionShape shapeOfFour(double[] r) {
		int straight = -1, count = 0;
		for (int i = 0; i < r.length; i++) {
			if (Math.abs(r[i]) <= STRAIGHT_CROSSING) {
				straight = i;
				count++;
			}
		}
		if (count == 1) {
			double left = 0, right = 0;
			for (int i = 0; i < r.length; i++) {
				if (i != straight) {
					if (r[i] < 0) {
						left = -r[i];
					} else {
						right = r[i];
					}
				}
			}
			if (left >= SIDE_MIN && left <= CROSSING_SIDE_MAX && right >= SIDE_MIN && right <= CROSSING_SIDE_MAX) {
				boolean square = Math.abs(left - 90) <= RIGHT_ANGLE_TOLERANCE && Math.abs(right - 90) <= RIGHT_ANGLE_TOLERANCE;
				return square ? JunctionShape.CROSS : JunctionShape.X;
			}
		}
		for (double a : r) {
			if (Math.abs(a) >= FAN_MAX) {
				return null;
			}
		}
		return JunctionShape.FAN;
	}

	private JunctionShape shapeOfMany(double[] r) {
		boolean ahead = true;
		for (double a : r) {
			ahead &= Math.abs(a) < FAN_MAX_MANY;
		}
		if (ahead) {
			return JunctionShape.FAN;
		}
		// Spread all around: no gap between neighbour branches (the one come from, at 180, included) much wider than even
		int n = r.length + 1;
		double[] all = Arrays.copyOf(r, n);
		all[n - 1] = 180;
		Arrays.sort(all);
		double maxGap = 0;
		for (int i = 0; i < n; i++) {
			double gap = i + 1 < n ? all[i + 1] - all[i] : all[0] + 360 - all[n - 1];
			maxGap = Math.max(maxGap, gap);
		}
		return maxGap <= STAR_MAX_GAP_RATIO * 360 / n ? JunctionShape.STAR : null;
	}
}
