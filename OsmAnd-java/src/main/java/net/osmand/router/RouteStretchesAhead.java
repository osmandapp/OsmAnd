package net.osmand.router;

import net.osmand.binary.RouteDataObject;
import net.osmand.data.QuadPointDouble;
import net.osmand.util.MapUtils;

import java.util.ArrayList;
import java.util.List;

public class RouteStretchesAhead {

	private static final double MERGE_JUNCTIONS_DISTANCE = 35;
	private static final int NEAR_JUNCTIONS = 2;
	private static final double MIDDLE_DISTANCE = 1000;
	private static final double FAR_DISTANCE = 5000;

	private final List<RouteSegmentResult> route;
	private final List<Stretch> stretches = new ArrayList<>();
	private int junctions;

	public static class RoadPart {
		public final RouteDataObject road;
		public final int startX31;
		public final int startY31;
		public final int endX31;
		public final int endY31;

		RoadPart(RouteDataObject road, int from, int to) {
			this.road = road;
			this.startX31 = road.getPoint31XTile(from);
			this.startY31 = road.getPoint31YTile(from);
			this.endX31 = road.getPoint31XTile(to);
			this.endY31 = road.getPoint31YTile(to);
		}

		public int getMiddleX31() {
			return (int) (((long) startX31 + endX31) / 2);
		}

		public int getMiddleY31() {
			return (int) (((long) startY31 + endY31) / 2);
		}

		public double getDistance() {
			return MapUtils.measuredDist31(startX31, startY31, endX31, endY31);
		}
	}

	public static class Stretch {
		public final List<RoadPart> parts = new ArrayList<>();
		public double start;
		public double distance;

		public double getEnd() {
			return start + distance;
		}

		public RoadPart getMiddlePart() {
			double passed = 0;
			for (RoadPart part : parts) {
				passed += part.getDistance();
				if (passed >= distance / 2) {
					return part;
				}
			}
			return parts.get(parts.size() - 1);
		}
	}

	public RouteStretchesAhead(List<RouteSegmentResult> route) {
		this.route = route;
	}

	public List<Stretch> getStretches() {
		return stretches;
	}

	public void calculate(int x31, int y31, double minDistanceToJunction) {
		stretches.clear();
		junctions = 0;
		if (route.isEmpty()) {
			return;
		}
		int startPoint = getNearestPointIndex(route.get(0), x31, y31);
		double distance = 0;
		double sinceJunction = 0;
		Stretch current = null;
		for (int i = 0; i < route.size(); i++) {
			RouteSegmentResult segment = route.get(i);
			int step = segment.isForwardDirection() ? 1 : -1;
			int from = i == 0 ? startPoint : segment.getStartPointIndex();
			for (int p = from; p != segment.getEndPointIndex(); p += step) {
				RoadPart part = new RoadPart(segment.getObject(), p, p + step);
				double length = part.getDistance();
				if (i == 0 && p == from) {
					length = MapUtils.measuredDist31(x31, y31, part.endX31, part.endY31);
				}
				distance += length;
				sinceJunction += length;
				if (current != null) {
					current.parts.add(part);
					current.distance += length;
				}
				if (!isJunction(i, p + step)) {
					continue;
				}
				if (current == null) {
					if (distance >= minDistanceToJunction) {
						current = new Stretch();
						current.start = distance;
						sinceJunction = 0;
					}
				} else if (sinceJunction >= MERGE_JUNCTIONS_DISTANCE) {
					if (addStretch(current)) {
						return;
					}
					current = new Stretch();
					current.start = distance;
					sinceJunction = 0;
				}
			}
		}
	}

	private boolean addStretch(Stretch stretch) {
		junctions++;
		double previous = stretches.isEmpty() ? 0 : stretches.get(stretches.size() - 1).start;
		boolean far = stretch.start >= FAR_DISTANCE && previous < FAR_DISTANCE;
		boolean middle = stretch.start >= MIDDLE_DISTANCE && previous < MIDDLE_DISTANCE;
		if (junctions <= NEAR_JUNCTIONS || middle || far) {
			stretches.add(stretch);
		}
		return junctions >= NEAR_JUNCTIONS && stretch.start >= FAR_DISTANCE;
	}

	private boolean isJunction(int index, int point) {
		RouteSegmentResult segment = route.get(index);
		RouteSegmentResult next = null;
		if (point == segment.getEndPointIndex()) {
			if (index + 1 >= route.size()) {
				return false;
			}
			next = route.get(index + 1);
		}
		RouteDataObject continuation = next != null ? next.getObject() : segment.getObject();
		if (segment.getObject().roundabout() && continuation.roundabout()) {
			return false;
		}
		return hasExit(segment, segment.getAttachedRoutes(point))
				|| next != null && hasExit(segment, next.getAttachedRoutes(next.getStartPointIndex()));
	}

	private boolean hasExit(RouteSegmentResult segment, List<RouteSegmentResult> attached) {
		for (RouteSegmentResult a : attached) {
			if (!isMinor(a.getObject()) || isMinor(segment.getObject())) {
				return true;
			}
		}
		return false;
	}

	private boolean isMinor(RouteDataObject road) {
		String highway = road.getHighway();
		return highway == null || "service".equals(highway) || "track".equals(highway)
				|| "footway".equals(highway) || "path".equals(highway) || "cycleway".equals(highway)
				|| "pedestrian".equals(highway) || "steps".equals(highway);
	}

	private int getNearestPointIndex(RouteSegmentResult segment, int x31, int y31) {
		RouteDataObject road = segment.getObject();
		int step = segment.isForwardDirection() ? 1 : -1;
		int nearest = segment.getStartPointIndex();
		double minDistance = Double.MAX_VALUE;
		for (int p = segment.getStartPointIndex(); p != segment.getEndPointIndex(); p += step) {
			QuadPointDouble pr = MapUtils.getProjectionPoint31(x31, y31,
					road.getPoint31XTile(p), road.getPoint31YTile(p),
					road.getPoint31XTile(p + step), road.getPoint31YTile(p + step));
			double distance = MapUtils.squareRootDist31((int) pr.x, (int) pr.y, x31, y31);
			if (distance < minDistance) {
				minDistance = distance;
				nearest = p;
			}
		}
		return nearest;
	}
}
