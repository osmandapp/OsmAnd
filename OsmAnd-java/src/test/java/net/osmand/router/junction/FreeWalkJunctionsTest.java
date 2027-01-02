package net.osmand.router.junction;

import static net.osmand.router.junction.JunctionTestRoads.names;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/** Junctions around a user walking without route nor track, over the roads of Albertville of {@link JunctionTestRoads}. */
public class FreeWalkJunctionsTest {

	private static JunctionTestRoads roads;

	@BeforeClass
	public static void open() throws IOException {
		roads = new JunctionTestRoads();
	}

	@AfterClass
	public static void close() throws IOException {
		if (roads != null) {
			roads.close();
		}
	}

	private static FreeWalkJunctions junctions() {
		return new FreeWalkJunctions(new RoadNetwork(roads));
	}

	@Test
	public void nearestJunctionInTheCentre() {
		// On Cours de l'Hôtel de Ville, 10 m south of the junction of the town centre
		Junction nearest = junctions().findNearest(45.6763967, 6.3932866, 0, 100);
		assertNotNull(nearest);
		assertEquals(10, nearest.getDistance(), 1);
		List<String> names = names(nearest.getBranches());
		assertEquals(4, names.size());
		assertTrue(names.toString(), names.containsAll(Arrays.asList("Cours de l'Hôtel de Ville", "Quai des Allobroges",
				"Rue Gambetta")));
	}

	@Test
	public void noJunctionInReach() {
		assertNull(junctions().findNearest(45.6763967, 6.3932866, 0, 5));
	}
}
