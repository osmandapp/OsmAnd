package net.osmand.router;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;

import org.junit.Test;

import net.osmand.data.LatLon;
import net.osmand.data.TransportStop;

/**
 * Merging the parts of a public transport route that crosses map borders (#16569).
 * Stops and missing stops are taken from the 01.12.2026 Netherlands province maps,
 * train 3600 Vlissingen - Zwolle (Noord-Brabant, Gelderland, Overijssel).
 */
public class TransportStopsRouteReaderTest {

	private final TransportStopsRouteReader reader = new TransportStopsRouteReader(Collections.emptyList());

	private static TransportStop stop(long id, String name, double lat, double lon) {
		TransportStop s = new TransportStop();
		s.setId(id);
		s.setName(name);
		s.setLocation(lat, lon);
		return s;
	}

	private static TransportStop missing(long id, double lat, double lon) {
		return stop(id, TransportStop.MISSING_STOP_NAME, lat, lon);
	}

	// Noord-Brabant part: the missing stop after Oss stands near Moerdijk, 67 km from the Gelderland one
	private static List<TransportStop> noordBrabant() {
		return new ArrayList<>(Arrays.asList(
				missing(-68174428590L, 51.42291, 4.16455),
				stop(444309697L, "Bergen op Zoom", 51.49345, 4.29593),
				stop(1015123845L, "Roosendaal", 51.53993, 4.45764),
				stop(1517201581L, "Etten-Leur", 51.57519, 4.63672),
				stop(1079858647L, "Breda", 51.59525, 4.77998),
				stop(86057236L, "Tilburg", 51.56062, 5.08332),
				stop(176889719L, "'s-Hertogenbosch", 51.68940, 5.29372),
				stop(176869941L, "Oss", 51.76525, 5.53121),
				missing(-68174428591L, 51.74355, 4.63840)));
	}

	private static List<TransportStop> gelderland() {
		return new ArrayList<>(Arrays.asList(
				missing(-69348997714L, 51.78340, 5.61328),
				stop(1099001167L, "Nijmegen", 51.84341, 5.85277),
				stop(380130455L, "Arnhem Centraal", 51.98489, 5.89886),
				stop(117336801L, "Dieren", 52.04548, 6.10394),
				stop(444571883L, "Zutphen", 52.14514, 6.19500),
				stop(761450815L, "Deventer", 52.25801, 6.15955),
				missing(-69348997715L, 52.25428, 6.19322)));
	}

	private static List<TransportStop> gelderlandTail() {
		return new ArrayList<>(Arrays.asList(
				stop(193319255L, "Wijhe", 52.39060, 6.14082),
				missing(-806938207L, 52.32840, 6.11550)));
	}

	private static List<TransportStop> overijssel() {
		return new ArrayList<>(Arrays.asList(
				missing(-870400858L, 52.30894, 6.52436),
				stop(761450815L, "Deventer", 52.25801, 6.15955),
				stop(1097638807L, "Olst", 52.33472, 6.11323),
				stop(193319255L, "Wijhe", 52.39060, 6.14082),
				stop(609987749L, "Zwolle", 52.50460, 6.09102)));
	}

	private static List<String> names(List<TransportStop> stops) {
		List<String> res = new ArrayList<>();
		for (TransportStop s : stops) {
			res.add(s.getName());
		}
		return res;
	}

	@Test
	public void holeDistanceUsesRealStopsNextToTheHole() {
		// missing stops are 67 km apart, Oss - Nijmegen is 24 km
		double d = TransportStopsRouteReader.holeDistance(noordBrabant(), gelderland());
		assertTrue("hole distance " + d, d < 30000);
		assertTrue(d < TransportStopsRouteReader.MISSING_STOP_SEARCH_RADIUS);
	}

	@Test
	public void routePartsAcrossThreeMapsMergeWithoutHole() {
		LinkedList<List<TransportStop>> segments = new LinkedList<>(
				Arrays.asList(noordBrabant(), gelderland(), gelderlandTail(), overijssel()));
		List<List<TransportStop>> merged = reader.combineSegmentsOfSameRoute(segments);
		assertEquals(1, merged.size());
		assertEquals(Arrays.asList(TransportStop.MISSING_STOP_NAME, "Bergen op Zoom", "Roosendaal", "Etten-Leur",
				"Breda", "Tilburg", "'s-Hertogenbosch", "Oss", "Nijmegen", "Arnhem Centraal", "Dieren", "Zutphen",
				"Deventer", "Olst", "Wijhe", "Zwolle"), names(merged.get(0)));
	}

	@Test
	public void farPartsStayApart() {
		// a route through a map that is not loaded: the real stops next to the hole are far apart too
		List<TransportStop> a = new ArrayList<>(Arrays.asList(
				stop(1, "Breda", 51.59525, 4.77998),
				missing(-1, 51.74150, 4.62426)));
		List<TransportStop> b = new ArrayList<>(Arrays.asList(
				missing(-2, 52.22102, 5.18954),
				stop(2, "Amersfoort", 52.15331, 5.37083)));
		List<List<TransportStop>> merged = reader.combineSegmentsOfSameRoute(new LinkedList<>(Arrays.asList(a, b)));
		assertEquals(2, merged.size());
	}

	@Test
	public void findAndDeleteMinDistanceTakesTheNearestSegment() {
		LatLon end = new LatLon(52.0, 5.0);
		// segment starts 10 km, 5 km and 8 km away: the 5 km one is the nearest
		List<TransportStop> s10 = Arrays.asList(missing(-1, 52.0 + 10 / 111.2, 5.0), stop(1, "A", 52.2, 5.0));
		List<TransportStop> s5 = Arrays.asList(missing(-2, 52.0 + 5 / 111.2, 5.0), stop(2, "B", 52.2, 5.1));
		List<TransportStop> s8 = Arrays.asList(missing(-3, 52.0 + 8 / 111.2, 5.0), stop(3, "C", 52.2, 5.2));
		List<List<TransportStop>> segments = new ArrayList<>(Arrays.asList(s10, s5, s8));
		assertSame(s5, reader.findAndDeleteMinDistance(end, segments, true));
		assertEquals(2, segments.size());
		assertFalse(segments.contains(s5));
	}
}
