package net.osmand.router.junction;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.util.MapUtils;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ResampledTrackTest {

	private static final double LAT = 50.0;
	private static final double LON = 10.0;
	/** Degrees of latitude per metre, near enough. */
	private static final double LAT_PER_METRE = 1 / 111200.0;
	private static final double LON_PER_METRE = 1 / (111320.0 * Math.cos(Math.toRadians(LAT)));

	/** A track going north for {@code north} metres then east for {@code east} metres, by points 50 m apart. */
	private static List<WptPt> northThenEast(double north, double east) {
		List<WptPt> points = new ArrayList<>();
		for (double m = 0; m <= north; m += 50) {
			points.add(new WptPt(LAT + m * LAT_PER_METRE, LON));
		}
		for (double m = 50; m <= east; m += 50) {
			points.add(new WptPt(LAT + north * LAT_PER_METRE, LON + m * LON_PER_METRE));
		}
		return points;
	}

	@Test
	public void resamplesEveryStep() {
		ResampledTrack track = new ResampledTrack(northThenEast(200, 0), Collections.emptyList());
		assertEquals(200, track.getLength(), 2);
		assertEquals(21, track.size(), 1);
	}

	@Test
	public void projectsAPointBesideTheTrack() {
		ResampledTrack track = new ResampledTrack(northThenEast(200, 0), Collections.emptyList());
		ResampledTrack.Projection p = track.project(LAT + 105 * LAT_PER_METRE, LON + 8 * LON_PER_METRE);
		assertEquals(105, p.along, 2);
		assertEquals(8, p.distance, 1);
		assertEquals(0, MapUtils.degreesDiff(p.bearing, 0), 2);
	}

	@Test
	public void findsTheRightTurn() {
		ResampledTrack track = new ResampledTrack(northThenEast(200, 200), Collections.emptyList());
		ResampledTrack.Turn turn = track.getNextTurn(0);
		assertNotNull(turn);
		assertEquals(200, turn.along, 15);
		assertTrue(turn.angle > 60);
		assertNull(track.getNextTurn(260));
	}

	@Test
	public void findsAClimb() {
		List<WptPt> points = northThenEast(600, 0);
		// Flat for 200 m, then 10 % up
		for (int i = 0; i < points.size(); i++) {
			points.get(i).setEle(Math.max(0, i * 50 - 200) * 0.1);
		}
		ResampledTrack track = new ResampledTrack(points, Collections.emptyList());
		ResampledTrack.SlopeChange change = track.getNextSlopeChange(0);
		assertNotNull(change);
		assertEquals(1, change.direction);
		assertEquals(10, change.grade, 2);
		assertTrue(change.along > 100 && change.along < 220);
	}

	@Test
	public void keepsNamedWaypointsNearTheTrack() {
		WptPt near = new WptPt(LAT + 120 * LAT_PER_METRE, LON + 20 * LON_PER_METRE);
		near.setName("Fountain");
		WptPt far = new WptPt(LAT + 120 * LAT_PER_METRE, LON + 500 * LON_PER_METRE);
		far.setName("Hotel");
		List<WptPt> waypoints = new ArrayList<>();
		waypoints.add(near);
		waypoints.add(far);
		ResampledTrack track = new ResampledTrack(northThenEast(200, 0), waypoints);
		ResampledTrack.NamedPoint next = track.getNextNamedPoint(0);
		assertNotNull(next);
		assertEquals("Fountain", next.name);
		assertNull(track.getNextNamedPoint(130));
	}
}
