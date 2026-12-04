package net.osmand.plus.helpers;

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

import java.util.List;

// the road under the current position for the widgets, also one without a name, and the named
// street next to it; the roads themselves are found by GeocodingLookupService
public class CurrentPositionHelper {

	// ways only for walking, cycling or riding: not the street a sidewalk is named after
	private static final List<String> NOT_CARRIAGEWAYS = List.of("footway", "path", "cycleway",
			"pedestrian", "steps", "bridleway", "corridor", "platform");
	private static final double MAX_ROAD_DISTANCE = 70;

	private RouteDataObject lastFound;
	// the street next to lastAskedLocation for a road without a name (a sidewalk or a cycleway
	// along it): the nearest named carriageway, else the nearest named footway or cycleway
	private RouteDataObject lastFoundNamed;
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

	@Nullable
	public RouteDataObject getLastKnownNamedRouteSegment(@Nullable Location loc) {
		RouteDataObject r = lastFoundNamed;
		if (loc == null || loc.getAccuracy() > 50 || r == null) {
			return null;
		}
		return getOrthogonalDistance(r, loc) < MAX_ROAD_DISTANCE ? r : null;
	}

	private void findCurrentRoad(Location loc) {
		GeocodingLookupService service = app.getGeocodingLookupService();
		if (service == null) {
			return;
		}
		service.findRoads(loc, RoadsLookup.CURRENT_POSITION, true, null, roads -> {
			if (roads != null) {
				lastAskedLocation = loc;
				lastFound = roads.isEmpty() ? null : roads.get(0).point.getRoad();
				lastFoundNamed = findNamedRoad(roads);
			}
		});
	}

	// roads are nearest first; streetName is the name or else the ref
	@Nullable
	private static RouteDataObject findNamedRoad(List<GeocodingResult> roads) {
		RouteDataObject named = null;
		for (GeocodingResult road : roads) {
			if (road.getDistance() >= MAX_ROAD_DISTANCE) {
				break;
			}
			if (!Algorithms.isEmpty(road.streetName)) {
				RouteDataObject r = road.point.getRoad();
				if (!NOT_CARRIAGEWAYS.contains(r.getHighway())) {
					return r;
				}
				if (named == null) {
					named = r;
				}
			}
		}
		return named;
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
