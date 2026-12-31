package net.osmand.router;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

import gnu.trove.map.hash.TIntObjectHashMap;
import net.osmand.binary.BinaryMapIndexReader;
import net.osmand.binary.BinaryMapRouteReaderAdapter.RouteRegion;
import net.osmand.binary.RouteDataObject;
import net.osmand.shared.compat.JavaToShared;
import net.osmand.shared.routing.RouteCalculationMode;
import net.osmand.shared.routing.RoutingRequest;
import net.osmand.shared.routing.TurnPreparation;
import net.osmand.util.MapUtils;

/**
 * A U-turn made over a median, where the road with the reverse lane ends before the junction and the
 * short rest of it has no turn:lanes (#27679). The roads follow Carmel Country Road.
 */
public class RouteResultPreparationUTurnLanesTest {

	private static final int HIGHWAY = 1;
	private static final int ONEWAY = 2;
	private static final int TURN_LANES_REVERSE = 3;
	private static final int TURN_LANES_LEFT = 4;
	private static final int NAME = 5;
	private static final int LANES = 6;
	private static final int RESIDENTIAL = 7;
	private static final int ONE_LANE = 8;

	private final RouteRegion region = createRegion();
	private long nextId = 1;

	@Test
	public void reverseLaneIsActiveBeforeAndAtTheUTurn() {
		List<RouteSegmentResult> route = createRoute();
		RoutingContext ctx = new RoutePlannerFrontEnd().buildRoutingContext(createConfig(), null,
				new BinaryMapIndexReader[0], RoutePlannerFrontEnd.RouteCalculationMode.NORMAL);

		new RouteResultPreparation().prepareTurnResults(ctx, route);

		assertEquals("C +TU|C|C,TR", describe(route.get(1).getTurnType()));
		assertEquals("TU +TU|C|C,TR", describe(route.get(2).getTurnType()));
		// the lanes before the U-turn stay a picture only, without a voice prompt
		assertTrue(route.get(1).getTurnType().isSkipToSpeak());
	}

	@Test
	public void sharedPreparationActivatesTheReverseLaneToo() {
		List<net.osmand.shared.routing.RouteSegmentResult> route = new JavaToShared().segments(createRoute());
		net.osmand.shared.routing.RoutingConfiguration config = net.osmand.shared.routing.RoutingConfiguration
				.getDefault().build("car", new net.osmand.shared.routing.RoutingConfiguration.RoutingMemoryLimits(
						RoutingConfiguration.DEFAULT_MEMORY_LIMIT, RoutingConfiguration.DEFAULT_NATIVE_MEMORY_LIMIT));

		TurnPreparation.prepareTurnResults(new RoutingRequest(config, RouteCalculationMode.NORMAL), route);

		assertEquals("C +TU|C|C,TR", describe(route.get(1).getTurnType()));
		assertEquals("TU +TU|C|C,TR", describe(route.get(2).getTurnType()));
	}

	private static String describe(TurnType turn) {
		return turn.toXmlString() + " " + TurnType.lanesToString(turn.getLanes());
	}

	private static String describe(net.osmand.shared.routing.TurnType turn) {
		return turn.toXmlString() + " " + net.osmand.shared.routing.TurnType.lanesToString(turn.getLanes());
	}

	private static RoutingConfiguration createConfig() {
		return RoutingConfiguration.getDefault().build("car", new RoutingConfiguration.RoutingMemoryLimits(
				RoutingConfiguration.DEFAULT_MEMORY_LIMIT, RoutingConfiguration.DEFAULT_NATIVE_MEMORY_LIMIT));
	}

	private List<RouteSegmentResult> createRoute() {
		double[] beforeJunction = {32.9418061, -117.2129201};
		double[] junction = {32.9419225, -117.2129441};
		double[] median = {32.9418972, -117.2130888};

		RouteSegmentResult tagged = road("Carmel Country Road", new double[] {32.9409, -117.2127342},
				beforeJunction, HIGHWAY, ONEWAY, LANES, TURN_LANES_REVERSE);
		RouteSegmentResult untagged = road("Carmel Country Road", beforeJunction, junction, HIGHWAY, ONEWAY);
		RouteSegmentResult overMedian = road(null, junction, median, HIGHWAY, ONEWAY);
		RouteSegmentResult back = road("Carmel Country Road", median, new double[] {32.9413, -117.2130699},
				HIGHWAY, ONEWAY, TURN_LANES_LEFT);
		untagged.attachRoute(0, road(null, beforeJunction, new double[] {32.9418001, -117.2128291},
				RESIDENTIAL, ONEWAY, ONE_LANE));
		overMedian.attachRoute(0, road("Carmel Country Road", junction, new double[] {32.9425, -117.2130},
				HIGHWAY, ONEWAY));

		List<RouteSegmentResult> route = new ArrayList<>(Arrays.asList(tagged, untagged, overMedian, back));
		for (RouteSegmentResult segment : route) {
			segment.setDistance((float) MapUtils.getDistance(segment.getStartPoint(), segment.getEndPoint()));
		}
		return route;
	}

	private RouteSegmentResult road(String name, double[] from, double[] to, int... types) {
		RouteDataObject road = new RouteDataObject(region);
		road.id = nextId++ << 6;
		road.types = types;
		road.pointsX = new int[] {MapUtils.get31TileNumberX(from[1]), MapUtils.get31TileNumberX(to[1])};
		road.pointsY = new int[] {MapUtils.get31TileNumberY(from[0]), MapUtils.get31TileNumberY(to[0])};
		road.names = new TIntObjectHashMap<>();
		road.nameIds = new int[0];
		if (name != null) {
			road.names.put(NAME, name);
			road.nameIds = new int[] {NAME};
		}
		return new RouteSegmentResult(road, 0, 1);
	}

	private static RouteRegion createRegion() {
		RouteRegion region = new RouteRegion();
		region.initRouteEncodingRule(0, "", "");
		region.initRouteEncodingRule(HIGHWAY, "highway", "secondary");
		region.initRouteEncodingRule(ONEWAY, "oneway", "yes");
		region.initRouteEncodingRule(TURN_LANES_REVERSE, "turn:lanes", "reverse||");
		region.initRouteEncodingRule(TURN_LANES_LEFT, "turn:lanes", "left|through|through");
		region.initRouteEncodingRule(NAME, "name", null);
		region.initRouteEncodingRule(LANES, "lanes", "3");
		region.initRouteEncodingRule(RESIDENTIAL, "highway", "residential");
		region.initRouteEncodingRule(ONE_LANE, "lanes", "1");
		return region;
	}
}
