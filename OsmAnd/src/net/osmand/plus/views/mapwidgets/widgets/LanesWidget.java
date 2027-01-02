package net.osmand.plus.views.mapwidgets.widgets;

import static net.osmand.plus.views.mapwidgets.WidgetType.LANES;
import static net.osmand.plus.views.mapwidgets.WidgetsPanel.BOTTOM;

import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.Location;
import net.osmand.binary.RouteDataObject;
import net.osmand.plus.OsmAndLocationProvider;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.routepreparationmenu.MapRouteInfoMenu;
import net.osmand.plus.routing.NextDirectionInfo;
import net.osmand.plus.routing.RouteDirectionInfo;
import net.osmand.plus.routing.RoutingHelper;
import net.osmand.plus.routing.data.AnnounceTimeDistances;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.plus.utils.OsmAndFormatterParams;
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings;
import net.osmand.plus.views.mapwidgets.LanesDrawable;
import net.osmand.plus.views.mapwidgets.MapWidgetInfo;
import net.osmand.plus.views.mapwidgets.WidgetsPanel;
import net.osmand.plus.views.mapwidgets.appearance.PanelAppearanceApplier;
import net.osmand.plus.views.mapwidgets.appearance.ResolvedPanelAppearance;
import net.osmand.router.RouteResultPreparation;
import net.osmand.router.TurnType;
import net.osmand.util.MapUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

public class LanesWidget extends MapWidget {

	private static final int DISTANCE_CHANGE_THRESHOLD = 10;

	private final RoutingHelper routingHelper;

	private ImageView lanesImage;
	private TextView lanesText;
	private TextView lanesShadowText;

	private final LanesDrawable lanesDrawable;
	private AnnounceTimeDistances timeDistances;

	private int cachedDist;
	private int shadowRadius;
	boolean specialPosition;

	public LanesWidget(@NonNull MapActivity mapActivity, @Nullable String customId,
			@Nullable WidgetsPanel panel) {
		super(mapActivity, LANES, customId, panel);

		routingHelper = mapActivity.getApp().getRoutingHelper();
		lanesDrawable = new LanesDrawable(mapActivity, mapActivity.getMapView().getScaleCoefficient());
	}

	@Override
	protected void setupView(@NonNull View view) {
		super.setupView(view);

		lanesImage = view.findViewById(R.id.map_lanes);
		lanesText = view.findViewById(R.id.map_lanes_dist_text);
		lanesShadowText = view.findViewById(R.id.map_lanes_dist_text_shadow);
		lanesImage.setImageDrawable(lanesDrawable);

		updateVisibility(false);
	}

	@Override
	protected int getLayoutId() {
		return R.layout.lanes_widget;
	}

	@Override
	public void updateInfo(@NonNull View view, @Nullable DrawSettings drawSettings) {
		int imminent = -1;
		int[] lanes = null;
		String turnLanes = null;
		boolean[] busLanes = null;
		int distance = 0;

		boolean followingMode = routingHelper.isFollowingMode();
		boolean deviatedFromRoute = routingHelper.isDeviatedFromRoute();
		boolean notOsmAndGpxRoute = routingHelper.getCurrentGPXRoute() != null && !routingHelper.isCurrentGPXRouteV2();
		boolean mapLinkedToLocation = mapActivity.getMapViewTrackingUtilities().isMapLinkedToLocation();

		if (mapLinkedToLocation && (!followingMode || deviatedFromRoute || notOsmAndGpxRoute)) {
			OsmAndLocationProvider locationProvider = app.getLocationProvider();
			RouteDataObject ro = locationProvider.getLastKnownRouteSegment();
			if (ro != null) {
				Location lastKnownLocation = locationProvider.getLastKnownLocation();
				float degree = lastKnownLocation == null || !lastKnownLocation.hasBearing()
						? 0
						: lastKnownLocation.getBearing();
				lanes = RouteResultPreparation.parseTurnLanes(ro, degree / 180 * Math.PI);
				double angle = MapUtils.alignAngleDifference(degree / 180 * Math.PI - ro.directionRoute(0, true));
				boolean forward = Math.abs(angle) < Math.PI / 2;
				turnLanes = ro.getTurnLanes(forward);
				busLanes = ro.getBusLanes(forward);
				if (lanes == null) {
					lanes = RouteResultPreparation.parseLanes(ro, degree / 180 * Math.PI);
				}
			}
		} else if (routingHelper.isRouteCalculated() && followingMode) {
			NextDirectionInfo directionInfo = routingHelper.getNextRouteDirectionInfo(new NextDirectionInfo(), false);
			RouteDirectionInfo routeDirectionInfo = directionInfo != null ? directionInfo.directionInfo : null;
			TurnType turnType = routeDirectionInfo != null ? routeDirectionInfo.getTurnType() : null;

			if (timeDistances == null || timeDistances.getAppMode() != routingHelper.getAppMode()) {
				timeDistances = new AnnounceTimeDistances(routingHelper.getAppMode(), getMyApplication());
			}
			if (directionInfo != null && turnType != null &&
					!timeDistances.tooFarToDisplayLanes(turnType, directionInfo.distanceTo)) {
				lanes = directionInfo.directionInfo.getTurnType().getLanes();
				turnLanes = directionInfo.directionInfo.getTurnLanes();
				busLanes = directionInfo.directionInfo.getBusLanes();
				imminent = directionInfo.imminent;
				distance = directionInfo.distanceTo;
			}
		}

		if (!settings.SHOW_MINOR_TURNS.get()) {
			turnLanes = null;
		}
		boolean visible = lanes != null && lanes.length > 0 && !shouldHide();
		if (visible) {
			updateLanes(lanes, turnLanes, busLanes, imminent, distance);
		}

		updateVisibility(visible);
	}

	protected boolean shouldHide() {
		return MapRouteInfoMenu.chooseRoutesVisible || MapRouteInfoMenu.waypointsVisible ||
				MapRouteInfoMenu.followTrackVisible || visibilityHelper.shouldHideVerticalWidgets()
				|| panel == BOTTOM && visibilityHelper.shouldHideBottomWidgets();
	}

	@Override
	public boolean updateVisibility(boolean visible) {
		AndroidUiHelper.updateVisibility(lanesShadowText, visible && shadowRadius > 0);
		boolean updatedVisibility = super.updateVisibility(visible);

		if (specialPosition && updatedVisibility) {
			ViewGroup specialContainer = getSpecialContainer();
			specialContainer.removeAllViews();
			if (visible) {
				specialContainer.addView(getView());
			}
		}
		return updatedVisibility;
	}

	private void updateLanes(@NonNull int[] lanes, @Nullable String turnLanes, @Nullable boolean[] busLanes, int imminent, int distance) {
		boolean updateDrawable = !Arrays.equals(lanesDrawable.lanes, lanes)
				|| !Objects.equals(lanesDrawable.turnLanes, turnLanes)
				|| !Arrays.equals(lanesDrawable.busLanes, busLanes) || (imminent == 0) != lanesDrawable.imminent;
		if (updateDrawable) {
			lanesDrawable.imminent = imminent == 0;
			lanesDrawable.lanes = lanes;
			lanesDrawable.turnLanes = turnLanes;
			lanesDrawable.busLanes = busLanes;
			lanesDrawable.updateBounds();
			lanesImage.setImageDrawable(null);
			lanesImage.setImageDrawable(lanesDrawable);
			lanesImage.requestLayout();
			lanesImage.invalidate();
		}

		if (cachedDist == 0 || Math.abs(cachedDist - distance) > DISTANCE_CHANGE_THRESHOLD) {
			cachedDist = distance;
			if (distance == 0) {
				lanesShadowText.setText("");
				lanesText.setText("");
			} else {
				String formattedDistance = OsmAndFormatter.getFormattedDistance(distance, app,
						OsmAndFormatterParams.USE_LOWER_BOUNDS);
				lanesText.setText(formattedDistance);
				lanesShadowText.setText(formattedDistance);
			}
			lanesShadowText.invalidate();
			lanesText.invalidate();
		}
	}

	@Override
	protected void onPanelAppearanceChanged(@NonNull ResolvedPanelAppearance appearance) {
		super.onPanelAppearanceChanged(appearance);

		PanelAppearanceApplier.applyBackground(getView(), appearance);

		shadowRadius = appearance.getTextShadowRadius() / 2;
		PanelAppearanceApplier.applyPrimaryText(lanesText, lanesShadowText, appearance, shadowRadius);
	}

	@Override
	public void attachView(@NonNull ViewGroup container, @NonNull WidgetsPanel panel,
			@NonNull List<MapWidget> followingWidgets) {
		View view = getView();
		ViewGroup specialContainer = getSpecialContainer();
		specialPosition = panel == WidgetsPanel.TOP && followingWidgets.isEmpty();
		if (specialPosition) {
			specialContainer.removeAllViews();
			specialContainer.addView(view);
		} else {
			container.addView(view);
		}
	}

	@Override
	public boolean supportsPanelRowDivider() {
		return !specialPosition;
	}

	@Override
	public void detachView(@NonNull WidgetsPanel widgetsPanel, @NonNull List<MapWidgetInfo> widgets, @NonNull ApplicationMode mode) {
		super.detachView(widgetsPanel, widgets, mode);
		// Clear in case link to previous view of LanesWidget is lost
		getSpecialContainer().removeView(getView());
	}

	@NonNull
	private ViewGroup getSpecialContainer() {
		return mapActivity.findViewById(R.id.lanes_widget_special_position);
	}
}