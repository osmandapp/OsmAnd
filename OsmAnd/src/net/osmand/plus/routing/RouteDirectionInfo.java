package net.osmand.plus.routing;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.binary.RouteDataObject;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.router.ExitInfo;
import net.osmand.router.TurnType;
import net.osmand.util.Algorithms;

public class RouteDirectionInfo {
	// location when you should action (turn or go ahead)
	public int routePointOffset;
	// location where direction end. useful for roundabouts.
	public int routeEndPointOffset;
	// Type of action to take
	private final TurnType turnType;
	// Description of the turn and route after
	private String descriptionRoute = ""; //$NON-NLS-1$
	// Speed after the action till next turn
	private float averageSpeed;

	private String ref;

	private String streetName;

	private String destinationName;

	private String destinationRef;

	private RouteDataObject routeDataObject;

	@Nullable
	private Float headBearing;
	private boolean straightLine;

	@Nullable
	private ExitInfo exitInfo;

	public String getDestinationName() {
		return destinationName;
	}

	public void setDestinationName(String destinationName) {
		this.destinationName = destinationName;
	}

	// Constructor to verify average speed always > 0
	public RouteDirectionInfo(float averageSpeed, TurnType turnType) {
		this.averageSpeed = averageSpeed == 0 ? 1 : averageSpeed;
		this.turnType = turnType;
	}

	public RouteDataObject getRouteDataObject() {
		return routeDataObject;
	}

	public void setRouteDataObject(RouteDataObject routeDataObject) {
		this.routeDataObject = routeDataObject;
	}

	public String getDescriptionRoute(OsmandApplication ctx) {
		if (!descriptionRoute.endsWith(OsmAndFormatter.getFormattedDistance(distance, ctx))) {
			descriptionRoute += " " + OsmAndFormatter.getFormattedDistance(distance, ctx);
		}
		return descriptionRoute.trim();
	}

	public String getDescriptionRoute(OsmandApplication ctx, int collectedDistance) {
		if (!descriptionRoute.endsWith(OsmAndFormatter.getFormattedDistance(collectedDistance, ctx))) {
			descriptionRoute += " " + OsmAndFormatter.getFormattedDistance(collectedDistance, ctx);
		}
		return descriptionRoute.trim();
	}

	public void setDescriptionRoute(String descriptionRoute) {
		this.descriptionRoute = descriptionRoute;
	}

	public String getDescriptionRoutePart(@NonNull Context context) {
		return getDescriptionRoutePart(context, false);
	}

	public String getDescriptionRoutePart(@NonNull Context context, boolean forceTurnType) {
		if (forceTurnType && Algorithms.isEmpty(descriptionRoute)) {
			return getHeadDescription(context, RouteCalculationResult.toString(turnType, context, true));
		}
		return getHeadDescription(context, descriptionRoute);
	}

	@NonNull
	private String getHeadDescription(@NonNull Context context, @NonNull String description) {
		if (headBearing == null || !description.equals(context.getString(R.string.route_head))) {
			return description;
		}
		String direction = context.getString(OsmAndFormatter.getCardinalDirectionNameId(headBearing));
		String head = context.getString(R.string.route_head_direction, direction);
		if (straightLine) {
			OsmandApplication app = (OsmandApplication) context.getApplicationContext();
			String azimuth = OsmAndFormatter.getFormattedCompassAzimuth(headBearing, app);
			return context.getString(R.string.ltr_or_rtl_combine_via_bold_point, head, azimuth);
		}
		return head;
	}

	void copyDescription(@NonNull RouteDirectionInfo info) {
		descriptionRoute = info.descriptionRoute;
		headBearing = info.headBearing;
		straightLine = info.straightLine;
	}

	public void setHeadBearing(float headBearing, boolean straightLine) {
		this.headBearing = headBearing;
		this.straightLine = straightLine;
	}

	public String getRef() {
		return ref;
	}

	public void setRef(String ref) {
		this.ref = ref;
	}

	public String getStreetName() {
		return streetName;
	}

	public void setStreetName(String streetName) {
		this.streetName = streetName;
	}

	public float getAverageSpeed() {
		return averageSpeed;
	}

	public void setAverageSpeed(float averageSpeed) {
		this.averageSpeed = averageSpeed == 0 ? 1 : averageSpeed;
	}

	// expected time after route point
	public int getExpectedTime() {
		return Math.round(distance / averageSpeed);
	}


	public TurnType getTurnType() {
		return turnType;
	}


	// calculated vars
	// after action (excluding expectedTime)
	public int afterLeftTime;
	// distance after action (for i.e. after turn to next turn)
	public int distance;

	public int getDistance() {
		return distance;
	}

	public void setDistance(int distance) {
		this.distance = distance;
	}

	@Nullable
	public ExitInfo getExitInfo() {
		return exitInfo;
	}

	public void setExitInfo(@Nullable ExitInfo exitInfo) {
		this.exitInfo = exitInfo;
	}

	public String getDestinationRef() {
		return destinationRef;
	}

	public void setDestinationRef(String destinationRef) {
		this.destinationRef = destinationRef;
	}

	public String getDestinationRefAndName() {
		String[] destinations = {destinationRef, destinationName};
		String res = "";
		for (String s : destinations) {
			if (!res.isEmpty()) {
				res += ", ";
			}
			if (!Algorithms.isEmpty(s)) {
				res += s;
			}
		}
		return res;
	}
}