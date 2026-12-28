package net.osmand.plus.plugins.parking;

import static net.osmand.plus.views.mapwidgets.WidgetType.PARKING;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.Location;
import net.osmand.data.LatLon;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.plugins.parking.ParkingWidgetState.ParkingWidgetMode;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.plus.views.AnimateDraggingMapThread;
import net.osmand.plus.views.OsmandMapTileView;
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings;
import net.osmand.plus.views.mapwidgets.WidgetsPanel;
import net.osmand.plus.views.mapwidgets.widgets.SimpleWidget;
import net.osmand.util.Algorithms;

import java.util.concurrent.TimeUnit;

/**
 * control that shows a distance between
 * the current position on the map
 * and the location of the parked car,
 * or the time left / end time of a time-limited parking
 */
public class ParkingMapWidget extends SimpleWidget {

	private final ParkingPositionPlugin plugin;
	private final ParkingWidgetState widgetState;

	private final float[] calculations = new float[1];
	private int cachedMeters;
	private ParkingWidgetMode cachedMode;
	private Long cachedTime;

	public ParkingMapWidget(@NonNull ParkingPositionPlugin plugin, @NonNull MapActivity mapActivity,
	                        @NonNull ParkingWidgetState widgetState, @Nullable String customId, @Nullable WidgetsPanel widgetsPanel) {
		super(mapActivity, PARKING, customId, widgetsPanel);
		this.plugin = plugin;
		this.widgetState = widgetState;
	}

	@Override
	protected void setupView(@NonNull View view) {
		super.setupView(view);
		setText(null, null);
		setIcons(PARKING);
		updateInfo(null);
	}

	@Override
	protected View.OnClickListener getOnClickListener() {
		return v -> {
			OsmandMapTileView view = mapActivity.getMapView();
			AnimateDraggingMapThread thread = view.getAnimatedDraggingThread();
			LatLon parkingPoint = plugin.getParkingPosition();
			if (parkingPoint != null) {
				int fZoom = Math.max(view.getZoom(), 15);
				thread.startMoving(parkingPoint.getLatitude(), parkingPoint.getLongitude(), fZoom);
			}
		};
	}

	@NonNull
	@Override
	public ParkingWidgetState getWidgetState() {
		return widgetState;
	}

	@Override
	public void copySettingsFromMode(@NonNull ApplicationMode sourceAppMode, @NonNull ApplicationMode appMode, @Nullable String customId) {
		super.copySettingsFromMode(sourceAppMode, appMode, customId);
		widgetState.copyPrefsFromMode(sourceAppMode, appMode, customId);
	}

	@Nullable
	@Override
	protected String getAdditionalWidgetName() {
		if (widgetState != null) {
			ParkingWidgetMode mode = getDisplayedMode();
			return mode == ParkingWidgetMode.DISTANCE ? null : getString(mode.titleId);
		}
		return null;
	}

	@Override
	protected void updateSimpleWidgetInfo(@Nullable DrawSettings drawSettings) {
		ParkingWidgetMode mode = getDisplayedMode();
		if (cachedMode != mode) {
			cachedMode = mode;
			cachedMeters = 0;
			cachedTime = null;
			setText(null, null);
			updateWidgetName();
		}
		if (mode == ParkingWidgetMode.DISTANCE) {
			updateDistance();
		} else {
			updateTime(mode);
		}
	}

	@NonNull
	private ParkingWidgetMode getDisplayedMode() {
		boolean timeLimited = plugin.getParkingPosition() != null && plugin.getParkingType() && plugin.getParkingTime() > 0;
		return timeLimited ? widgetState.getModePreference().get() : ParkingWidgetMode.DISTANCE;
	}

	private void updateTime(@NonNull ParkingWidgetMode mode) {
		long endTime = plugin.getParkingTime();
		boolean showEndTime = mode == ParkingWidgetMode.END_TIME;
		long time = showEndTime ? endTime : TimeUnit.MILLISECONDS.toMinutes(endTime - System.currentTimeMillis());
		if (cachedTime == null || cachedTime != time) {
			cachedTime = time;
			if (showEndTime) {
				setTimeText(time);
			} else {
				String duration = Algorithms.formatMinutesDuration((int) Math.abs(time), true);
				setText(time < 0 ? "-" + duration : duration, app.getString(R.string.int_hour));
			}
		}
	}

	private void updateDistance() {
		LatLon point = plugin.getParkingPosition();
		if (point != null && !app.getRoutingHelper().isFollowingMode()) {
			OsmandMapTileView view = mapActivity.getMapView();
			Location.distanceBetween(view.getLatitude(), view.getLongitude(), point.getLatitude(), point.getLongitude(), calculations);
			int d = (int) calculations[0];
			if (isUpdateNeeded() || distChanged(cachedMeters, d)) {
				cachedMeters = d;
				if (cachedMeters <= 20) {
					cachedMeters = 0;
					setText(null, null);
				} else {
					String distance = OsmAndFormatter.getFormattedDistance(cachedMeters, mapActivity.getApp());
					int ls = distance.lastIndexOf(' ');
					if (ls == -1) {
						setText(distance, null);
					} else {
						setText(distance.substring(0, ls), distance.substring(ls + 1));
					}
				}
			}
		} else if (cachedMeters != 0) {
			cachedMeters = 0;
			setText(null, null);
		}
	}

	@Override
	public boolean isMetricSystemDepended() {
		return true;
	}

	private boolean distChanged(int oldDist, int dist) {
		return oldDist == 0 || Math.abs(oldDist - dist) >= 30;
	}
}