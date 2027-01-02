package net.osmand.router.junction;

import static net.osmand.router.junction.JunctionTestRoads.names;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import net.osmand.router.junction.Junction.Branch;
import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.util.MapUtils;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The junctions along a track, over the roads of Albertville of {@link JunctionTestRoads}. */
public class TrackJunctionsTest {

	/** Where Cours de l'Hôtel de Ville, Quai des Allobroges and Rue Gambetta meet, in the town centre. */
	private static final double CENTRE_LAT = 45.6764848;
	private static final double CENTRE_LON = 6.3933215;
	/** Metres: the nodes of one junction are merged up to 20 m apart. */
	private static final double SAME_JUNCTION = 25;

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

	/** A track through the given {lat, lon} points. */
	private static ResampledTrack track(double... latLon) {
		List<WptPt> points = new ArrayList<>();
		for (int i = 0; i < latLon.length; i += 2) {
			points.add(new WptPt(latLon[i], latLon[i + 1]));
		}
		return new ResampledTrack(points, Collections.emptyList());
	}

	private static Junction findAt(List<Junction> junctions, double lat, double lon) {
		for (Junction j : junctions) {
			if (MapUtils.getDistance(lat, lon, j.getLocation().getLatitude(), j.getLocation().getLongitude()) < SAME_JUNCTION) {
				return j;
			}
		}
		return null;
	}

	private static List<Junction> findAhead(ResampledTrack track) {
		return new TrackJunctions(new RoadNetwork(roads)).findAhead(track, 0, 5);
	}

	@Test
	public void straightOnAtTheCentre() {
		// North along Cours de l'Hôtel de Ville, then on along Quai des Allobroges
		ResampledTrack track = track(45.6760294, 6.3931498, CENTRE_LAT, CENTRE_LON, 45.6772101, 6.3935897,
				45.6779222, 6.3938445);
		Junction centre = findAt(findAhead(track), CENTRE_LAT, CENTRE_LON);
		assertNotNull(centre);
		Branch taken = centre.getTaken();
		assertNotNull(taken);
		assertEquals("Quai des Allobroges", taken.getName());
		assertEquals(12, centre.getClockHour(taken), 1);
		assertTrue(names(centre.getOthers()).contains("Rue Gambetta"));
	}

	@Test
	public void turnLeftAtTheCentre() {
		// North along Cours de l'Hôtel de Ville, then left into Rue Gambetta
		ResampledTrack track = track(45.6760294, 6.3931498, CENTRE_LAT, CENTRE_LON, 45.6765373, 6.3931605,
				45.6769702, 6.3925490, 45.6775474, 6.3917390);
		Junction centre = findAt(findAhead(track), CENTRE_LAT, CENTRE_LON);
		assertNotNull(centre);
		Branch taken = centre.getTaken();
		assertNotNull(taken);
		assertEquals("Rue Gambetta", taken.getName());
		int hour = centre.getClockHour(taken);
		assertTrue("Rue Gambetta leaves on the left, not at " + hour, hour >= 9 && hour <= 11);
		assertTrue(names(centre.getOthers()).contains("Quai des Allobroges"));
	}

	/** Carrefour de Tournon, reached from the north by Route de Chambéry and left to the south. */
	@Test
	public void throughANamedRoundabout() {
		ResampledTrack track = track(45.6415804, 6.3304344, 45.6413028, 6.3305604, 45.6412166, 6.3308287,
				45.6409784, 6.3309520, 45.6407234, 6.3309896, 45.6402114, 6.3307402);
		List<Junction> junctions = findAhead(track);
		Junction roundabout = findAt(junctions, 45.6409353, 6.3308769);
		assertNotNull(roundabout);
		assertTrue(roundabout.isRoundabout());
		assertEquals("Carrefour de Tournon", roundabout.getRoundaboutName());
		assertEquals("Route de Chambéry", roundabout.getOrigin().getName());
		assertNotNull(roundabout.getTaken());
	}
}
