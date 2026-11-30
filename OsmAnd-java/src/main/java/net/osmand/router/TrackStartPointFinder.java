package net.osmand.router;

import net.osmand.Location;
import net.osmand.util.MapUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Picks the track point to start following a track from ("Point of the track to navigate = Nearest point").
 * <p>
 * A plain argmin over the whole track breaks round trips: near the start of a loop the last point is often
 * the nearest one, and nothing of the track is left to follow (#25428, #13851, #11717). Here the track is
 * split into lines near the position: at the track start the whole track wins, elsewhere the nearest line going
 * the way the position moves (#15013), or, of lines equally near, the earliest one at the start and the one
 * nearest to the previous position on the track on recalculation, so a loop, an out-and-back or a figure-eight
 * starts from its beginning instead of its end, and a road driven twice is followed on the pass of the heading.
 */
public class TrackStartPointFinder {

	// same as the distance under which no connecting route segment is inserted
	private static final float SAME_PLACE_DISTANCE = 60;
	// lines of the track this much farther than the nearest one may still be the one to follow
	private static final double NEAR_DISTANCE = 30;
	private static final float MIN_SPEED_FOR_BEARING = 1;
	private static final double MAX_BEARING_DIFF = 90;
	// GPS error: lines this much farther than the nearest one are as near as it
	private static final double SAME_ROAD_DISTANCE = 10;
	// neighbouring points of a recorded track jitter by a few metres
	private static final float MIN_BEARING_DISTANCE = 20;

	private final List<Location> track;
	// route points are joined by routes calculated later, the bearing between two of them is not the way to go
	private final boolean routePoints;

	public TrackStartPointFinder(List<Location> track) {
		this(track, false);
	}

	public TrackStartPointFinder(List<Location> track, boolean routePoints) {
		this.track = track;
		this.routePoints = routePoints;
	}

	/**
	 * @param previousDistanceToFinish on recalculation what was left of the previous route: of lines equally near,
	 *                                 the one nearest to that place on the track is taken; a negative value when
	 *                                 there is no previous route
	 * @return index of the point to start from, 0 for an empty track or no position
	 */
	public int findStartIndex(Location position, float previousDistanceToFinish) {
		int size = track.size();
		if (position == null || size == 0) {
			return 0;
		}
		boolean recalculation = previousDistanceToFinish >= 0;
		// the tail of a loop or an out-and-back passes the start too: whichever way the position moves, start from
		// the beginning, even of a loop that never leaves the area. Not on recalculation, the loop is driven already
		if (size == 1 || (!recalculation && track.get(0).distanceTo(position) <= SAME_PLACE_DISTANCE)) {
			return 0;
		}
		double[] segDist = new double[size - 1];
		double[] fromStart = new double[size];
		double minDist = Double.MAX_VALUE;
		for (int s = 0; s < size - 1; s++) {
			segDist[s] = segmentDistance(s, position);
			minDist = Math.min(minDist, segDist[s]);
			fromStart[s + 1] = fromStart[s] + track.get(s).distanceTo(track.get(s + 1));
		}
		boolean moving = !routePoints && position.hasBearing()
				&& (!position.hasSpeed() || position.getSpeed() >= MIN_SPEED_FOR_BEARING);
		// lines as {first segment, last segment, nearest segment}
		List<int[]> lines = new ArrayList<>();
		for (int s = 0; s < size - 1; s++) {
			if (segDist[s] > minDist + NEAR_DISTANCE) {
				continue;
			}
			int[] line = lines.isEmpty() ? null : lines.get(lines.size() - 1);
			if (line == null || line[1] != s - 1) {
				lines.add(new int[] {s, s, s});
			} else {
				line[1] = s;
				// a repeated point has no direction of its own
				if (segDist[s] < segDist[line[2]] || fromStart[line[2]] == fromStart[line[2] + 1]) {
					line[2] = s;
				}
			}
		}
		// lines going the way the position moves; when none does, all of them, to be followed with a U-turn. The way
		// a line goes is that of its segment nearest to the position: next to a turn the other road does not count
		List<int[]> candidates = new ArrayList<>();
		for (int[] line : lines) {
			if (!moving || lineBearingDiff(line, segDist, position) <= MAX_BEARING_DIFF) {
				candidates.add(line);
			}
		}
		boolean fits = moving && !candidates.isEmpty();
		if (candidates.isEmpty()) {
			candidates = lines;
		}
		double bestDist = Double.MAX_VALUE;
		for (int[] line : candidates) {
			bestDist = Math.min(bestDist, segDist[line[2]]);
		}
		// of lines equally near (a road driven twice the same way, laps of a loop) the earliest one at the start, the
		// one nearest to where the previous route was on recalculation
		double previous = recalculation ? fromStart[size - 1] - previousDistanceToFinish : 0;
		double minDiff = Double.MAX_VALUE;
		for (int[] line : candidates) {
			if (fits && segDist[line[2]] <= bestDist + SAME_ROAD_DISTANCE) {
				minDiff = Math.min(minDiff, lineBearingDiff(line, segDist, position));
			}
		}
		int[] best = new int[] {0, 0};
		double bestFromPrevious = Double.MAX_VALUE;
		for (int[] line : candidates) {
			if (segDist[line[2]] <= bestDist + SAME_ROAD_DISTANCE
					&& (!fits || lineBearingDiff(line, segDist, position) <= minDiff + MAX_BEARING_DIFF / 2)) {
				double fromPrevious = Math.abs(projection(line[2], position, fromStart) - previous);
				if (fromPrevious < bestFromPrevious) {
					best = line;
					bestFromPrevious = fromPrevious;
				}
			}
		}
		int nearest = best[0];
		for (int i = best[0]; i <= best[1] + 1; i++) {
			if (track.get(i).distanceTo(position) < track.get(nearest).distanceTo(position)) {
				nearest = i;
			}
		}
		return nearest;
	}

	// the heading fit of a line: the best of its segments as near as its nearest one within GPS error. A route has
	// points only at turns, and next to a turn the nearest segment may be the other road by a fraction of a metre
	private double lineBearingDiff(int[] line, double[] segDist, Location position) {
		double diff = 180;
		for (int s = line[0]; s <= line[1]; s++) {
			if (segDist[s] <= segDist[line[2]] + SAME_ROAD_DISTANCE && track.get(s).distanceTo(track.get(s + 1)) > 0) {
				diff = Math.min(diff, bearingDiff(s, position));
			}
		}
		return diff;
	}

	private double segmentDistance(int segment, Location position) {
		Location a = track.get(segment);
		Location b = track.get(segment + 1);
		return MapUtils.getOrthogonalDistance(position.getLatitude(), position.getLongitude(),
				a.getLatitude(), a.getLongitude(), b.getLatitude(), b.getLongitude());
	}

	// how far along the track the position projects onto the segment
	private double projection(int segment, Location position, double[] fromStart) {
		Location a = track.get(segment);
		Location b = track.get(segment + 1);
		return fromStart[segment] + a.distanceTo(b) * MapUtils.getProjectionCoeff(position.getLatitude(),
				position.getLongitude(), a.getLatitude(), a.getLongitude(), b.getLatitude(), b.getLongitude());
	}

	// difference of the heading from the way the track goes on over MIN_BEARING_DISTANCE from where the position
	// projects onto the segment: a jittery recorded track is smoothed, and a line turning away right there does
	// not go the way of a position moving on
	private double bearingDiff(int segment, Location position) {
		Location a = track.get(segment);
		Location b = track.get(segment + 1);
		double at = a.distanceTo(b) * MapUtils.getProjectionCoeff(position.getLatitude(), position.getLongitude(),
				a.getLatitude(), a.getLongitude(), b.getLatitude(), b.getLongitude());
		Location from = along(segment, at);
		Location to = along(segment, at + MIN_BEARING_DISTANCE);
		// at the track end nothing is ahead: the segment itself is the way the track goes there
		double bearing = from.distanceTo(to) > 0 ? from.bearingTo(to) : a.bearingTo(b);
		double diff = Math.abs(bearing - position.getBearing()) % 360;
		return Math.min(diff, 360 - diff);
	}

	// the point of the track this far along it from the start of the segment, clamped to the track end
	private Location along(int segment, double offset) {
		while (segment < track.size() - 1 && offset >= track.get(segment).distanceTo(track.get(segment + 1))) {
			offset -= track.get(segment).distanceTo(track.get(segment + 1));
			segment++;
		}
		if (segment >= track.size() - 1) {
			return track.get(segment);
		}
		Location a = track.get(segment);
		Location b = track.get(segment + 1);
		double f = offset / a.distanceTo(b);
		return new Location("", a.getLatitude() + f * (b.getLatitude() - a.getLatitude()),
				a.getLongitude() + f * (b.getLongitude() - a.getLongitude()));
	}
}
