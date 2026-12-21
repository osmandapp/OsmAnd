package net.osmand.plus.views.mapwidgets.widgets;


import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.Location;
import net.osmand.OnResultCallback;
import net.osmand.core.android.MapRendererView;
import net.osmand.data.LatLon;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.mapmarkers.MapMarker;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.preferences.OsmandPreference;
import net.osmand.plus.utils.NativeUtilities;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings;
import net.osmand.plus.views.mapwidgets.WidgetType;
import net.osmand.plus.views.mapwidgets.WidgetsPanel;
import net.osmand.plus.views.mapwidgets.utils.AverageGlideComputer;
import net.osmand.plus.views.mapwidgets.widgetstates.GlideTargetWidgetState;
import net.osmand.plus.views.mapwidgets.widgetstates.ResizableWidgetState;
import net.osmand.util.CollectionUtils;
import net.osmand.util.MapUtils;

import java.util.Objects;

public class GlideTargetWidget extends GlideBaseWidget {

	private final GlideTargetWidgetState widgetState;
	private Location cachedCurrentLocation = null;
	private Double cachedCurrentAltitude =null;
	private LatLon cachedTargetLocation = null;
	private Double cachedTargetAltitude = null;
	private String cachedFormattedRatio = null;

	private boolean cachedTargetAltitudeMode;
	private boolean forceUpdate; // becomes 'true' when widget state switched or the altitude units changed

	public GlideTargetWidget(@NonNull OsmandApplication app, @Nullable MapActivity mapActivity, @NonNull GlideTargetWidgetState widgetState, @Nullable String customId, @Nullable WidgetsPanel widgetsPanel) {
		super(app, mapActivity, WidgetType.GLIDE_TARGET, customId, widgetsPanel);
		this.widgetState = widgetState;
	}

	@Override
	protected void setupView(@NonNull View view) {
		super.setupView(view);
		cachedTargetAltitudeMode = isInTargetAltitudeState();
		updateInfo(null);
		updateWidgetName();
	}

	@Override
	protected View.OnClickListener getOnClickListener() {
		return v -> {
			widgetState.changeToNextState();
			updateInfo(null);
		};
	}

	@Override
	protected void updateSimpleWidgetInfo(@Nullable DrawSettings drawSettings) {
		// the mode is switched either by tap or from the widget settings
		if (cachedTargetAltitudeMode != isInTargetAltitudeState()) {
			cachedTargetAltitudeMode = isInTargetAltitudeState();
			forceUpdate = true;
			updateWidgetName();
		}
		if (isInTargetAltitudeState()) {
			updateTargetAltitude();
		} else {
			updateRequiredRatioToTarget();
		}
	}

	@Nullable
	protected String getWidgetName() {
		if (widgetState != null) {
			return getString(isInTargetAltitudeState() ? R.string.target_elevation : R.string.glide_ratio_to_target);
		}
		return widgetType != null ? getString(widgetType.titleId) : null;
	}

	@Override
	public GlideTargetWidgetState getWidgetState() {
		return widgetState;
	}

	@Override
	public boolean isAltitudeMetricDepended() {
		return true;
	}

	@Override
	public void copySettings(@NonNull ApplicationMode appMode, @Nullable String customId) {
		copySettingsFromMode(appMode, appMode, customId);
		// copySettingsFromMode does not copy the Height setting, so copy it here
		ResizableWidgetState duplicateState = new ResizableWidgetState(app, customId, widgetType, getDefaultWidgetSize());
		duplicateState.getWidgetSizePref().setModeValue(appMode, getWidgetSizePref().getModeValue(appMode));
	}

	@Override
	public void copySettingsFromMode(@NonNull ApplicationMode sourceAppMode, @NonNull ApplicationMode appMode, @Nullable String customId) {
		super.copySettingsFromMode(sourceAppMode, appMode, customId);
		widgetState.copyPrefsFromMode(sourceAppMode, appMode, customId);
	}

	private void updateTargetAltitude() {
		LatLon targetLocation = getTargetLocation();
		boolean locationChanged = !MapUtils.areLatLonEqual(targetLocation, cachedTargetLocation);

		if (isUpdateNeeded()) {
			// the altitude units changed: show the value again even if it is the same
			forceUpdate = true;
		}

		if (!forceUpdate && !locationChanged && !isTimeToUpdate(LONG_UPDATE_INTERVAL_MILLIS)) {
			// Avoid too frequent calculations
			return;
		}

		cachedTargetLocation = targetLocation;

		calculateAltitude(targetLocation, targetAltitude -> {
			if (!isInTargetAltitudeState()) {
				// the mode was switched while the altitude was resolved
				return;
			}
			markUpdated();
			if (forceUpdate || !AverageGlideComputer.areAltitudesEqual(cachedTargetAltitude, targetAltitude)) {
				cachedTargetAltitude = targetAltitude;
				if (cachedTargetAltitude == null) {
					setText(NO_VALUE, null);
				} else {
					String formattedAltitude = OsmAndFormatter.getFormattedAlt(cachedTargetAltitude, app);
					int index = formattedAltitude.lastIndexOf(' ');
					if (index == -1) {
						setText(formattedAltitude, null);
					} else {
						setText(formattedAltitude.substring(0, index), formattedAltitude.substring(index + 1));
					}
				}
			}
			forceUpdate = false;
		});
	}

	private void updateRequiredRatioToTarget() {
		Location currentLocation = getCurrentLocation();
		boolean currentLocationChanged = !MapUtils.areLatLonEqual(currentLocation, cachedCurrentLocation);

		Double currentAltitude = currentLocation != null && currentLocation.hasAltitude()
				? currentLocation.getAltitude()
				: null;
		boolean currentAltitudeChanged = !AverageGlideComputer.areAltitudesEqual(currentAltitude, cachedCurrentAltitude);

		LatLon targetLocation = getTargetLocation();
		boolean targetLocationChanged = !MapUtils.areLatLonEqual(targetLocation, cachedTargetLocation);

		boolean anyChanged = currentLocationChanged || currentAltitudeChanged || targetLocationChanged;
		if (!forceUpdate && !anyChanged && !isTimeToUpdate(LONG_UPDATE_INTERVAL_MILLIS)) {
			// Avoid too frequent calculations
			return;
		}

		markUpdated();
		cachedCurrentLocation = currentLocation;
		cachedCurrentAltitude = currentAltitude;
		cachedTargetLocation = targetLocation;

		calculateAltitude(targetLocation, targetAltitude -> {
			if (isInTargetAltitudeState()) {
				// the mode was switched while the altitude was resolved
				return;
			}
			markUpdated();
			if (forceUpdate || anyChanged || !AverageGlideComputer.areAltitudesEqual(cachedTargetAltitude, targetAltitude)) {
				cachedTargetAltitude = targetAltitude;
				String ratio = calculateFormattedRatio(currentLocation, currentAltitude, targetLocation, targetAltitude);
				if (forceUpdate || !Objects.equals(cachedFormattedRatio, ratio)) {
					cachedFormattedRatio = ratio;
					if (cachedFormattedRatio != null) {
						setText(cachedFormattedRatio, null);
					} else {
						setText(NO_VALUE, null);
					}
				}
			}
			forceUpdate = false;
		});
	}

	@Nullable
	private Location getCurrentLocation() {
		return locationProvider.getLastKnownLocation();
	}

	@Nullable
	private LatLon getTargetLocation() {
		MapMarker mapMarker = app.getMapMarkersHelper().getFirstMapMarker();
		if (mapMarker != null) {
			return new LatLon(mapMarker.getLatitude(), mapMarker.getLongitude());
		}
		return null;
	}

	private void calculateAltitude(@Nullable LatLon location, @NonNull OnResultCallback<Double> callback) {
		MapRendererView mapRenderer = app.getOsmandMap().getMapView().getMapRenderer();
		if (mapRenderer == null || location == null) {
			callback.onResult(null);
		} else {
			NativeUtilities.getAltitudeForLatLon(mapRenderer, location, callback);
		}
	}

	@Nullable
	private String calculateFormattedRatio(Location l1, Double a1, LatLon l2, Double a2) {
		if (CollectionUtils.anyIsNull(l1, a1, l2, a2)) {
			return null;
		}
		LatLon l1LatLon = new LatLon(l1.getLatitude(), l1.getLongitude());
		return AverageGlideComputer.calculateFormattedRatio(app, l1LatLon, l2, a1, a2);
	}

	public boolean isInTargetAltitudeState() {
		return widgetState.getPreference().get();
	}

	@NonNull
	public OsmandPreference<Boolean> getModePreference() {
		return widgetState.getPreference();
	}
}
