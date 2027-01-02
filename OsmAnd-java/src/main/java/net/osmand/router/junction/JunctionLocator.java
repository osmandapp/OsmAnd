package net.osmand.router.junction;

import net.osmand.binary.RouteDataObject;
import net.osmand.data.LatLon;
import net.osmand.router.junction.Junction.Branch;
import net.osmand.router.junction.RoadNetwork.Passage;
import net.osmand.router.junction.RoadNetwork.Roundabout;
import net.osmand.util.MapUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Builds the junctions of a {@link RoadNetwork} met along a path: a track window, or the way a user walks along.
 * <p>
 * Rules agreed with blind walkers: every junction is kept, even when the path goes straight on, because the side
 * branches help to know where one is; a roundabout is a clock face with 12 o'clock along the arrival, and the branch
 * to take is given by its clock position, never as "second exit".
 */
class JunctionLocator {

	/**
	 * Metres along a branch, or along the path before and after a junction, over which a direction is measured: from
	 * DIRECTION_FROM to DIRECTION_TO. The first metres are skipped because they follow the rounded kerb of the corner,
	 * which turned a street at 3 o'clock into 2 o'clock; further on, the way has its own direction.
	 */
	private static final double DIRECTION_FROM = 10;
	private static final double DIRECTION_TO = 40;
	/** Metres: the path comes from a junction only if it passes this far from it before it. */
	private static final double ARRIVAL_MIN_DISTANCE = 5;
	/** Degrees: the path takes a branch only if their directions differ by less than this. */
	private static final double TAKEN_BRANCH_MAX_ANGLE = 40;
	/** Metres along a branch where what it goes through is read: past the street it starts from. */
	private static final double PROBE_DISTANCE = 20;
	/** Metres: a junction further from the path is not on the way; a sidewalk runs up to 20 m from the street line. */
	static final double MAX_DISTANCE_FROM_PATH = 20;
	/** Metres of path before a roundabout giving the arrival direction. */
	private static final double ROUNDABOUT_ARRIVAL_DISTANCE = 40;
	/**
	 * Metres after the ring where a roundabout branch's direction is measured from the centre: on a small roundabout,
	 * the point where the street touches the ring says nothing of the direction it leaves in.
	 */
	private static final double ROUNDABOUT_BRANCH_DIRECTION_DISTANCE = 30;
	/** Metres of a roundabout branch compared with the path to know whether the path uses it. */
	private static final double ROUNDABOUT_BRANCH_CHECK_LENGTH = 50;
	/** Metres: a roundabout branch whose first metres stay this close to the path on average is used by it. */
	private static final double ROUNDABOUT_BRANCH_MAX_DISTANCE = 25;
	/** Degrees: two one-way roads of the same name leaving a roundabout this close are two carriageways of one street. */
	private static final double DUAL_CARRIAGEWAY_MAX_ANGLE = 30;

	private final RoadNetwork network;
	private final ResampledTrack path;
	private final int first;
	private final int last;
	private final double freeBearing;

	/**
	 * @param path        the path, null to only read the branches of nodes
	 * @param first       first sample of the path to consider
	 * @param last        last sample of the path to consider
	 * @param freeBearing walking direction in degrees when walking freely, without track (the branch taken is then
	 *                    unknown); NaN along a track
	 */
	JunctionLocator(RoadNetwork network, ResampledTrack path, int first, int last, double freeBearing) {
		this.network = network;
		this.path = path;
		this.first = first;
		this.last = last;
		this.freeBearing = freeBearing;
	}

	/** The junction at a node met at {@code along} metres of the path; null if fewer than three branches leave it. */
	Junction atNode(long node, double along) {
		double lat = network.getLatitude(node), lon = network.getLongitude(node);
		double[] before = pathPoint(along, DIRECTION_TO, -1);
		double[] beforeNear = pathPoint(along, DIRECTION_FROM, -1);
		double[] after = pathPoint(along, DIRECTION_TO, 1);
		double[] afterNear = pathPoint(along, DIRECTION_FROM, 1);
		boolean free = !Double.isNaN(freeBearing);
		boolean arrivalKnown = MapUtils.getDistance(before[0], before[1], lat, lon) > ARRIVAL_MIN_DISTANCE;
		double departure = direction(lat, lon, afterNear, after);
		double arrival = arrivalKnown ? direction(before[0], before[1], before, beforeNear) : free ? freeBearing : departure;
		double comingFrom = arrivalKnown ? MapUtils.getInitialBearing(lat, lon, before[0], before[1]) : arrival + 180;

		List<Branch> branches = getBranches(node);
		if (branches.size() < 3) {
			return null;
		}
		Branch origin = closest(branches, comingFrom, null);
		Branch taken = null;
		double leaving = Double.NaN;
		if (!free) {
			taken = closest(branches, departure, origin);
			if (taken != null && Math.abs(MapUtils.degreesDiff(taken.getBearing(), departure)) > TAKEN_BRANCH_MAX_ANGLE) {
				// The track leaves the roads here
				taken = null;
				leaving = departure;
			}
		}
		return new Junction(node, new LatLon(lat, lon), along, branches, origin, taken, arrival, leaving, false, null);
	}

	/**
	 * The nearest junction around a point, in any direction, within {@code maxDistance} metres; null if none. Its
	 * distance is the one from the point, and its branches have no origin: they are told from {@code heading}.
	 */
	Junction nearest(double lat, double lon, double heading, double maxDistance) {
		Long best = null;
		double bestDistance = maxDistance;
		for (long node : network.getNodes()) {
			double d = MapUtils.getDistance(lat, lon, network.getLatitude(node), network.getLongitude(node));
			if (d < bestDistance && network.isJunction(node)) {
				best = node;
				bestDistance = d;
			}
		}
		if (best == null) {
			return null;
		}
		LatLon location = new LatLon(network.getLatitude(best), network.getLongitude(best));
		Roundabout roundabout = network.getRoundabout(best);
		if (roundabout != null) {
			return new Junction(best, location, bestDistance, Collections.emptyList(), null, null, heading,
					Double.NaN, true, network.getName(roundabout));
		}
		return new Junction(best, location, bestDistance, getBranches(best), null, null, heading, Double.NaN, false, null);
	}

	/** The ways leaving a node. */
	private List<Branch> getBranches(long node) {
		double lat = network.getLatitude(node), lon = network.getLongitude(node);
		List<Branch> branches = new ArrayList<>();
		for (Passage p : network.getPassages(node)) {
			for (int dir : new int[] {1, -1}) {
				int next = p.index + dir;
				if (next < 0 || next >= p.road.getPointsLength()) {
					continue;
				}
				List<double[]> pts = network.getPoints(p.road, p.index, dir, DIRECTION_TO);
				double[] near = pointAt(pts, DIRECTION_FROM);
				double[] end = pts.get(pts.size() - 1);
				String name = network.getName(p.road);
				String along = null, leadsTo = null;
				if (name == null || name.isEmpty()) {
					name = null;
					// Along a street first: a passage beside a street is told by it, not by a square it reaches
					along = network.getAlongStreet(near, pointAt(pts, DIRECTION_TO));
					leadsTo = along == null ? network.getLeadsTo(p.road, p.index, dir) : null;
				}
				branches.add(newBranch(p.road, direction(lat, lon, near, end), name, pointAt(pts, PROBE_DISTANCE),
						along, leadsTo));
			}
		}
		return branches;
	}

	private Branch newBranch(RouteDataObject road, double bearing, String name, double[] probe, String along,
	                         String leadsTo) {
		return new Branch(bearing, name, road.getHighway(), road.getValue("footway"), road.getValue("service"),
				network.getRef(road), new LatLon(probe[0], probe[1]), along, leadsTo);
	}

	/**
	 * The roundabout, placed where the path reaches the ring, or null if the path does not go through it (a sidewalk
	 * passing beside it).
	 */
	Junction atRoundabout(Roundabout r) {
		double[] range = getAlongRange(r);
		double centreLat = 0, centreLon = 0;
		for (long node : r.nodes) {
			centreLat += network.getLatitude(node);
			centreLon += network.getLongitude(node);
		}
		centreLat /= r.nodes.size();
		centreLon /= r.nodes.size();
		double[] before = pathPoint(range[0], ROUNDABOUT_ARRIVAL_DISTANCE, -1);
		double arrival = MapUtils.getInitialBearing(before[0], before[1], centreLat, centreLon);

		// The branches leaving the ring; the two carriageways of a street count as one branch, of a member each
		List<List<RoundaboutExit>> groups = new ArrayList<>();
		for (long node : r.nodes) {
			for (Passage p : network.getPassages(node)) {
				if (r.ring.contains(p.road)) {
					continue;
				}
				for (int dir : new int[] {1, -1}) {
					int next = p.index + dir;
					if (next < 0 || next >= p.road.getPointsLength() || r.nodes.contains(network.nodeKey(p.road, next))) {
						continue;
					}
					RoundaboutExit exit = new RoundaboutExit(p, dir, node, centreLat, centreLon);
					List<RoundaboutExit> group = null;
					for (List<RoundaboutExit> g : groups) {
						if (g.size() == 1 && g.get(0).isOtherCarriageway(exit)) {
							group = g;
							break;
						}
					}
					if (group == null) {
						group = new ArrayList<>(2);
						groups.add(group);
					}
					group.add(exit);
				}
			}
		}
		if (groups.isEmpty()) {
			return null;
		}
		List<Branch> branches = new ArrayList<>();
		List<RoundaboutExit> closest = new ArrayList<>();
		for (List<RoundaboutExit> group : groups) {
			double x = 0, y = 0;
			RoundaboutExit best = null;
			for (RoundaboutExit e : group) {
				x += Math.sin(Math.toRadians(e.bearing));
				y += Math.cos(Math.toRadians(e.bearing));
				if (best == null || e.pathDistance < best.pathDistance) {
					best = e;
				}
			}
			RoundaboutExit e = group.get(0);
			branches.add(newBranch(e.passage.road, Math.toDegrees(Math.atan2(x, y)), network.getName(e.passage.road),
					e.probe, null, null));
			closest.add(best);
		}
		int entrance = -1, exit = -1;
		for (int i = 0; i < branches.size(); i++) {
			RoundaboutExit e = closest.get(i);
			if (e.pathDistance <= ROUNDABOUT_BRANCH_MAX_DISTANCE && e.pathAlong <= range[0]
					&& (entrance < 0 || e.pathDistance < closest.get(entrance).pathDistance)) {
				entrance = i;
			}
		}
		for (int i = 0; i < branches.size(); i++) {
			RoundaboutExit e = closest.get(i);
			if (i != entrance && e.pathDistance <= ROUNDABOUT_BRANCH_MAX_DISTANCE && e.pathAlong >= range[1]
					&& (exit < 0 || e.pathDistance < closest.get(exit).pathDistance)) {
				exit = i;
			}
		}
		if (entrance < 0 || (exit < 0 && Double.isNaN(freeBearing))) {
			return null;
		}
		return new Junction(r.nodes.iterator().next(), new LatLon(centreLat, centreLon), closest.get(entrance).contactAlong,
				branches, branches.get(entrance), exit >= 0 ? branches.get(exit) : null, arrival, Double.NaN, true,
				network.getName(r));
	}

	/** A road leaving a roundabout ring, measured against the path. */
	private class RoundaboutExit {
		final Passage passage;
		final boolean oneWay;
		final String key;
		/** Direction from the centre, in degrees. */
		final double bearing;
		final double[] probe;
		/** Mean distance from the path of its first metres, and mean distance along the path. */
		final double pathDistance;
		final double pathAlong;
		/** Distance along the path of the point where it touches the ring. */
		final double contactAlong;

		RoundaboutExit(Passage p, int dir, long node, double centreLat, double centreLon) {
			passage = p;
			oneWay = p.road.getOneway() != 0;
			String name = network.getName(p.road);
			key = name != null && !name.isEmpty() ? name : String.valueOf(p.road.getHighway());
			// Measured every few metres, not at the map points, which may be 100 m apart on a straight street
			List<double[]> check = network.getPoints(p.road, p.index, dir, ROUNDABOUT_BRANCH_CHECK_LENGTH);
			double checkLength = Math.min(ROUNDABOUT_BRANCH_CHECK_LENGTH, length(check));
			double startAlong = path.getAlong(first);
			double distance = 0, along = 0;
			int count = 0;
			for (double m = Math.min(ResampledTrack.STEP, checkLength); m <= checkLength; m += ResampledTrack.STEP) {
				double[] point = pointAt(check, m);
				ResampledTrack.Projection pr = project(point[0], point[1]);
				if (count > 0 && pr.along <= startAlong) {
					// Behind the start of the path, which may be the user a few metres from the ring: compared with
					// the path start only, the street the user arrives by would look far from it
					break;
				}
				distance += pr.distance;
				along += pr.along;
				count++;
			}
			pathDistance = distance / count;
			pathAlong = along / count;
			List<double[]> pts = network.getPoints(p.road, p.index, dir, ROUNDABOUT_BRANCH_DIRECTION_DISTANCE);
			probe = pts.get(pts.size() - 1);
			bearing = MapUtils.getInitialBearing(centreLat, centreLon, probe[0], probe[1]);
			contactAlong = project(network.getLatitude(node), network.getLongitude(node)).along;
		}

		boolean isOtherCarriageway(RoundaboutExit other) {
			return oneWay && other.oneWay && key.equals(other.key)
					&& Math.abs(MapUtils.degreesDiff(bearing, other.bearing)) < DUAL_CARRIAGEWAY_MAX_ANGLE;
		}
	}

	/** Smallest and largest distance along the path of the roundabout nodes near it. */
	double[] getAlongRange(Roundabout r) {
		double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
		for (long node : r.nodes) {
			ResampledTrack.Projection p = project(network.getLatitude(node), network.getLongitude(node));
			if (p.distance <= MAX_DISTANCE_FROM_PATH) {
				min = Math.min(min, p.along);
				max = Math.max(max, p.along);
			}
		}
		return new double[] {min, max};
	}

	ResampledTrack.Projection project(double lat, double lon) {
		return path.project(lat, lon, first, last);
	}

	/** Path point {lat, lon} about {@code metres} before (dir -1) or after (dir 1) a distance along it. */
	private double[] pathPoint(double along, double metres, int dir) {
		int i = (int) Math.round((along + dir * metres) / ResampledTrack.STEP);
		i = Math.max(0, Math.min(path.size() - 1, i));
		return new double[] {path.getLatitude(i), path.getLongitude(i)};
	}

	private static double length(List<double[]> pts) {
		double length = 0;
		for (int i = 1; i < pts.size(); i++) {
			length += MapUtils.getDistance(pts.get(i - 1)[0], pts.get(i - 1)[1], pts.get(i)[0], pts.get(i)[1]);
		}
		return length;
	}

	/** The point {@code metres} along a polyline, or its last point if it is shorter. */
	private double[] pointAt(List<double[]> pts, double metres) {
		double done = 0;
		for (int i = 1; i < pts.size(); i++) {
			double[] a = pts.get(i - 1), b = pts.get(i);
			double d = MapUtils.getDistance(a[0], a[1], b[0], b[1]);
			if (done + d >= metres && d > 0) {
				double f = (metres - done) / d;
				return new double[] {a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f};
			}
			done += d;
		}
		return pts.get(pts.size() - 1);
	}

	/**
	 * Direction of a way from {@code near} to {@code far}, the part beyond the rounded corner; when that part is too
	 * short, from the junction itself to {@code far}.
	 */
	private double direction(double lat, double lon, double[] near, double[] far) {
		if (MapUtils.getDistance(near[0], near[1], far[0], far[1]) < RoadNetwork.MIN_DIRECTION_LENGTH) {
			return MapUtils.getInitialBearing(lat, lon, far[0], far[1]);
		}
		return MapUtils.getInitialBearing(near[0], near[1], far[0], far[1]);
	}

	private Branch closest(List<Branch> branches, double bearing, Branch excluded) {
		Branch best = null;
		double bestDiff = Double.MAX_VALUE;
		for (Branch b : branches) {
			double diff = Math.abs(MapUtils.degreesDiff(b.getBearing(), bearing));
			if (b != excluded && diff < bestDiff) {
				best = b;
				bestDiff = diff;
			}
		}
		return best;
	}
}
