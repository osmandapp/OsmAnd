package net.osmand.router;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

import org.junit.Test;

import net.osmand.data.LatLon;
import net.osmand.data.TransportRoute;
import net.osmand.data.TransportStop;
import net.osmand.router.TransportRoutePlanner.TransportRouteResultSegment;
import net.osmand.router.TransportRoutePlanner.TransportRouteSegment;
import net.osmand.util.MapUtils;

public class TransportRoutePlannerTest {

	private static final double BASE_LAT = 45;
	private static final double BASE_LON = 25;

	private long nextId = 2;

	private static LatLon point(double east, double north) {
		double lat = BASE_LAT + north / 111195;
		return new LatLon(lat, BASE_LON + east / (111195 * Math.cos(Math.toRadians(BASE_LAT))));
	}

	private TransportRoute route(String ref, String type, LatLon... stops) {
		TransportRoute route = new TransportRoute();
		route.setId(nextId++ << 7);
		route.setRef(ref);
		route.setType(type);
		List<TransportStop> list = new ArrayList<>();
		for (LatLon location : stops) {
			TransportStop stop = new TransportStop();
			stop.setId(nextId++);
			stop.setLocation(location.getLatitude(), location.getLongitude());
			list.add(stop);
		}
		route.setForwardStops(list);
		return route;
	}

	private static TransportRoutingContext context(TransportRoute... routes) {
		GeneralRouter router = RoutingConfiguration.getDefault().getRouter("public_transport");
		TransportRoutingConfiguration cfg = new TransportRoutingConfiguration(router, new HashMap<>());
		return new TransportRoutingContext(cfg, null) {
			@Override
			public List<TransportRouteSegment> getTransportStops(int x, int y, boolean change,
					List<TransportRouteSegment> res) throws IOException {
				LatLon center = new LatLon(MapUtils.get31LatitudeY(y), MapUtils.get31LongitudeX(x));
				for (TransportRoute route : routes) {
					for (int i = 0; i < route.getForwardStops().size(); i++) {
						LatLon stop = route.getForwardStops().get(i).getLocation();
						if (MapUtils.getDistance(center, stop) < (change ? cfg.walkChangeRadius : cfg.walkRadius)) {
							res.add(new TransportRouteSegment(route, i));
						}
					}
				}
				return res;
			}
		};
	}

	private static TransportRouteResult ride(TransportRoutingContext ctx, TransportRoute... routes) {
		TransportRouteResult result = new TransportRouteResult(ctx);
		for (TransportRoute route : routes) {
			TransportRouteResultSegment segment = new TransportRouteResultSegment();
			segment.route = route;
			segment.start = 0;
			segment.end = route.getForwardStops().size() - 1;
			for (int i = 1; i <= segment.end; i++) {
				segment.travelDistApproximate += MapUtils.getDistance(route.getForwardStops().get(i - 1).getLocation(),
						route.getForwardStops().get(i).getLocation());
			}
			result.addSegment(segment);
		}
		return result;
	}

	@Test
	public void trainToNextTownAndBackIsNotARoute() throws Exception {
		LatLon sinaia = new LatLon(45.35290, 25.55300);
		LatLon predeal = new LatLon(45.50440, 25.58190);
		TransportRoutingContext ctx = context(route("EN 346", "train", sinaia, predeal),
				route("EN 347", "train", predeal, sinaia));
		assertEquals(0, new TransportRoutePlanner()
				.buildRoute(ctx, new LatLon(45.35257, 25.55285), new LatLon(45.33277, 25.55741)).size());
	}

	@Test
	public void rideWithLongWalkToAndFromStopsIsNotARoute() throws Exception {
		TransportRoutingContext ctx = context(route("20", "bus", point(500, 1100), point(2300, 1100)));
		assertEquals(0, new TransportRoutePlanner().buildRoute(ctx, point(0, 0), point(2800, 0)).size());
	}

	@Test
	public void rideShorterThanMinimalTripIsNotARoute() throws Exception {
		TransportRoutingContext ctx = context(route("40A", "bus", point(100, 0), point(380, 0)));
		assertEquals(0, new TransportRoutePlanner().buildRoute(ctx, point(0, 0), point(480, 0)).size());
	}

	@Test
	public void usualRideIsKept() throws Exception {
		TransportRoutingContext ctx = context(route("1", "bus", point(200, 0), point(2000, 0), point(4000, 0)));
		assertEquals(1, new TransportRoutePlanner().buildRoute(ctx, point(0, 0), point(4200, 0)).size());
	}

	@Test
	public void rideSlowerThanWalkingIsKeptWhenItSavesWalking() throws Exception {
		TransportRoutingContext ctx = context(route("N75", "bus", point(0, 150), point(450, 150)));
		List<TransportRouteResult> routes = new TransportRoutePlanner().buildRoute(ctx, point(0, 0), point(450, 0));
		assertEquals(1, routes.size());
		assertTrue(routes.get(0).getRouteTime() > 450 / ctx.cfg.walkSpeed);
	}

	@Test
	public void returnToPassedStopIsPointlessTransfer() {
		TransportRoute there = route("M3", "subway", point(0, 0), point(1100, 0));
		TransportRoute back = route("M1", "subway", point(1150, 0), point(80, 0), point(0, -1500));
		TransportRoute bus = route("100", "bus", point(0, 6000), point(0, 50));
		TransportRoutingContext ctx = context();
		assertTrue(new TransportRoutePlanner().hasPointlessTransfer(ctx, ride(ctx, bus, there, back)));
	}

	@Test
	public void turnWithCloseStopsIsUsualTransfer() {
		TransportRoute east = route("M4", "tram", point(-2000, 0), point(-200, 0), point(0, 0));
		TransportRoute north = route("M8", "tram", point(20, 20), point(20, 200), point(20, 2000));
		TransportRoutingContext ctx = context();
		assertFalse(new TransportRoutePlanner().hasPointlessTransfer(ctx, ride(ctx, east, north)));
	}
}
