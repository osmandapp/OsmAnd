package net.osmand.router;

import net.osmand.Location;
import net.osmand.util.MapUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Picks the track point to start following a track from ("Point of the track to navigate = Nearest point").
 * <p>
 * A plain argmin over the whole track breaks round trips: near the start of a loop the last point is often
 * the nearest one, and nothing of the track is left to follow (#25428, #13851, #11717). Here the track is
 * split into lines near the position: at the track start the whole track wins, elsewhere the nearest line going
 * the way the position moves (#15013); of lines equally near, the earliest one at the start and the one nearest
 * to the previous route on recalculation, so a loop, an out-and-back or a figure-eight starts from its beginning
 * instead of its end.
 */
public class TrackStartPointFinder {

	// same as the distance under which no connecting route segment is inserted
	private static final float SAME_PLACE_DISTANCE = 60;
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
	 *                                 the one nearest to that place is taken; a negative value when there is no
	 *                                 previous route
	 * @return index of the point to start from, 0 for an empty track or no position
	 */
	public int findStartIndex(Location position, float previousDistanceToFinish) {
		int size = track.size();
		if (position == null || size == 0) {
			return 0;
		}
		boolean recalculation = previousDistanceToFinish >= 0;
		// the tail of a loop or an out-and-back passes the start too: whichever way the position moves, start from
		// the beginning, even of a loop that never leaves the area; not on recalculation, the loop is driven already
		if (size == 1 || (!recalculation && track.get(0).distanceTo(position) <= SAME_PLACE_DISTANCE)) {
			return 0;
		}
		double[] dist = new double[size - 1];
		double[] fromStart = new double[size];
		double minDist = Double.MAX_VALUE;
		for (int s = 0; s < size - 1; s++) {
			dist[s] = segmentDistance(s, position);
			minDist = Math.min(minDist, dist[s]);
			fromStart[s + 1] = fromStart[s] + track.get(s).distanceTo(track.get(s + 1));
		}
		// lines: runs of segments near the position, as {first segment, last segment, nearest segment}; a line goes the
		// way of its nearest segment
		List<int[]> lines = new ArrayList<>();
		for (int s = 0; s < size - 1; s++) {
			int[] last = lines.isEmpty() ? null : lines.get(lines.size() - 1);
			if (dist[s] > minDist + SAME_PLACE_DISTANCE) {
				continue;
			} else if (last != null && last[1] == s - 1) {
				last[1] = s;
				last[2] = dist[s] < dist[last[2]] ? s : last[2];
			} else {
				lines.add(new int[] {s, s, s});
			}
		}
		boolean moving = !routePoints && position.hasBearing()
				&& (!position.hasSpeed() || position.getSpeed() >= MIN_SPEED_FOR_BEARING);
		double[] diff = new double[lines.size()];
		boolean fits = false;
		for (int i = 0; i < lines.size(); i++) {
			diff[i] = moving ? bearingDiff(lines.get(i)[2], position) : 0;
			fits |= diff[i] <= MAX_BEARING_DIFF;
		}
		if (!fits) {
			// no line goes the way the position moves: the nearest one is followed with a U-turn
			Arrays.fill(diff, 0);
		}
		double bestDist = Double.MAX_VALUE;
		for (int i = 0; i < lines.size(); i++) {
			if (diff[i] <= MAX_BEARING_DIFF) {
				bestDist = Math.min(bestDist, dist[lines.get(i)[2]]);
			}
		}
		// of lines as near within GPS error, those fitting the heading clearly better: next to a turn a pass may fit
		// it only by the other road
		double bestDiff = Double.MAX_VALUE;
		for (int i = 0; i < lines.size(); i++) {
			if (dist[lines.get(i)[2]] <= bestDist + SAME_ROAD_DISTANCE) {
				bestDiff = Math.min(bestDiff, diff[i]);
			}
		}
		// and of them the one nearest to where the previous route was, the earliest one at the start: laps of a loop,
		// a road driven twice the same way
		double previous = recalculation ? fromStart[size - 1] - previousDistanceToFinish : 0;
		int best = 0;
		double bestFromPrevious = Double.MAX_VALUE;
		for (int i = 0; i < lines.size(); i++) {
			int s = lines.get(i)[2];
			if (dist[s] <= bestDist + SAME_ROAD_DISTANCE && diff[i] <= bestDiff + MAX_BEARING_DIFF / 2
					&& Math.abs(fromStart[s] - previous) < bestFromPrevious) {
				best = track.get(s).distanceTo(position) <= track.get(s + 1).distanceTo(position) ? s : s + 1;
				bestFromPrevious = Math.abs(fromStart[s] - previous);
			}
		}
		return best;
	}

	private double segmentDistance(int segment, Location position) {
		Location a = track.get(segment);
		Location b = track.get(segment + 1);
		return MapUtils.getOrthogonalDistance(position.getLatitude(), position.getLongitude(),
				a.getLatitude(), a.getLongitude(), b.getLatitude(), b.getLongitude());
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
