package net.osmand.router;

import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;

import java.util.ArrayList;
import java.util.List;

public class RoundaboutTurn {
	private final List<RouteSegmentResult> routeSegmentResults;
	private final RouteSegmentResult current;
	private final RouteSegmentResult prev;
	private final int iteration;
	private final boolean roundabout;
	private final boolean miniRoundabout;
	private final boolean prevRoundabout;
	private final boolean leftSide;
	// least total turn (degrees) along the passed roundabout part to trust its direction
	private static final double MIN_ROUNDABOUT_TURN_SUM = 30;

	public RoundaboutTurn(List<RouteSegmentResult> routeSegmentResults, int i, boolean leftSide) {
		this.routeSegmentResults = routeSegmentResults;
		this.leftSide = leftSide;
		iteration = i;
		current = routeSegmentResults.size() > i ? routeSegmentResults.get(i) : null;
		prev = i > 0 && routeSegmentResults.size() > i ? routeSegmentResults.get(i - 1) : null;
		roundabout = current != null && current.getObject().roundabout();
		prevRoundabout = prev != null && prev.getObject().roundabout();
		miniRoundabout = isMiniRoundabout(prev, current);
	}

	public boolean isRoundaboutExist() {
		return roundabout || miniRoundabout || prevRoundabout;
	}

	public TurnType getRoundaboutType() {
		if (prev == null || current == null) {
			return null;
		}
		if (prevRoundabout) {
			// already analyzed!
			return null;
		}
		if (roundabout) {
			return processRoundaboutTurn();
		}
		if (miniRoundabout) {
			return processMiniRoundaboutTurn();
		}
		return null;
	}

	private boolean isMiniRoundabout(RouteSegmentResult prev, RouteSegmentResult current) {
		if (prev == null || current == null) {
			return false;
		}
		int[] prevTypes = prev.getObject().getPointTypes(prev.getEndPointIndex());
		int[] currentTypes = current.getObject().getPointTypes(current.getStartPointIndex());
		if (prevTypes != null && currentTypes != null) {
			int miniType = prev.getObject().region.searchRouteEncodingRule("highway", "mini_roundabout");
			if (miniType < 0) {
				return false;
			}
			boolean p = false;
			boolean c = false;
			for (int t : prevTypes) {
				if (t == miniType) {
					p = true;
					break;
				}
			}
			for (int t : currentTypes) {
				if (t == miniType) {
					c = true;
					break;
				}
			}
			return p && c;
		}
		return false;
	}

	private TurnType processRoundaboutTurn() {
		int exit = 1;
		RouteSegmentResult last = current;
		RouteSegmentResult firstRoundabout = current;
		List<Float> turnAngles = new ArrayList<>();
		for (int j = iteration; j < routeSegmentResults.size(); j++) {
			RouteSegmentResult rnext = routeSegmentResults.get(j);
			last = rnext;
			if (rnext.getObject().roundabout()) {
				boolean plus = rnext.getStartPointIndex() < rnext.getEndPointIndex();
				int k = rnext.getStartPointIndex();
				if (j == iteration) {
					// first exit could be immediately after roundabout enter
//					k = plus ? k + 1 : k - 1;
				}
				while (k != rnext.getEndPointIndex()) {
					int attachedRoads = rnext.getAttachedRoutes(k).size();
					if (attachedRoads > 0) {
						exit++;
//						rnext.getAttachedRoutes(k).
						float turnAngle = calculateRoundaboutTurnAngle(rnext, firstRoundabout, k);
						turnAngles.add(turnAngle);
					}
					k = plus ? k + 1 : k - 1;
				}
			} else {
				break;
			}
		}
		// combine all roundabouts
		TurnType t = TurnType.getExitTurn(exit, 0, isClockwise(leftSide));
		t.setTurnAngle(calculatePassedTurnAngle(last, t.isLeftSide()));
		t.setOtherTurnAngles(turnAngles);
		return t;
	}

	/**
	 * Direction the route goes round, taken from the geometry of the roundabout ways it passes:
	 * junction=circular may be two-way (#13497), so the driving side alone is not enough.
	 * Returns defaultValue when the passed part turns too little to tell.
	 */
	private boolean isClockwise(boolean defaultValue) {
		double turnSum = 0;
		int px = 0, py = 0;
		double pdx = 0, pdy = 0;
		boolean hasPoint = false, hasDirection = false;
		for (int j = iteration; j < routeSegmentResults.size(); j++) {
			RouteSegmentResult s = routeSegmentResults.get(j);
			if (!s.getObject().roundabout()) {
				break;
			}
			boolean plus = s.getStartPointIndex() < s.getEndPointIndex();
			for (int k = s.getStartPointIndex(); ; k = plus ? k + 1 : k - 1) {
				int x = s.getObject().getPoint31XTile(k);
				int y = s.getObject().getPoint31YTile(k);
				if (hasPoint && (x != px || y != py)) {
					double dx = x - px, dy = y - py;
					if (hasDirection) {
						turnSum += Math.toDegrees(Math.atan2(pdx * dy - pdy * dx, pdx * dx + pdy * dy));
					}
					pdx = dx;
					pdy = dy;
					hasDirection = true;
				}
				px = x;
				py = y;
				hasPoint = true;
				if (k == s.getEndPointIndex()) {
					break;
				}
			}
		}
		if (Math.abs(turnSum) < MIN_ROUNDABOUT_TURN_SUM) {
			return defaultValue;
		}
		// y31 grows to the south, so a positive turn is clockwise on the map
		return turnSum > 0;
	}

	private float calculatePassedTurnAngle(RouteSegmentResult last, boolean clockwise) {
		double sum = 0;
		double bearing = prev.getBearingEnd();
		for (int j = iteration; j < routeSegmentResults.size(); j++) {
			RouteSegmentResult s = routeSegmentResults.get(j);
			if (!s.getObject().roundabout()) {
				break;
			}
			int step = s.getStartPointIndex() < s.getEndPointIndex() ? 1 : -1;
			for (int k = s.getStartPointIndex(); k != s.getEndPointIndex(); k += step) {
				double dx = s.getObject().getPoint31XTile(k + step) - s.getObject().getPoint31XTile(k);
				double dy = s.getObject().getPoint31YTile(k + step) - s.getObject().getPoint31YTile(k);
				if (dx != 0 || dy != 0) {
					double next = Math.toDegrees(Math.atan2(dx, -dy));
					sum += MapUtils.degreesDiff(next, bearing);
					bearing = next;
				}
			}
		}
		if (!last.getObject().roundabout()) {
			sum += MapUtils.degreesDiff(last.getBearingBegin(), bearing);
		}
		return (float) (clockwise ? Math.max(-179, Math.min(180, sum)) : Math.max(-180, Math.min(179, sum)));
	}

	private float calculateRoundaboutTurnAngle(RouteSegmentResult segment, RouteSegmentResult firstRoundabout, int ind) {
		float turnAngle;
		// usually covers more than expected
		float turnAngleBasedOnOutRoads = (float) MapUtils.degreesDiff(
				segment.getBearingBegin(ind, RouteSegmentResult.DIST_BEARING_DETECT), prev.getBearingEnd());
		// Angle based on circle method tries
		// 1. to calculate antinormal to roundabout circle on roundabout entrance and
		// 2. normal to roundabout circle on roundabout exit
		// 3. calculate angle difference
		// This method doesn't work if you go from S to N touching only 1 point of roundabout,
		// but it is very important to identify very sharp or very large angle to understand did you pass whole roundabout or small entrance
		float turnAngleBasedOnCircle = (float) -MapUtils.degreesDiff(firstRoundabout.getBearingBegin(), 
				segment.getBearingEnd(ind, RouteSegmentResult.DIST_BEARING_DETECT) + 180);
		if (Math.abs(turnAngleBasedOnOutRoads) > 120) {
			// correctly identify if angle is +- 180, so we approach from left or right side
			turnAngle = turnAngleBasedOnCircle;
		} else {
			turnAngle = turnAngleBasedOnOutRoads;
		}
		return turnAngle;
	}

	private TurnType processMiniRoundaboutTurn() {
		List<RouteSegmentResult> attachedRoutes = current.getAttachedRoutes(current.getStartPointIndex());
		boolean clockwise = current.getObject().isClockwise(leftSide);
		if(!Algorithms.isEmpty(attachedRoutes)) {
			RoadSplitStructure rs = calculateSimpleRoadSplitStructure(attachedRoutes);
			int rightAttaches = rs.roadsOnRight;
			int leftAttaches = rs.roadsOnLeft;
			int exit = 1;
			if (clockwise) {
				exit += leftAttaches;
			} else {
				exit += rightAttaches;
			}
			TurnType t = TurnType.getExitTurn(exit, 0, leftSide);
			float turnAngleBasedOnOutRoads = (float) MapUtils.degreesDiff(current.getBearingBegin(), prev.getBearingEnd());
			float turnAngleBasedOnCircle = (float) -MapUtils.degreesDiff(current.getBearingBegin(), prev.getBearingEnd() + 180);
			if (Math.abs(turnAngleBasedOnOutRoads) > 120) {
				t.setTurnAngle(turnAngleBasedOnCircle) ;
			} else {
				t.setTurnAngle(turnAngleBasedOnOutRoads) ;
			}
			return t;
		}
		return null;
	}

	private RoadSplitStructure calculateSimpleRoadSplitStructure(List<RouteSegmentResult> attachedRoutes) {
		double prevAngle = MapUtils.normalizeDegrees360(prev.getBearingBegin() - 180);
		double currentAngle = MapUtils.normalizeDegrees360(current.getBearingBegin());
		RoadSplitStructure rs = new RoadSplitStructure();
		for (RouteSegmentResult attached : attachedRoutes) {
			double attachedAngle = MapUtils.normalizeDegrees360(attached.getBearingBegin());
			boolean rightSide;
			if (prevAngle > currentAngle) {
				rightSide = attachedAngle > currentAngle && attachedAngle < prevAngle;
			} else {
				boolean leftSide = attachedAngle > prevAngle && attachedAngle < currentAngle;
				rightSide = !leftSide;
			}

			if (rightSide) {
				rs.roadsOnRight++;
			} else {
				rs.roadsOnLeft++;
			}
		}
		return rs;
	}
}
