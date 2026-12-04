package net.osmand;

import static org.junit.Assert.assertArrayEquals;

import net.osmand.data.LatLon;

import org.junit.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class TspAntTest {

	// Ten map markers sorted "door to door" from the first one, as SortMarkersTask does.
	private static final double[][] MARKERS = {
			{50.4501, 30.5234}, {50.4547, 30.5238}, {50.4433, 30.5157}, {50.4410, 30.5300}, {50.4600, 30.5100},
			{50.4480, 30.5400}, {50.4520, 30.5050}, {50.4380, 30.5200}, {50.4650, 30.5300}, {50.4460, 30.5000}};
	private static final int[] SHORTEST_ORDER = {0, 1, 8, 4, 6, 9, 2, 7, 3, 5};

	// With this seed an ant reaches its last marker over an edge whose weight has underflowed to 0
	// as its trail evaporated, so every probability is 0 / 0 = NaN and no town is selected.
	// A change in how TspAnt draws random numbers needs another seed that fails without the fallback.
	private static final long SEED_WITH_VANISHED_TRAIL = 150;

	@Test
	public void solveWhenTrailToLastTownHasVanished() throws Exception {
		assertArrayEquals(SHORTEST_ORDER, solve(SEED_WITH_VANISHED_TRAIL));
	}

	private static int[] solve(long seed) throws Exception {
		List<LatLon> markers = new ArrayList<>();
		for (double[] marker : MARKERS) {
			markers.add(new LatLon(marker[0], marker[1]));
		}
		LatLon start = markers.remove(0);
		TspAnt tsp = new TspAnt().readGraph(markers, start, null);
		Field rand = TspAnt.class.getDeclaredField("rand");
		rand.setAccessible(true);
		rand.set(tsp, new Random(seed));
		return tsp.solve();
	}
}
