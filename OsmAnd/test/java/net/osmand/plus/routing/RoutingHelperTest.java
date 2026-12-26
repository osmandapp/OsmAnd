package net.osmand.plus.routing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import net.osmand.Location;
import net.osmand.aidlapi.navigation.ABlockedRoad;
import net.osmand.binary.BinaryMapRouteReaderAdapter.RouteRegion;
import net.osmand.binary.RouteDataObject;
import net.osmand.data.LatLon;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.avoidroads.AvoidRoadInfo;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.router.RouteCalculationProgress;
import net.osmand.router.RouteSegmentResult;
import net.osmand.util.MapUtils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

@RunWith(AndroidJUnit4.class)
public class RoutingHelperTest {

	private static final LatLon START = new LatLon(52.52, 13.42);
	private static final double NODE_STEP = 20;
	private static final long ROAD_ID = 1;
	private static final long ROUTE_CALCULATION_TIMEOUT_MS = 5000;

	private OsmandApplication app;
	private RoutingHelper helper;
	private RouteCalculationResult oldRoute;

	@Before
	public void setUp() {
		app = (OsmandApplication) InstrumentationRegistry.getInstrumentation().getTargetContext().getApplicationContext();
		helper = new RoutingHelper(app);
		helper.setAppMode(ApplicationMode.CAR);
		helper.setFinalAndCurrentLocation(node(39), null, null);
		oldRoute = route(40);
		helper.setRoute(oldRoute, new RouteCalculationProgress());
	}

	@After
	public void tearDown() {
		app.getTransportRoutingHelper().setRoutingHelper(app.getRoutingHelper());
	}

	@Test
	public void routeSetDuringLocationUpdateKeepsItsStart() throws InterruptedException {
		RouteCalculationResult newRoute = route(6);
		setRouteDuringLocationUpdate(newRoute, new RouteCalculationProgress(), () -> {});

		assertSame(newRoute, helper.getRoute());
		assertEquals(0, newRoute.getCurrentRoute());
	}

	@Test
	public void routeStoppedDuringLocationUpdateIsNotSet() throws InterruptedException {
		RouteCalculationProgress progress = new RouteCalculationProgress();
		// as stopCalculation() does when the location update reaches the destination
		setRouteDuringLocationUpdate(route(6), progress, () -> progress.isCancelled = true);

		assertSame(oldRoute, helper.getRoute());
	}

	@Test
	public void roadBlockRemovedThroughAidlRecalculatesRoute() {
		RoutingHelper appHelper = app.getRoutingHelper();
		String modeKey = appHelper.getAppMode().getStringKey();
		LatLon block = node(20);
		app.getSettings().addImpassableRoad(new AvoidRoadInfo(ROAD_ID, Double.NaN,
				block.getLatitude(), block.getLongitude(), "test", modeKey));
		app.getAvoidSpecificRoads().loadImpassableRoads();
		appHelper.setRoute(oldRoute, new RouteCalculationProgress());
		try {
			app.getAidlApi().removeRoadBlock(new ABlockedRoad(0, block.getLatitude(), block.getLongitude(),
					Double.NaN, "test", modeKey));

			assertNotSame("the detour is kept", oldRoute, appHelper.getRoute());
		} finally {
			appHelper.clearCurrentRoute(null, null);
		}
	}

	@Test
	public void roadBlockAddedThroughAidlBesideRouteIsRemovedByTheSamePosition() {
		RoutingHelper appHelper = app.getRoutingHelper();
		LatLon beside = MapUtils.rhumbDestinationPoint(node(20), 5, 0);
		ABlockedRoad block = new ABlockedRoad(0, beside.getLatitude(), beside.getLongitude(),
				Double.NaN, "test", appHelper.getAppMode().getStringKey());
		appHelper.setRoute(roadRoute(40), new RouteCalculationProgress());
		try {
			app.getAidlApi().addRoadBlock(block);
			assertTrue("the block was not added", isRoadBlocked());

			app.getAidlApi().removeRoadBlock(block);
			assertFalse("the block is still there", isRoadBlocked());
		} finally {
			appHelper.clearCurrentRoute(null, null);
			for (AvoidRoadInfo road : app.getAvoidSpecificRoads().getImpassableRoads()) {
				if (road.getId() == ROAD_ID) {
					app.getAvoidSpecificRoads().removeImpassableRoad(road);
				}
			}
		}
	}

	private boolean isRoadBlocked() {
		return app.getAvoidSpecificRoads().getImpassableRoads().stream().anyMatch(road -> road.getId() == ROAD_ID);
	}

	/**
	 * A route calculation finishes while the location update moves along the old route: the location is
	 * 30 nodes ahead, so the old route moves forward twice, and the new route is set after the first step.
	 */
	private void setRouteDuringLocationUpdate(@NonNull RouteCalculationResult newRoute,
	                                          @NonNull RouteCalculationProgress progress,
	                                          @NonNull Runnable whileSetting) throws InterruptedException {
		Thread routeCalculation = new Thread(() -> helper.setRoute(newRoute, progress));
		IRoutingDataUpdateListener listener = () -> {
			if (routeCalculation.getState() == Thread.State.NEW) {
				routeCalculation.start();
				awaitBlockedOrFinished(routeCalculation);
				whileSetting.run();
			}
		};
		helper.addRouteDataListener(listener);
		try {
			helper.setCurrentLocation(location(node(30)), false);
		} finally {
			helper.removeRouteDataListener(listener);
		}
		routeCalculation.join(ROUTE_CALCULATION_TIMEOUT_MS);
	}

	private static void awaitBlockedOrFinished(@NonNull Thread thread) {
		long deadline = SystemClock.uptimeMillis() + ROUTE_CALCULATION_TIMEOUT_MS;
		while (thread.isAlive() && thread.getState() != Thread.State.BLOCKED) {
			assertTrue("the route was neither set nor waiting for the lock", SystemClock.uptimeMillis() < deadline);
			SystemClock.sleep(1);
		}
	}

	@NonNull
	private static RouteCalculationResult route(int nodes) {
		List<Location> locations = new ArrayList<>();
		for (int i = 0; i < nodes; i++) {
			locations.add(location(node(i)));
		}
		RouteCalculationParams params = new RouteCalculationParams();
		params.mode = ApplicationMode.CAR;
		return new RouteCalculationResult(locations, null, params, null, false);
	}

	/** Unlike {@link #route}, it runs along a road that can be blocked. */
	@NonNull
	private RouteCalculationResult roadRoute(int nodes) {
		RouteDataObject road = new RouteDataObject(new RouteRegion());
		road.id = ROAD_ID;
		road.types = new int[0];
		road.pointsX = new int[nodes];
		road.pointsY = new int[nodes];
		for (int i = 0; i < nodes; i++) {
			road.pointsX[i] = MapUtils.get31TileNumberX(node(i).getLongitude());
			road.pointsY[i] = MapUtils.get31TileNumberY(node(i).getLatitude());
		}
		RouteCalculationParams params = new RouteCalculationParams();
		params.ctx = app;
		params.mode = ApplicationMode.CAR;
		params.start = location(node(0));
		params.end = node(nodes - 1);
		return new RouteCalculationResult(List.of(new RouteSegmentResult(road, 0, nodes - 1)), params, null, null, false);
	}

	@NonNull
	private static LatLon node(int index) {
		return MapUtils.rhumbDestinationPoint(START, NODE_STEP * index, 90);
	}

	@NonNull
	private static Location location(@NonNull LatLon latLon) {
		return new Location("test", latLon.getLatitude(), latLon.getLongitude());
	}
}
