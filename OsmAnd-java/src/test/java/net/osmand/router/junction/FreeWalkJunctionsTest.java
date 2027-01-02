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
import java.util.Collections;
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

	/**
	 * Rue Pasteur has an unnamed footway mapped along it, 8 m away, which joins nothing ahead: walking on it, the junction
	 * of the street is told, not nothing.
	 */
	@Test
	public void footwayAlongTheStreetDoesNotHideItsJunction() {
		List<Junction> ahead = junctions().findAhead(45.661425, 6.382256, 353);
		assertEquals(1, ahead.size());
		Junction junction = ahead.get(0);
		assertEquals(28, junction.getDistance(), 5);
		List<String> names = names(junction.getBranches());
		assertTrue(names.toString(), names.containsAll(Arrays.asList("Rue Pasteur", "Avenue du Champ de Mars")));
	}

	/** The same along Rue de la Gare, its footway 14 m away, up to the T junction with Rue des Tilleuls. */
	@Test
	public void farFootwayAlongTheStreetDoesNotHideItsJunction() {
		List<Junction> ahead = junctions().findAhead(45.630643, 6.314387, 86);
		assertEquals(1, ahead.size());
		Junction junction = ahead.get(0);
		assertEquals(JunctionShape.T, junction.getShape());
		assertTrue(names(junction.getBranches()).contains("Rue des Tilleuls"));
	}

	/** Route de Chambéry, 20 m before Carrefour de Tournon: the roundabout is still told when this close. */
	@Test
	public void roundaboutJustAhead() {
		List<Junction> ahead = junctions().findAhead(45.6413028, 6.3305604, 165);
		assertEquals(1, ahead.size());
		Junction roundabout = ahead.get(0);
		assertTrue(roundabout.isRoundabout());
		assertEquals("Carrefour de Tournon", roundabout.getRoundaboutName());
	}

	/**
	 * Rue du Nant Pugin reaches its roundabout by a straight piece of 126 m between two map points: 25 m before the
	 * ring, the street walked along must still be recognised as the entrance of the roundabout.
	 */
	@Test
	public void roundaboutAtTheEndOfALongStraightStreet() {
		List<Junction> ahead = junctions().findAhead(45.7500425, 6.4119653, -60);
		assertEquals(1, ahead.size());
		assertTrue(ahead.get(0).isRoundabout());
		assertEquals(25, ahead.get(0).getDistance(), 6);
	}

	@Test
	public void walkingEitherWayAlongTheQuay() {
		// On Quai des Allobroges, between the junction of Place Ferdinand Million (south) and others to the north
		List<Junction> south = junctions().findAhead(45.6776917, 6.3937667, 195);
		assertEquals(1, south.size());
		assertTrue(names(south.get(0).getBranches()).contains("Place Ferdinand Million"));
		List<Junction> north = junctions().findAhead(45.6776917, 6.3937667, 15);
		assertEquals(1, north.size());
		assertTrue(north.get(0).getId() != south.get(0).getId());
	}

	@Test
	public void noWayInTheWalkingDirection() {
		// Across Quai des Allobroges, which runs north
		assertEquals(Collections.emptyList(), junctions().findAhead(45.6776917, 6.3937667, 105));
	}
}
