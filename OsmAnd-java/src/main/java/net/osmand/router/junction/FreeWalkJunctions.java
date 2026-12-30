package net.osmand.router.junction;

import net.osmand.PlatformUtil;
import net.osmand.binary.RouteDataObject;
import net.osmand.data.LatLon;
import net.osmand.router.junction.RoadNetwork.Passage;
import net.osmand.router.junction.RoadNetwork.Roundabout;
import net.osmand.util.MapUtils;

import org.apache.commons.logging.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Junctions for a user walking without route nor track: the next ones on the way they walk along, and the nearest one
 * around them. Reads map files: never use it from the UI thread.
 */
public class FreeWalkJunctions {

	private static final Log LOG = PlatformUtil.getLog(FreeWalkJunctions.class);

	/** Metres: the user is on a way only if it passes this close (GPS error included). */
	private static final double WAY_MAX_DISTANCE = 20;
	/** Degrees: the way followed must go within this angle of the walking direction. */
	private static final double WAY_MAX_ANGLE = 50;
	/** Metres: the way ahead is followed this far at most to find the next junction. */
	private static final double LOOK_AHEAD = 400;
	/** Metres: the roads are loaded again when the user is this far from where they were loaded. */
	private static final double RELOAD_DISTANCE = 300;
	/**
	 * Metres: a junction this close after the next one, straight ahead, is announced with it, as there would be no time
	 * to announce it separately.
	 */
	private static final double FOLLOWING_DISTANCE = 40;
	/** Degrees: the branch straight ahead, the one most likely followed, is within this angle of the arrival. */
	private static final double STRAIGHT_MAX_ANGLE = 40;
	/** Metres measured along a branch to know whether it goes straight ahead. */
	private static final double STRAIGHT_CHECK_LENGTH = 40;

	private final RoadNetwork network;
	/** Where the roads were loaded, null if they are not. */
	private LatLon loadCentre;

	/** @param network a network of its own: it is kept loaded while the user stays near where it was loaded */
	public FreeWalkJunctions(RoadNetwork network) {
		this.network = network;
	}

	/**
	 * The next junction on the way the user walks along, in the walking direction, then the following one if it is
	 * straight ahead within {@link #FOLLOWING_DISTANCE} metres. Their distance is from the user.
	 *
	 * @param bearing walking direction, in degrees
	 * @return empty if no way passes near the user in that direction, or no junction is found on it
	 */
	public List<Junction> findAhead(double lat, double lon, double bearing) {
		try {
			return loadAround(lat, lon) ? followWay(lat, lon, bearing) : Collections.emptyList();
		} catch (RuntimeException e) {
			LOG.error("Free walking junction search failed", e);
			clear();
			return Collections.emptyList();
		}
	}

	/**
	 * The nearest junction around the user within {@code maxDistance} metres, its branches to be told from
	 * {@code heading}; null if none.
	 */
	public Junction findNearest(double lat, double lon, double heading, double maxDistance) {
		try {
			return loadAround(lat, lon) ? new JunctionLocator(network, null, 0, 0, heading)
					.nearest(lat, lon, heading, maxDistance) : null;
		} catch (RuntimeException e) {
			LOG.error("Nearest junction search failed", e);
			clear();
			return null;
		}
	}

	public void clear() {
		network.clear();
		loadCentre = null;
	}

	private boolean loadAround(double lat, double lon) {
		if (loadCentre != null && MapUtils.getDistance(loadCentre.getLatitude(), loadCentre.getLongitude(), lat, lon)
				< RELOAD_DISTANCE) {
			return true;
		}
		LatLon centre = new LatLon(lat, lon);
		if (!network.load(Collections.singletonList(centre))) {
			loadCentre = null;
			return false;
		}
		loadCentre = centre;
		return true;
	}

	/**
	 * Follows the ways under the user, from the closest, through the nodes where they only continue, up to the next
	 * junction. A farther way is tried when the closest leads to none: an unnamed footway mapped along a sidewalk,
	 * closer than the street and connected to nothing ahead, hid the junctions of the street.
	 */
	private List<Junction> followWay(double lat, double lon, double bearing) {
		for (WayUnderUser way : findWaysUnderUser(lat, lon, bearing)) {
			List<Junction> result = followWay(way, lat, lon, bearing);
			if (!result.isEmpty()) {
				return result;
			}
		}
		return Collections.emptyList();
	}

	/** A way passing near the user in the walking direction: its closest segment and the direction followed. */
	private static class WayUnderUser {
		final RouteDataObject road;
		final int segment;
		final int dir;
		final double distance;

		WayUnderUser(RouteDataObject road, int segment, int dir, double distance) {
			this.road = road;
			this.segment = segment;
			this.dir = dir;
			this.distance = distance;
		}
	}

	/** The ways within {@link #WAY_MAX_DISTANCE} going along the walking direction, the closest first. */
	private List<WayUnderUser> findWaysUnderUser(double lat, double lon, double bearing) {
		List<WayUnderUser> ways = new ArrayList<>();
		for (RouteDataObject r : network.getRoads()) {
			WayUnderUser best = null;
			for (int i = 0; i + 1 < r.getPointsLength(); i++) {
				double lat1 = MapUtils.get31LatitudeY(r.getPoint31YTile(i));
				double lon1 = MapUtils.get31LongitudeX(r.getPoint31XTile(i));
				double lat2 = MapUtils.get31LatitudeY(r.getPoint31YTile(i + 1));
				double lon2 = MapUtils.get31LongitudeX(r.getPoint31XTile(i + 1));
				double d = MapUtils.getOrthogonalDistance(lat, lon, lat1, lon1, lat2, lon2);
				if (d >= WAY_MAX_DISTANCE || best != null && d >= best.distance) {
					continue;
				}
				double diff = Math.abs(MapUtils.degreesDiff(MapUtils.getInitialBearing(lat1, lon1, lat2, lon2), bearing));
				int dir = diff <= WAY_MAX_ANGLE ? 1 : 180 - diff <= WAY_MAX_ANGLE ? -1 : 0;
				if (dir != 0) {
					best = new WayUnderUser(r, i, dir, d);
				}
			}
			if (best != null) {
				ways.add(best);
			}
		}
		ways.sort((w1, w2) -> Double.compare(w1.distance, w2.distance));
		return ways;
	}

	private List<Junction> followWay(WayUnderUser way, double lat, double lon, double bearing) {
		RouteDataObject road = way.road;
		int segment = way.segment;
		int dir = way.dir;
		List<Junction> result = new ArrayList<>();
		LatLon start = MapUtils.getProjection(lat, lon,
				MapUtils.get31LatitudeY(road.getPoint31YTile(segment)), MapUtils.get31LongitudeX(road.getPoint31XTile(segment)),
				MapUtils.get31LatitudeY(road.getPoint31YTile(segment + 1)), MapUtils.get31LongitudeX(road.getPoint31XTile(segment + 1)));
		List<double[]> path = new ArrayList<>();
		path.add(new double[] {start.getLatitude(), start.getLongitude()});
		int index = dir > 0 ? segment + 1 : segment;
		long previous = network.nodeKey(road, dir > 0 ? segment : segment + 1);
		Stop stop = walkTo(road, index, dir, previous, path, 0, LOOK_AHEAD, bearing);
		if (stop == null || stop.junction == null) {
			return result;
		}
		result.add(stop.junction);
		if (network.getRoundabout(stop.node) != null) {
			// The way out of a roundabout is not known: no following junction
			return result;
		}
		Passage straight = null;
		int straightDir = 0;
		double arrival = MapUtils.getInitialBearing(network.getLatitude(stop.previous), network.getLongitude(stop.previous),
				network.getLatitude(stop.node), network.getLongitude(stop.node));
		double bestAngle = STRAIGHT_MAX_ANGLE;
		for (Passage p : network.getPassages(stop.node)) {
			for (int d : new int[] {1, -1}) {
				int n = p.index + d;
				if (n < 0 || n >= p.road.getPointsLength() || network.nodeKey(p.road, n) == stop.previous) {
					continue;
				}
				List<double[]> pts = network.getPoints(p.road, p.index, d, STRAIGHT_CHECK_LENGTH);
				double[] end = pts.get(pts.size() - 1);
				double angle = Math.abs(MapUtils.degreesDiff(MapUtils.getInitialBearing(network.getLatitude(stop.node),
						network.getLongitude(stop.node), end[0], end[1]), arrival));
				if (angle < bestAngle) {
					straight = p;
					straightDir = d;
					bestAngle = angle;
				}
			}
		}
		if (straight != null) {
			Stop following = walkTo(straight.road, straight.index + straightDir, straightDir, stop.node, path,
					stop.length, stop.length + FOLLOWING_DISTANCE, bearing);
			if (following != null && following.junction != null) {
				result.add(following.junction);
			}
		}
		return result;
	}

	/** Where following a way stopped, at a junction. */
	private static class Stop {
		final long node;
		final long previous;
		final double length;
		final Junction junction;

		Stop(long node, long previous, double length, Junction junction) {
			this.node = node;
			this.previous = previous;
			this.length = length;
			this.junction = junction;
		}
	}

	/**
	 * Follows a way from its point {@code index} in the direction {@code dir}, through the nodes where it only
	 * continues, up to the next junction, and builds it. {@code path} gets the points followed.
	 *
	 * @return null if no junction is found before {@code maxLength} metres from the user
	 */
	private Stop walkTo(RouteDataObject road, int index, int dir, long previous, List<double[]> path, double length,
	                    double maxLength, double bearing) {
		while (true) {
			long node = network.nodeKey(road, index);
			double nodeLat = network.getLatitude(node), nodeLon = network.getLongitude(node);
			double[] prev = path.get(path.size() - 1);
			length += MapUtils.getDistance(prev[0], prev[1], nodeLat, nodeLon);
			path.add(new double[] {nodeLat, nodeLon});
			if (length > maxLength) {
				return null;
			}
			if (network.isJunction(node)) {
				ResampledTrack walked = new ResampledTrack(path);
				JunctionLocator locator = new JunctionLocator(network, walked, 0, walked.size() - 1, bearing);
				Roundabout roundabout = network.getRoundabout(node);
				Junction junction = roundabout != null ? locator.atRoundabout(roundabout) : locator.atNode(node, walked.getLength());
				return new Stop(node, previous, length, junction);
			}
			int next = index + dir;
			if (next < 0 || next >= road.getPointsLength()) {
				// End of this map way: go on along the other way that continues it here
				RouteDataObject nextRoad = null;
				for (Passage p : network.getPassages(node)) {
					for (int d : new int[] {1, -1}) {
						int n = p.index + d;
						if (!(p.road == road && p.index == index) && n >= 0 && n < p.road.getPointsLength()
								&& network.nodeKey(p.road, n) != previous) {
							nextRoad = p.road;
							next = n;
							dir = d;
						}
					}
				}
				if (nextRoad == null) {
					return null;
				}
				road = nextRoad;
			}
			previous = node;
			index = next;
		}
	}
}
