package net.osmand.plus.avoidroads;

import androidx.annotation.NonNull;

import net.osmand.Location;
import net.osmand.data.ValueHolder;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.routing.IRouteInformationListener;
import net.osmand.plus.routing.RouteCalculationResult;
import net.osmand.plus.routing.RoutingHelper;
import net.osmand.router.RouteSegmentResult;
import net.osmand.router.RouteStretchesAhead;
import net.osmand.router.RouteStretchesAhead.RoadPart;
import net.osmand.router.RouteStretchesAhead.Stretch;
import net.osmand.router.RoutingConfiguration;
import net.osmand.util.MapUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class RoadAheadBlocker implements IRouteInformationListener {

	private static final double MIN_DISTANCE_TO_JUNCTION = 50;
	private static final double SECONDS_TO_REACT = 5;

	private final OsmandApplication app;
	private List<Stretch> blockedStretches = Collections.emptyList();
	private boolean listening;

	public RoadAheadBlocker(@NonNull OsmandApplication app) {
		this.app = app;
	}

	public boolean isActive() {
		return !blockedStretches.isEmpty();
	}

	@NonNull
	public List<Stretch> getBlockedStretches() {
		return blockedStretches;
	}

	@NonNull
	public RouteStretchesAhead calculateStretches() {
		RoutingHelper routingHelper = app.getRoutingHelper();
		RouteCalculationResult route = routingHelper.getRoute();
		int index = Math.max(0, route.getCurrentRoute() - 1);
		List<RouteSegmentResult> segments = index < route.getImmutableAllSegments().size()
				? route.getOriginalRoute(index, true) : null;
		Location location = routingHelper.getLastProjection();
		if (location == null) {
			location = routingHelper.getLastFixedLocation();
		}
		if (segments == null || location == null) {
			return new RouteStretchesAhead(Collections.emptyList());
		}
		RouteStretchesAhead stretches = new RouteStretchesAhead(segments);
		Location fixed = routingHelper.getLastFixedLocation();
		double speed = fixed != null && fixed.hasSpeed() ? fixed.getSpeed() : 0;
		stretches.calculate(MapUtils.get31TileNumberX(location.getLongitude()),
				MapUtils.get31TileNumberY(location.getLatitude()),
				Math.max(MIN_DISTANCE_TO_JUNCTION, speed * SECONDS_TO_REACT));
		return stretches;
	}

	public void block(@NonNull Stretch stretch) {
		if (!listening) {
			app.getRoutingHelper().addListener(this);
			listening = true;
		}
		List<Stretch> stretches = new ArrayList<>(blockedStretches);
		stretches.add(stretch);
		blockedStretches = stretches;
		addToRoutingConfigs();
		app.getRoutingHelper().onSettingsChanged(true);
	}

	public void unblock(@NonNull Stretch stretch) {
		if (remove(stretch)) {
			app.getRoutingHelper().onSettingsChanged(true);
		}
	}

	private boolean remove(@NonNull Stretch stretch) {
		List<Stretch> stretches = new ArrayList<>(blockedStretches);
		if (!stretches.remove(stretch)) {
			return false;
		}
		clear();
		blockedStretches = stretches;
		addToRoutingConfigs();
		return true;
	}

	public void onDetourNotFound() {
		if (isActive() && remove(blockedStretches.get(blockedStretches.size() - 1))) {
			app.showToastMessage(R.string.avoid_road_ahead_no_detour);
			app.getRoutingHelper().onSettingsChanged(true);
		}
	}

	void addToRoutingConfigs() {
		for (RoutingConfiguration.Builder builder : app.getAllRoutingConfigs()) {
			for (Stretch stretch : blockedStretches) {
				for (RoadPart part : stretch.parts) {
					builder.addImpassableRoad(part.road.getId(), part.getMiddleX31(), part.getMiddleY31());
				}
			}
		}
	}

	private void clear() {
		for (RoutingConfiguration.Builder builder : app.getAllRoutingConfigs()) {
			for (Stretch stretch : blockedStretches) {
				for (RoadPart part : stretch.parts) {
					builder.removeImpassableRoad(part.road.getId(), part.getMiddleX31(), part.getMiddleY31());
				}
			}
		}
		blockedStretches = Collections.emptyList();
	}

	@Override
	public void newRouteIsCalculated(boolean newRoute, ValueHolder<Boolean> showToast) {
	}

	@Override
	public void routeWasCancelled() {
		if (app.getRoutingHelper().getFinalLocation() == null) {
			clear();
		}
	}

	@Override
	public void routeWasFinished() {
		clear();
	}
}
