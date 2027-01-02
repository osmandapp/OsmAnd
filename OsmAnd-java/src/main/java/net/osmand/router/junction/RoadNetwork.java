package net.osmand.router.junction;

import net.osmand.binary.RouteDataObject;
import net.osmand.data.LatLon;
import net.osmand.data.QuadRect;
import net.osmand.router.RoutingContext;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The ways a pedestrian may walk along around some points, read from the offline maps, with the nodes where they
 * meet. Works without network, for a route, a track only displayed or no track at all. Reads map files: never use it
 * from the UI thread. Not thread safe.
 */
public class RoadNetwork {

	/** Map zoom of the road tiles loaded: one tile is several hundred metres wide. */
	private static final int TILE_ZOOM = 16;
	/** Metres between the points around which road tiles are loaded. */
	private static final double TILE_LOAD_STEP = 200;
	/**
	 * Footways that only go along or across a street: in town, where they are mapped as their own ways, they made
	 * every street corner a junction of 4 to 8 branches named "sidewalk" or "crossing", hiding the streets.
	 */
	private static final Set<String> IGNORED_FOOTWAYS = new HashSet<>(Arrays.asList("sidewalk", "crossing",
			"traffic_island", "access_aisle", "link"));
	/**
	 * Ways that are not streets for a pedestrian: inside buildings, on platforms, or for cycles only. A cycle track
	 * often bears the name of the street it runs along, and was given as one more branch of that street.
	 */
	private static final Set<String> IGNORED_HIGHWAYS = new HashSet<>(Arrays.asList("corridor", "elevator",
			"platform", "bus_stop", "cycleway"));
	/**
	 * Metres: an unnamed footway whose points stay this close to a named street, in its direction, runs along it
	 * ("passage along Main Street"). A footway beside a street is mapped 5 to 15 m from its centre line.
	 */
	private static final double ALONG_STREET_MAX_DISTANCE = 15;
	/** Degrees: an unnamed footway runs along a street only if their directions differ by less than this. */
	private static final double ALONG_STREET_MAX_ANGLE = 25;
	/** Metres: a way shorter than this between two points has no direction worth measuring. */
	static final double MIN_DIRECTION_LENGTH = 10;
	/** Metres: an unnamed way is told with the first named way it reaches within this distance. */
	private static final double LEADS_TO_MAX_DISTANCE = 200;

	/** What the application provides: the maps, the areas around the roads and the language of the names. */
	public interface Source {

		/** The routing context, of a walking profile, over the maps of an area; null if no map covers it. */
		RoutingContext createContext(QuadRect bbox);

		/**
		 * Whether an unnamed service road is kept: only an alley, an access to a car park or a way inside grounds like
		 * a park is worth telling.
		 */
		boolean keepServiceRoad(RouteDataObject road);

		/** The name of a road in the language chosen for the map, null or empty if none. */
		String getName(RouteDataObject road);

		/** The reference of a road (D 12), null or empty if none. */
		String getRef(RouteDataObject road);
	}

	/** A road passing through a node: the road and the index of the node in it. */
	static class Passage {
		final RouteDataObject road;
		final int index;

		Passage(RouteDataObject road, int index) {
			this.road = road;
			this.index = index;
		}
	}

	/** The pieces of one roundabout ring and their nodes. */
	static class Roundabout {
		final Set<Long> nodes = new HashSet<>();
		final Set<RouteDataObject> ring = new HashSet<>();
	}

	private final Source source;

	private final List<RouteDataObject> roads = new ArrayList<>();
	private final Map<Long, List<Passage>> passages = new HashMap<>();
	private final Map<Long, Roundabout> roundabouts = new HashMap<>();

	public RoadNetwork(Source source) {
		this.source = source;
	}

	/**
	 * Replaces the roads by the ones around the given points.
	 *
	 * @return false if no map covers them
	 */
	public boolean load(List<LatLon> points) {
		clear();
		if (points.isEmpty()) {
			return false;
		}
		QuadRect bbox = new QuadRect(180, -90, -180, 90);
		for (LatLon p : points) {
			bbox.left = Math.min(bbox.left, p.getLongitude());
			bbox.right = Math.max(bbox.right, p.getLongitude());
			bbox.top = Math.max(bbox.top, p.getLatitude());
			bbox.bottom = Math.min(bbox.bottom, p.getLatitude());
		}
		RoutingContext ctx = source.createContext(bbox);
		if (ctx == null) {
			return false;
		}
		Set<String> loaded = new HashSet<>();
		LatLon last = null;
		for (int i = 0; i < points.size(); i++) {
			LatLon p = points.get(i);
			boolean end = i == points.size() - 1;
			if (last != null && !end && MapUtils.getDistance(last, p) < TILE_LOAD_STEP) {
				continue;
			}
			last = p;
			List<RouteDataObject> tile = new ArrayList<>();
			ctx.loadTileData(MapUtils.get31TileNumberX(p.getLongitude()), MapUtils.get31TileNumberY(p.getLatitude()),
					TILE_ZOOM, tile);
			for (RouteDataObject road : tile) {
				// A long way can be stored in pieces sharing its id: identify a piece by its first point as well
				String key = road.getId() + ":" + road.getPoint31XTile(0) + ":" + road.getPoint31YTile(0)
						+ ":" + road.getPointsLength();
				if (road.getPointsLength() > 1 && loaded.add(key) && !isIgnored(road)) {
					roads.add(road);
				}
			}
		}
		for (RouteDataObject road : roads) {
			for (int i = 0; i < road.getPointsLength(); i++) {
				long node = nodeKey(road, i);
				List<Passage> list = passages.get(node);
				if (list == null) {
					list = new ArrayList<>(2);
					passages.put(node, list);
				}
				list.add(new Passage(road, i));
			}
		}
		findRoundabouts();
		return true;
	}

	public void clear() {
		roads.clear();
		passages.clear();
		roundabouts.clear();
	}

	/**
	 * Whether a way is left out of the junctions: sidewalks, crossings, cycle tracks, and unnamed service roads not
	 * kept by the filter. Paths, tracks, steps and other footways stay: they are the ways of a walk out of town.
	 */
	private boolean isIgnored(RouteDataObject road) {
		String highway = road.getHighway();
		if (highway == null) {
			return false;
		}
		if (IGNORED_HIGHWAYS.contains(highway)
				|| ("footway".equals(highway) && IGNORED_FOOTWAYS.contains(road.getValue("footway")))) {
			return true;
		}
		boolean unnamedService = "service".equals(highway) && Algorithms.isEmpty(getName(road))
				&& !"alley".equals(road.getValue("service"));
		return unnamedService && !source.keepServiceRoad(road);
	}

	/** Groups the ring pieces that share nodes into one roundabout each. */
	private void findRoundabouts() {
		List<Roundabout> found = new ArrayList<>();
		for (RouteDataObject road : roads) {
			if (!road.roundabout() && !"circular".equals(road.getValue("junction"))) {
				continue;
			}
			Roundabout merged = new Roundabout();
			merged.ring.add(road);
			for (int i = 0; i < road.getPointsLength(); i++) {
				merged.nodes.add(nodeKey(road, i));
			}
			for (int i = found.size() - 1; i >= 0; i--) {
				Roundabout r = found.get(i);
				if (!Collections.disjoint(r.nodes, merged.nodes)) {
					merged.nodes.addAll(r.nodes);
					merged.ring.addAll(r.ring);
					found.remove(i);
				}
			}
			found.add(merged);
		}
		for (Roundabout r : found) {
			for (long node : r.nodes) {
				roundabouts.put(node, r);
			}
		}
	}

	List<RouteDataObject> getRoads() {
		return roads;
	}

	Collection<Long> getNodes() {
		return passages.keySet();
	}

	List<Passage> getPassages(long node) {
		List<Passage> list = passages.get(node);
		return list != null ? list : Collections.emptyList();
	}

	/** The roundabout a node belongs to, null if none. */
	Roundabout getRoundabout(long node) {
		return roundabouts.get(node);
	}

	/** Whether ways meet at a node: three directions or more, or a roundabout. */
	boolean isJunction(long node) {
		return roundabouts.containsKey(node) || countNeighbours(node) >= 3;
	}

	/** Number of directions leaving a node. */
	int countNeighbours(long node) {
		Set<Long> neighbours = new HashSet<>();
		for (Passage p : getPassages(node)) {
			if (p.index + 1 < p.road.getPointsLength()) {
				neighbours.add(nodeKey(p.road, p.index + 1));
			}
			if (p.index > 0) {
				neighbours.add(nodeKey(p.road, p.index - 1));
			}
		}
		return neighbours.size();
	}

	/** Number of different street names at a node: what makes it a junction of streets rather than of footways. */
	int countNamedStreets(long node) {
		Set<String> names = new HashSet<>();
		for (Passage p : getPassages(node)) {
			String name = getName(p.road);
			if (!Algorithms.isEmpty(name)) {
				names.add(name);
			}
		}
		return names.size();
	}

	String getName(RouteDataObject road) {
		return source.getName(road);
	}

	String getRef(RouteDataObject road) {
		return source.getRef(road);
	}

	/** The name of a roundabout ring, null if none. */
	String getName(Roundabout roundabout) {
		for (RouteDataObject road : roundabout.ring) {
			String name = getName(road);
			if (!Algorithms.isEmpty(name)) {
				return name;
			}
		}
		return null;
	}

	/** Points {lat, lon} of a road from index {@code from}, in the direction {@code dir} (1 or -1), over about {@code metres}. */
	List<double[]> getPoints(RouteDataObject road, int from, int dir, double metres) {
		List<double[]> points = new ArrayList<>();
		double done = 0;
		double[] prev = null;
		for (int i = from; i >= 0 && i < road.getPointsLength(); i += dir) {
			double[] p = {MapUtils.get31LatitudeY(road.getPoint31YTile(i)), MapUtils.get31LongitudeX(road.getPoint31XTile(i))};
			if (prev != null) {
				done += MapUtils.getDistance(prev[0], prev[1], p[0], p[1]);
			}
			points.add(p);
			prev = p;
			if (done >= metres) {
				break;
			}
		}
		return points;
	}

	/**
	 * The named street an unnamed way runs beside, between two of its points, or null: each of these points and the
	 * middle one within {@link #ALONG_STREET_MAX_DISTANCE} of the street, in its direction. At a corner, a footway is
	 * near both streets: the nearest one is kept.
	 */
	String getAlongStreet(double[] a, double[] b) {
		if (MapUtils.getDistance(a[0], a[1], b[0], b[1]) < MIN_DIRECTION_LENGTH) {
			return null;
		}
		double[] m = {(a[0] + b[0]) / 2, (a[1] + b[1]) / 2};
		double wayBearing = MapUtils.getInitialBearing(a[0], a[1], b[0], b[1]);
		double halfLength = MapUtils.getDistance(a[0], a[1], b[0], b[1]) / 2;
		String best = null;
		double bestDistance = Double.MAX_VALUE;
		for (RouteDataObject road : roads) {
			String highway = road.getHighway();
			if (highway == null || "footway".equals(highway) || "path".equals(highway) || "steps".equals(highway)
					|| !isNear(road, m, ALONG_STREET_MAX_DISTANCE + halfLength)) {
				continue;
			}
			String name = getName(road);
			if (Algorithms.isEmpty(name)) {
				continue;
			}
			double total = 0;
			for (double[] q : new double[][] {a, m, b}) {
				double[] segment = nearestSegment(road, q);
				double diff = Math.abs(MapUtils.degreesDiff(segment[1], wayBearing));
				if (segment[0] > ALONG_STREET_MAX_DISTANCE || Math.min(diff, 180 - diff) > ALONG_STREET_MAX_ANGLE) {
					total = Double.MAX_VALUE;
					break;
				}
				total += segment[0];
			}
			if (total < bestDistance) {
				bestDistance = total;
				best = name;
			}
		}
		return best;
	}

	/**
	 * Whether a point may be within {@code metres} of a road, from the box around the road: thousands of roads are
	 * loaded in a town, most are left out without measuring each segment.
	 */
	private boolean isNear(RouteDataObject road, double[] q, double metres) {
		int x = MapUtils.get31TileNumberX(q[1]);
		int y = MapUtils.get31TileNumberY(q[0]);
		// 31-bit tile units for these metres at this latitude, doubled as a margin
		double units = 2 * metres / MapUtils.getTileDistanceWidth(q[0], 31);
		int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
		for (int i = 0; i < road.getPointsLength(); i++) {
			minX = Math.min(minX, road.getPoint31XTile(i));
			maxX = Math.max(maxX, road.getPoint31XTile(i));
			minY = Math.min(minY, road.getPoint31YTile(i));
			maxY = Math.max(maxY, road.getPoint31YTile(i));
		}
		return x >= minX - units && x <= maxX + units && y >= minY - units && y <= maxY + units;
	}

	/** {metres, bearing} of the segment of a road nearest to a point. */
	private double[] nearestSegment(RouteDataObject road, double[] q) {
		double[] best = {Double.MAX_VALUE, 0};
		for (int i = 1; i < road.getPointsLength(); i++) {
			double lat1 = MapUtils.get31LatitudeY(road.getPoint31YTile(i - 1));
			double lon1 = MapUtils.get31LongitudeX(road.getPoint31XTile(i - 1));
			double lat2 = MapUtils.get31LatitudeY(road.getPoint31YTile(i));
			double lon2 = MapUtils.get31LongitudeX(road.getPoint31XTile(i));
			LatLon p = MapUtils.getProjection(q[0], q[1], lat1, lon1, lat2, lon2);
			double d = MapUtils.getDistance(q[0], q[1], p.getLatitude(), p.getLongitude());
			if (d < best[0]) {
				best = new double[] {d, MapUtils.getInitialBearing(lat1, lon1, lat2, lon2)};
			}
		}
		return best;
	}

	/**
	 * The first named way met along an unnamed one, from index {@code from} in the direction {@code dir}, within
	 * {@link #LEADS_TO_MAX_DISTANCE}; null if none. Only the loaded ways are seen.
	 */
	String getLeadsTo(RouteDataObject road, int from, int dir) {
		double done = 0;
		for (int i = from + dir; i >= 0 && i < road.getPointsLength(); i += dir) {
			done += MapUtils.getDistance(MapUtils.get31LatitudeY(road.getPoint31YTile(i - dir)),
					MapUtils.get31LongitudeX(road.getPoint31XTile(i - dir)),
					MapUtils.get31LatitudeY(road.getPoint31YTile(i)), MapUtils.get31LongitudeX(road.getPoint31XTile(i)));
			if (done > LEADS_TO_MAX_DISTANCE) {
				return null;
			}
			for (Passage q : getPassages(nodeKey(road, i))) {
				String name = q.road.getId() == road.getId() ? null : getName(q.road);
				if (!Algorithms.isEmpty(name)) {
					return name;
				}
			}
		}
		return null;
	}

	/** Key of the node at point {@code i} of a road: its 31-bit tile coordinates. */
	long nodeKey(RouteDataObject road, int i) {
		return ((long) road.getPoint31XTile(i) << 32) | road.getPoint31YTile(i);
	}

	double getLatitude(long node) {
		return MapUtils.get31LatitudeY((int) (node & 0xffffffffL));
	}

	double getLongitude(long node) {
		return MapUtils.get31LongitudeX((int) (node >>> 32));
	}
}
