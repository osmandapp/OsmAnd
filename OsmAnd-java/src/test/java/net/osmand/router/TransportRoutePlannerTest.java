package net.osmand.router;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.io.RandomAccessFile;
import java.util.Calendar;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.junit.Test;

import net.osmand.binary.BinaryMapIndexReader;
import net.osmand.data.LatLon;
import net.osmand.router.TransportRoutePlanner.TransportRouteResultSegment;

/**
 * Opening hours (#6700) and avoided operators (#27090) of public transport lines.
 * pt_opening_hours.osm is one street with the stops West, Center and East, 5 km apart:
 * N1 West - Center, "Night Bus", Su-Th 23:55-05:10; Fr 23:45-05:50; Sa 23:45-07:00
 * 1  West - Center, "АО «Мострансавто»", Mo-Su 06:00-23:00
 * 2  West - Center, "АО «МОСТРАНСАВТО»", no opening hours
 * 3  West - Center, no operator, no opening hours
 * 4  Center - East, "Evening Bus", Mo-Su 06:00-14:05
 */
public class TransportRoutePlannerTest {

	private static final LatLon WEST = new LatLon(50, 30);
	private static final LatLon CENTER = new LatLon(50, 30.07);
	private static final LatLon EAST = new LatLon(50, 30.14);

	private static final long ANY_TIME = 0;

	// without a departure time opening hours are ignored
	@Test
	public void testAnyTime() throws Exception {
		assertEquals("[1, 2, 3, N1]", findLines(CENTER, ANY_TIME));
	}

	// lines without opening hours always run
	@Test
	public void testDayAndNight() throws Exception {
		assertEquals("[1, 2, 3]", findLines(CENTER, wednesday(14, 0)));
		assertEquals("[2, 3, N1]", findLines(CENTER, wednesday(2, 0)));
		assertEquals("[2, 3]", findLines(CENTER, wednesday(5, 30)));
	}

	// an interval over midnight belongs to the day it starts on
	@Test
	public void testNightAfterFridayAndSaturday() throws Exception {
		assertEquals("[2, 3, N1]", findLines(CENTER, time(2027, Calendar.JANUARY, 2, 5, 30)));
		assertEquals("[1, 2, 3]", findLines(CENTER, time(2027, Calendar.JANUARY, 2, 6, 30)));
		assertEquals("[1, 2, 3, N1]", findLines(CENTER, time(2027, Calendar.JANUARY, 3, 6, 30)));
	}

	// line 4 is boarded after the first ride: at 14:00 it still runs, but not when the passenger gets to Center
	@Test
	public void testClosedAtChange() throws Exception {
		assertEquals("[1, 2, 3, 4]", findLines(EAST, wednesday(13, 0)));
		assertEquals("[]", findLines(EAST, wednesday(14, 0)));
	}

	// letter case and spaces around the name do not matter, in any alphabet
	@Test
	public void testAvoidOperators() throws Exception {
		assertEquals("[1, 2, 3]", findLines(CENTER, ANY_TIME, " NIGHT bus "));
		assertEquals("[3, N1]", findLines(CENTER, ANY_TIME, "АО «Мострансавто»"));
		assertEquals("[3, N1]", findLines(CENTER, ANY_TIME, "АО «МОСТРАНСАВТО»"));
		assertEquals("[1, 2, N1]", findLines(CENTER, ANY_TIME, TransportRoutingConfiguration.NO_OPERATOR));
		assertEquals("[3]", findLines(CENTER, wednesday(14, 0), "Night Bus", "АО «Мострансавто»"));
	}

	private static long wednesday(int hour, int minute) {
		return time(2026, Calendar.DECEMBER, 30, hour, minute);
	}

	private static long time(int year, int month, int day, int hour, int minute) {
		Calendar calendar = Calendar.getInstance();
		calendar.clear();
		calendar.set(year, month, day, hour, minute);
		return calendar.getTimeInMillis();
	}

	/** @return refs of all lines in the routes from West to the end, alternatives included */
	private static String findLines(LatLon end, long departureTime, String... avoidOperators) throws Exception {
		File file = new File("src/test/resources/routing/pt_opening_hours.obf");
		GeneralRouter router = RoutingConfiguration.getDefault().getRouter("public_transport");
		TransportRoutingConfiguration cfg = new TransportRoutingConfiguration(router, new TreeMap<>());
		cfg.departureTime = departureTime;
		for (String operator : avoidOperators) {
			cfg.addAvoidOperator(operator);
		}
		try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
			TransportRoutingContext ctx = new TransportRoutingContext(cfg, null, new BinaryMapIndexReader(raf, file));
			Set<String> refs = new TreeSet<>();
			collectRefs(new TransportRoutePlanner().buildRoute(ctx, WEST, end), refs);
			return refs.toString();
		}
	}

	private static void collectRefs(List<TransportRouteResult> routes, Set<String> refs) {
		for (TransportRouteResult route : routes) {
			for (TransportRouteResultSegment segment : route.getSegments()) {
				refs.add(segment.route.getRef());
			}
			if (route.getAlternativeRoutes() != null) {
				collectRefs(route.getAlternativeRoutes(), refs);
			}
		}
	}
}
