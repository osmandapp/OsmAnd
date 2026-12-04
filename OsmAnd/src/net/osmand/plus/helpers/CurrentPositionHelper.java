package net.osmand.plus.helpers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.Location;
import net.osmand.ResultMatcher;
import net.osmand.binary.GeocodingUtilities.GeocodingResult;
import net.osmand.binary.RouteDataObject;
import net.osmand.plus.GeocodingLookupService;
import net.osmand.plus.GeocodingLookupService.RoadsLookup;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// the road under the current position for the widgets, also one without a name, and the named
// roads around it; the roads themselves are found by GeocodingLookupService
public class CurrentPositionHelper {

	// ways only for walking, cycling or riding: not the street a sidewalk is named after
	private static final List<String> NOT_CARRIAGEWAYS = List.of("footway", "path", "cycleway",
			"pedestrian", "steps", "bridleway", "corridor", "platform");
	private static final double MAX_ROAD_DISTANCE = 70;

	private RouteDataObject lastFound;
	// the roads found around lastAskedLocation, nearest first, with and without a name
	private volatile List<RouteDataObject> lastRoads = Collections.emptyList();
	private Location lastAskedLocation;
	private final OsmandApplication app;

	public CurrentPositionHelper(OsmandApplication app) {
		this.app = app;
	}

	public boolean getRouteSegment(Location loc,
								   @Nullable ApplicationMode appMode,
								   boolean cancelPreviousSearch,
								   ResultMatcher<RouteDataObject> result) {
		GeocodingLookupService service = app.getGeocodingLookupService();
		if (loc == null || service == null) {
			return false;
		}
		service.findRoads(loc, RoadsLookup.ROAD, cancelPreviousSearch, appMode, roads -> {
			RouteDataObject road = roads == null || roads.isEmpty() ? null : roads.get(0).point.getRoad();
			app.runInUIThread(() -> result.publish(road));
		});
		return true;
	}

	public RouteDataObject getLastKnownRouteSegment(Location loc) {
		Location last = lastAskedLocation;
		RouteDataObject r = lastFound;
		if (loc == null || loc.getAccuracy() > 50) {
			return null;
		}
		if(last != null && last.distanceTo(loc) < 10) {
			return r;
		}
		if (r == null) {
			findCurrentRoad(loc);
			return null;
		}
		double d = getOrthogonalDistance(r, loc);
		if (d > 15) {
			findCurrentRoad(loc);
		}
		if (d < MAX_ROAD_DISTANCE) {
			return r;
		}
		return null;
	}

	// the street near the point for a road under it without a name or ref (a sidewalk or a cycleway
	// along a street): the nearest named carriageway within MAX_ROAD_DISTANCE, else the nearest
	// named footway or cycleway
	@Nullable
	public RouteDataObject getNearestNamedRouteSegment(@Nullable Location loc) {
		if (loc == null || loc.getAccuracy() > 50) {
			return null;
		}
		RouteDataObject nearest = null;
		RouteDataObject nearestCarriageway = null;
		double nearestDist = MAX_ROAD_DISTANCE;
		double nearestCarriagewayDist = MAX_ROAD_DISTANCE;
		for (RouteDataObject road : lastRoads) {
			if (!hasName(road)) {
				continue;
			}
			double d = getOrthogonalDistance(road, loc);
			if (d < nearestDist) {
				nearestDist = d;
				nearest = road;
			}
			if (d < nearestCarriagewayDist && !NOT_CARRIAGEWAYS.contains(road.getHighway())) {
				nearestCarriagewayDist = d;
				nearestCarriageway = road;
			}
		}
		return nearestCarriageway != null ? nearestCarriageway : nearest;
	}

	private static boolean hasName(@NonNull RouteDataObject road) {
		return !Algorithms.isEmpty(road.getName()) || !Algorithms.isEmpty(road.getRef("", false, true));
	}

	private void findCurrentRoad(Location loc) {
		GeocodingLookupService service = app.getGeocodingLookupService();
		if (service == null) {
			return;
		}
		service.findRoads(loc, RoadsLookup.CURRENT_POSITION, true, null, roads -> {
			if (roads != null) {
				List<RouteDataObject> found = new ArrayList<>(roads.size());
				for (GeocodingResult road : roads) {
					found.add(road.point.getRoad());
				}
				lastAskedLocation = loc;
				lastRoads = found;
				lastFound = found.isEmpty() ? null : found.get(0);
			}
		});
	}

	public static double getOrthogonalDistance(RouteDataObject r, Location loc){
		double d = 1000;
		if (r.getPointsLength() > 0) {
			double pLt = MapUtils.get31LatitudeY(r.getPoint31YTile(0));
			double pLn = MapUtils.get31LongitudeX(r.getPoint31XTile(0));
			for (int i = 1; i < r.getPointsLength(); i++) {
				double lt = MapUtils.get31LatitudeY(r.getPoint31YTile(i));
				double ln = MapUtils.get31LongitudeX(r.getPoint31XTile(i));
				double od = MapUtils.getOrthogonalDistance(loc.getLatitude(), loc.getLongitude(), pLt, pLn, lt, ln);
				if (od < d) {
					d = od;
				}
				pLt = lt;
				pLn = ln;
			}
		}
		return d;
	}
}
