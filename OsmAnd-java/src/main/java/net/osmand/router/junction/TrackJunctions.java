package net.osmand.router.junction;

import net.osmand.PlatformUtil;
import net.osmand.data.LatLon;
import net.osmand.router.junction.RoadNetwork.Roundabout;
import net.osmand.util.MapUtils;

import org.apache.commons.logging.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The junctions a track or a route goes through, searched by windows of {@link #WINDOW_LENGTH} metres ahead of the
 * user and kept until the user comes near the end of the window. Reads map files: never use it from the UI thread.
 */
public class TrackJunctions {

	private static final Log LOG = PlatformUtil.getLog(TrackJunctions.class);

	/** Metres: a node closer than this to the previous junction is a part of the same complex junction. */
	private static final double MERGE_DISTANCE = 20;
	/** Metres of track searched at once. */
	private static final double WINDOW_LENGTH = 1000;
	/** Metres: the window is searched again when less than this is left ahead of the user. */
	private static final double WINDOW_MIN_AHEAD = 300;
	/** Metres of track kept behind the user in the window, so that a junction just passed still has its context. */
	private static final double WINDOW_BEHIND = 50;

	private final RoadNetwork network;

	private ResampledTrack cachedTrack;
	private double windowStart;
	private double windowEnd;
	private List<Junction> cachedJunctions = Collections.emptyList();

	/** @param network a network of its own: it is cleared after each window search */
	public TrackJunctions(RoadNetwork network) {
		this.network = network;
	}

	/**
	 * @param from metres along the track of the user
	 * @return up to {@code max} junctions ahead of the user, nearest first
	 */
	public List<Junction> findAhead(ResampledTrack track, double from, int max) {
		if (track != cachedTrack || from < windowStart || from + WINDOW_MIN_AHEAD > windowEnd) {
			cachedTrack = track;
			windowStart = Math.max(0, from - WINDOW_BEHIND);
			windowEnd = from + WINDOW_LENGTH;
			try {
				cachedJunctions = search(track, track.indexAt(windowStart), track.indexAt(windowEnd));
			} catch (RuntimeException e) {
				// Map data errors (a map file being updated) must not break the position announcements
				LOG.error("Junction search failed", e);
				cachedJunctions = Collections.emptyList();
			} finally {
				// The junctions keep what they need: the roads are not kept between windows
				network.clear();
			}
		}
		List<Junction> ahead = new ArrayList<>(max);
		for (Junction junction : cachedJunctions) {
			if (junction.getDistance() > from && ahead.size() < max) {
				ahead.add(junction);
			}
		}
		return ahead;
	}

	private List<Junction> search(ResampledTrack track, int first, int last) {
		if (last - first < 1) {
			return Collections.emptyList();
		}
		List<LatLon> points = new ArrayList<>();
		for (int i = first; i <= last; i++) {
			points.add(new LatLon(track.getLatitude(i), track.getLongitude(i)));
		}
		if (!network.load(points)) {
			return Collections.emptyList();
		}
		JunctionLocator locator = new JunctionLocator(network, track, first, last, Double.NaN);

		// Candidates: nodes near the track where at least three ways meet, a roundabout counting once
		List<Candidate> candidates = new ArrayList<>();
		Set<Roundabout> seen = new HashSet<>();
		for (long node : network.getNodes()) {
			if (network.countNeighbours(node) < 3) {
				continue;
			}
			ResampledTrack.Projection p = locator.project(network.getLatitude(node), network.getLongitude(node));
			if (p.distance > JunctionLocator.MAX_DISTANCE_FROM_PATH) {
				continue;
			}
			Roundabout roundabout = network.getRoundabout(node);
			if (roundabout == null) {
				candidates.add(new Candidate(node, null, p.along));
			} else if (seen.add(roundabout)) {
				candidates.add(new Candidate(node, roundabout, locator.getAlongRange(roundabout)[0]));
			}
		}
		Collections.sort(candidates, (a, b) -> Double.compare(a.along, b.along));

		List<Junction> result = new ArrayList<>();
		Candidate previous = null;
		for (int i = 0; i < candidates.size(); i++) {
			Candidate c = candidates.get(i);
			if (c.roundabout != null) {
				addIfFound(result, locator.atRoundabout(c.roundabout));
				previous = null;
				continue;
			}
			if (previous != null && (c.along - previous.along < MERGE_DISTANCE || distance(c, previous) < MERGE_DISTANCE)) {
				continue;
			}
			// The nodes of one junction: the one where the most named streets meet stands for it. The first one along
			// the track was often a node of the footways of a square beside it, told as "passage" while the star of
			// five streets 15 m further was skipped. The group is measured from
			// its first node, so that it does not drift from one junction to the next.
			Candidate best = c;
			int bestNamed = network.countNamedStreets(c.node);
			for (int j = i + 1; j < candidates.size() && candidates.get(j).roundabout == null; j++) {
				Candidate other = candidates.get(j);
				if (other.along - c.along >= MERGE_DISTANCE && distance(other, c) >= MERGE_DISTANCE) {
					break;
				}
				int named = network.countNamedStreets(other.node);
				if (named > bestNamed) {
					bestNamed = named;
					best = other;
				}
			}
			addIfFound(result, locator.atNode(best.node, best.along));
			previous = best;
		}
		// A roundabout is placed at its entrance, which can be a little after where its candidate was sorted
		Collections.sort(result, (x, y) -> Double.compare(x.getDistance(), y.getDistance()));
		return result;
	}

	private void addIfFound(List<Junction> result, Junction junction) {
		if (junction != null) {
			result.add(junction);
		}
	}

	private double distance(Candidate a, Candidate b) {
		return MapUtils.getDistance(network.getLatitude(a.node), network.getLongitude(a.node),
				network.getLatitude(b.node), network.getLongitude(b.node));
	}

	/** A node where ways meet near the track, or the first node of a roundabout, with its distance along the track. */
	private static class Candidate {
		final long node;
		final Roundabout roundabout;
		final double along;

		Candidate(long node, Roundabout roundabout, double along) {
			this.node = node;
			this.roundabout = roundabout;
			this.along = along;
		}
	}
}
