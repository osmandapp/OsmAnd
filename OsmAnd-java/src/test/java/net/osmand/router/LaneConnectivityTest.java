package net.osmand.router;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import net.osmand.binary.BinaryMapIndexReader;
import net.osmand.binary.BinaryMapRouteReaderAdapter.RouteRegion;
import net.osmand.binary.LaneConnectivity;
import net.osmand.binary.RouteDataObject;
import net.osmand.util.MapUtils;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.TreeSet;

public class LaneConnectivityTest {

	private static final double STEP = 0.0003;

	private RouteRegion region;
	private RouteDataObject from;
	private RouteDataObject middle;
	private RouteDataObject right;

	@Before
	public void setUp() {
		region = new RouteRegion();
		region.initRouteEncodingRule(1, "highway", "primary");
		region.initRouteEncodingRule(2, "oneway", "yes");
		region.initRouteEncodingRule(3, "lanes", "3");
		region.initRouteEncodingRule(4, "lanes", "4");
		region.initRouteEncodingRule(5, "turn:lanes", "left|through|through|right");
		from = road(1, new double[][] {{0, 0}, {1, 0}}, 1, 2, 3);
		middle = road(2, new double[][] {{1, 0}, {2, 0}}, 1, 2, 4, 5);
		right = road(3, new double[][] {{2, 0}, {2, 1}}, 1, 2);
	}

	@Test
	public void parsesOptionalAndSeveralLanes() {
		LaneConnectivity connectivity = new LaneConnectivity(2, "1:1|2:2,(3)|3:4");
		assertEquals(new TreeSet<>(Arrays.asList(2, 3)), connectivity.getFromLanes(new TreeSet<>(Arrays.asList(3, 4))));
		assertTrue(connectivity.fitsLanes(3, 4));
		assertFalse(connectivity.fitsLanes(2, 4));
		assertFalse(connectivity.fitsLanes(3, 3));
	}

	@Test
	public void lanesOfNextTurnAreShownBeforeLanesSplit() throws Exception {
		from.laneConnectivity = new LaneConnectivity[] {new LaneConnectivity(2, "1:1,2|2:3|3:4")};
		List<RouteSegmentResult> route = prepareRoute();
		TurnType turn = route.get(1).getTurnType();
		assertEquals(TurnType.C, turn.getValue());
		assertTrue(turn.isSkipToSpeak());
		assertEquals("C|C|+C", TurnType.lanesToString(turn.getLanes()));
		assertEquals("TL|C|C|+TR", TurnType.lanesToString(route.get(2).getTurnType().getLanes()));
	}

	@Test
	public void nothingIsShownWithoutConnectivity() throws Exception {
		assertNull(prepareRoute().get(1).getTurnType());
	}

	@Test
	public void connectivityWithOtherLaneCountIsIgnored() throws Exception {
		from.laneConnectivity = new LaneConnectivity[] {new LaneConnectivity(2, "1:1|2:2|3:3|4:4")};
		assertNull(prepareRoute().get(1).getTurnType());
	}

	private List<RouteSegmentResult> prepareRoute() throws Exception {
		RoutingConfiguration config = RoutingConfiguration.getDefault().build("car",
				new RoutingConfiguration.RoutingMemoryLimits(100, 100), new LinkedHashMap<>());
		RoutingContext ctx = new RoutePlannerFrontEnd().buildRoutingContext(config, null, new BinaryMapIndexReader[0]);
		List<RouteSegmentResult> route = new ArrayList<>();
		for (RouteDataObject road : Arrays.asList(from, middle, right)) {
			RouteSegmentResult segment = new RouteSegmentResult(road, 0, 1);
			segment.setDistance(30);
			route.add(segment);
		}
		new RouteResultPreparation().prepareTurnResults(ctx, route);
		return route;
	}

	private RouteDataObject road(long id, double[][] northEast, int... types) {
		RouteDataObject road = new RouteDataObject(region);
		road.id = id;
		road.types = types;
		road.pointsX = new int[northEast.length];
		road.pointsY = new int[northEast.length];
		for (int i = 0; i < northEast.length; i++) {
			road.pointsY[i] = MapUtils.get31TileNumberY(northEast[i][0] * STEP);
			road.pointsX[i] = MapUtils.get31TileNumberX(northEast[i][1] * STEP);
		}
		return road;
	}
}
