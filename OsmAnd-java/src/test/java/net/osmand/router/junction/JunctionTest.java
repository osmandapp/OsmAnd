package net.osmand.router.junction;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import net.osmand.data.LatLon;
import net.osmand.router.junction.Junction.Branch;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class JunctionTest {

	/** A junction reached going north, the user coming from the branch at 180; others at the given bearings. */
	private static Junction arrivingNorth(double... bearings) {
		List<Branch> branches = new ArrayList<>();
		Branch origin = branch(180);
		branches.add(origin);
		for (double b : bearings) {
			branches.add(branch(b));
		}
		return new Junction(1, new LatLon(0, 0), 0, branches, origin, null, 0, Double.NaN, false, null);
	}

	private static Branch branch(double bearing) {
		return new Branch(bearing, null, "residential", null, null, null, new LatLon(0, 0), null, null);
	}

	@Test
	public void threeBranchesShapes() {
		assertEquals(JunctionShape.SIDE_RIGHT, arrivingNorth(0, 90).getShape());
		assertEquals(JunctionShape.SIDE_LEFT, arrivingNorth(5, -80).getShape());
		assertEquals(JunctionShape.BACK_RIGHT, arrivingNorth(0, 150).getShape());
		assertEquals(JunctionShape.T, arrivingNorth(-90, 90).getShape());
		assertEquals(JunctionShape.T, arrivingNorth(-70, 110).getShape());
		assertEquals(JunctionShape.FORK, arrivingNorth(-40, 40).getShape());
		// The way bends 40 degrees while a street leaves at right angle on the other side
		assertEquals(JunctionShape.SIDE_LEFT, arrivingNorth(40, -90).getShape());
	}

	@Test
	public void fourBranchesShapes() {
		assertEquals(JunctionShape.CROSS, arrivingNorth(-90, 0, 90).getShape());
		assertEquals(JunctionShape.X, arrivingNorth(-130, 0, 50).getShape());
		assertEquals(JunctionShape.FAN, arrivingNorth(-40, 0, 40).getShape());
	}

	@Test
	public void manyBranchesShapes() {
		assertEquals(JunctionShape.STAR, arrivingNorth(-108, -36, 36, 108).getShape());
		assertEquals(JunctionShape.FAN, arrivingNorth(-90, -30, 30, 90).getShape());
		// Four streets crowded on the right: not a star
		assertNull(arrivingNorth(20, 50, 80, 110).getShape());
	}

	@Test
	public void clockHoursFromArrivalStreet() {
		Junction j = arrivingNorth(-90, 0, 90);
		List<Branch> b = j.getBranches();
		assertEquals(9, j.getClockHour(b.get(1)));
		assertEquals(12, j.getClockHour(b.get(2)));
		assertEquals(3, j.getClockHour(b.get(3)));
		assertEquals(6, j.getClockHour(b.get(0)));
	}

	@Test
	public void streetGoingOnWithABendToldStraightOn() {
		Junction j = arrivingNorth(-28, 118, -63);
		List<Branch> b = j.getBranches();
		assertEquals(12, j.getClockHour(b.get(1)));
		assertEquals(4, j.getClockHour(b.get(2)));
		assertEquals(10, j.getClockHour(b.get(3)));
	}

	@Test
	public void forkKeepsItsClockHours() {
		Junction j = arrivingNorth(-30, 30);
		List<Branch> b = j.getBranches();
		assertEquals(11, j.getClockHour(b.get(1)));
		assertEquals(1, j.getClockHour(b.get(2)));
	}

	@Test
	public void othersLeaveOutOriginAndTaken() {
		List<Branch> branches = new ArrayList<>();
		Branch origin = branch(180), taken = branch(0), side = branch(90);
		branches.add(origin);
		branches.add(taken);
		branches.add(side);
		Junction j = new Junction(1, new LatLon(0, 0), 0, branches, origin, taken, 0, Double.NaN, false, null);
		assertEquals(1, j.getOthers().size());
		assertEquals(side, j.getOthers().get(0));
	}
}
