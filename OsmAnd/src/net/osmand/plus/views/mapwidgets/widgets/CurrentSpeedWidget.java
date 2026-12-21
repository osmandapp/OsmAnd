package net.osmand.plus.views.mapwidgets.widgets;

import static net.osmand.plus.views.mapwidgets.WidgetType.CURRENT_SPEED;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.Location;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.plus.utils.FormattedValue;
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings;
import net.osmand.plus.views.mapwidgets.WidgetsPanel;

public class CurrentSpeedWidget extends SimpleWidget {

	public static final float LOW_SPEED_THRESHOLD_MPS = 6;
	public static final float UPDATE_THRESHOLD_MPS = .1f;
	public static final float LOW_SPEED_UPDATE_THRESHOLD_MPS = .015f; // Update more often while walking/running

	private float cachedSpeed;

	public CurrentSpeedWidget(@NonNull OsmandApplication app, @Nullable MapActivity mapActivity, @Nullable String customId, @Nullable WidgetsPanel widgetsPanel) {
		super(app, mapActivity, CURRENT_SPEED, customId, widgetsPanel);
	}

	@Override
	protected void setupView(@NonNull View view) {
		super.setupView(view);
		setIcons(CURRENT_SPEED);
		setText(null, null);
	}

	@Override
	protected void updateSimpleWidgetInfo(@Nullable DrawSettings drawSettings) {
		Location location = locationProvider.getLastKnownLocation();
		if (location != null && location.hasSpeed()) {
			float updateThreshold = cachedSpeed < LOW_SPEED_THRESHOLD_MPS
					? LOW_SPEED_UPDATE_THRESHOLD_MPS
					: UPDATE_THRESHOLD_MPS;
			if (isUpdateNeeded() || Math.abs(location.getSpeed() - cachedSpeed) > updateThreshold) {
				cachedSpeed = location.getSpeed();
				FormattedValue formattedSpeed = OsmAndFormatter.getFormattedSpeedValue(cachedSpeed, app);
				setText(formattedSpeed.value, formattedSpeed.unit);
			}
		} else if (cachedSpeed != 0) {
			cachedSpeed = 0;
			setText(isVerticalWidget() ? NO_VALUE : null, null);
		}
	}

	@Override
	public boolean isMetricSystemDepended() {
		return true;
	}
}