package net.osmand.plus.views.mapwidgets.widgets;

import static net.osmand.plus.views.mapwidgets.widgets.BearingWidget.BearingType.MAGNETIC_BEARING;
import static net.osmand.plus.views.mapwidgets.widgets.BearingWidget.BearingType.RELATIVE_BEARING;
import static net.osmand.plus.views.mapwidgets.widgets.BearingWidget.BearingType.TRUE_BEARING;

import android.hardware.GeomagneticField;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.Location;
import net.osmand.data.LatLon;
import net.osmand.plus.OsmAndLocationProvider;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.helpers.TargetPoint;
import net.osmand.plus.mapmarkers.MapMarker;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings;
import net.osmand.plus.views.mapwidgets.WidgetType;
import net.osmand.plus.views.mapwidgets.WidgetsPanel;
import net.osmand.plus.views.mapwidgets.widgetstates.BearingWidgetState;
import net.osmand.plus.views.mapwidgets.widgetstates.BearingWidgetState.BearingTarget;
import net.osmand.util.Algorithms;

import java.util.List;
import java.util.Objects;

public class BearingWidget extends SimpleWidget {

	private static final float MIN_SPEED = 1f;
	private static final int INVALID_BEARING = -1000;

	private final OsmAndLocationProvider locationProvider;
	private final BearingType bearingType;

	private final BearingWidgetState widgetState;

	private int cachedBearing;
	private String cachedDistance;

	public BearingWidget(@NonNull MapActivity mapActivity, @NonNull BearingType bearingType, @NonNull BearingWidgetState widgetState, @Nullable String customId, @Nullable WidgetsPanel widgetsPanel) {
		super(mapActivity, bearingType.widgetType, customId, widgetsPanel);
		this.locationProvider = app.getLocationProvider();
		this.bearingType = bearingType;
		this.widgetState = widgetState;
	}

	@NonNull
	@Override
	public BearingWidgetState getWidgetState() {
		return widgetState;
	}

	@Override
	protected void setupView(@NonNull View view) {
		super.setupView(view);
		setText(null, null);
		setIcons(bearingType.widgetType);
		setContentTitle(bearingType.widgetType.titleId);
	}

	@Override
	protected void updateSimpleWidgetInfo(@Nullable DrawSettings drawSettings) {
		Location myLocation = locationProvider.getLastKnownLocation();
		BearingTarget target = widgetState.getTarget();
		Location routePoint = target == BearingTarget.NAVIGATION ? getNextStraightRoutePoint() : null;
		Location destination = myLocation != null ? getDestinationLocation(myLocation, target, routePoint) : null;

		int bearing = getBearing(myLocation, destination);
		String distance = routePoint != null && destination != null
				? OsmAndFormatter.getFormattedDistance(myLocation.distanceTo(destination), app) : null;
		boolean changed = cachedBearing != bearing || !Objects.equals(cachedDistance, distance);
		if (isUpdateNeeded() || changed) {
			cachedBearing = bearing;
			cachedDistance = distance;
			if (bearing != INVALID_BEARING) {
				setText(formatBearing(bearing), distance);
			} else {
				setText(target == BearingTarget.MAP_CENTER ? NO_VALUE : null, null);
			}
		}
	}

	@NonNull
	private String formatBearing(int bearing) {
		return switch (bearingType) {
			case RELATIVE_BEARING -> OsmAndFormatter.getFormattedAzimuth(bearing, app);
			case MAGNETIC_BEARING -> OsmAndFormatter.getFormattedCompassAzimuth(bearing, app) + " M";
			case TRUE_BEARING -> OsmAndFormatter.getFormattedCompassAzimuth(bearing, app);
		};
	}

	private int getBearing(@Nullable Location myLocation, @Nullable Location destination) {
		if (myLocation == null || destination == null) {
			return INVALID_BEARING;
		}

		float trueBearing = destination.getBearing();
		if (bearingType == TRUE_BEARING) {
			return (int) trueBearing;
		}

		float magneticBearing = trueBearing - getGeomagneticField(myLocation).getDeclination();

		if (bearingType == MAGNETIC_BEARING) {
			return (int) magneticBearing;
		} else if (bearingType == RELATIVE_BEARING) {
			return getRelativeBearing(myLocation, magneticBearing);
		} else {
			throw new IllegalStateException("Unsupported bearing type");
		}
	}

	@Nullable
	private Location getDestinationLocation(@NonNull Location fromLocation, @NonNull BearingTarget target,
	                                        @Nullable Location routePoint) {
		LatLon destLatLon = switch (target) {
			case NAVIGATION -> {
				LatLon point = routePoint != null
						? new LatLon(routePoint.getLatitude(), routePoint.getLongitude()) : getNavigationPoint();
				yield point != null ? point : getFirstMarkerPoint();
			}
			case FIRST_MARKER -> getFirstMarkerPoint();
			case MAP_CENTER -> mapActivity.getMapViewTrackingUtilities().isMapLinkedToLocation()
					? null : mapActivity.getMapLocation();
		};

		if (destLatLon != null) {
			Location destLocation = new Location("", destLatLon.getLatitude(), destLatLon.getLongitude());
			destLocation.setBearing(fromLocation.bearingTo(destLocation));
			return destLocation;
		}

		return null;
	}

	@Nullable
	private Location getNextStraightRoutePoint() {
		return routingHelper.isRouteCalculated() ? routingHelper.getRoute().getNextStraightRoutePoint() : null;
	}

	@Nullable
	private LatLon getNavigationPoint() {
		List<TargetPoint> points = app.getTargetPointsHelper().getIntermediatePointsWithTarget();
		return Algorithms.isEmpty(points) ? null : points.get(0).getLatLon();
	}

	@Nullable
	private LatLon getFirstMarkerPoint() {
		List<MapMarker> markers = app.getMapMarkersHelper().getMapMarkers();
		return Algorithms.isEmpty(markers) ? null : markers.get(0).point;
	}

	private int getRelativeBearing(@NonNull Location myLocation, float magneticBearingToDest) {
		float bearing = INVALID_BEARING;
		Float heading = locationProvider.getHeading();

		if (heading != null && (myLocation.getSpeed() < MIN_SPEED || !myLocation.hasBearing())) {
			bearing = heading;
		} else if (myLocation.hasBearing()) {
			GeomagneticField myLocGf = getGeomagneticField(myLocation);
			bearing = myLocation.getBearing() - myLocGf.getDeclination();
		}

		if (bearing > INVALID_BEARING) {
			magneticBearingToDest -= bearing;
			if (magneticBearingToDest > 180f) {
				magneticBearingToDest -= 360f;
			} else if (magneticBearingToDest < -180f) {
				magneticBearingToDest += 360f;
			}
			return (int) magneticBearingToDest;
		}

		return INVALID_BEARING;
	}

	@NonNull
	private GeomagneticField getGeomagneticField(@NonNull Location location) {
		float lat = (float) location.getLatitude();
		float lon = (float) location.getLongitude();
		float alt = ((float) location.getAltitude());
		return new GeomagneticField(lat, lon, alt, System.currentTimeMillis());
	}

	@Override
	public boolean isMetricSystemDepended() {
		return true;
	}

	@Override
	public boolean isAngularUnitsDepended() {
		return true;
	}

	public enum BearingType {

		RELATIVE_BEARING(WidgetType.RELATIVE_BEARING),
		MAGNETIC_BEARING(WidgetType.MAGNETIC_BEARING),
		TRUE_BEARING(WidgetType.TRUE_BEARING);

		public final WidgetType widgetType;

		BearingType(@NonNull WidgetType widgetType) {
			this.widgetType = widgetType;
		}
	}
}