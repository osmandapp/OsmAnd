package net.osmand.plus.views.mapwidgets.widgets;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.preferences.CommonPreference;
import net.osmand.plus.settings.backend.preferences.OsmandPreference;
import net.osmand.plus.utils.FormattedValue;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings;
import net.osmand.plus.views.mapwidgets.WidgetsPanel;
import net.osmand.plus.views.mapwidgets.utils.AverageGlideComputer;
import net.osmand.plus.views.mapwidgets.utils.AverageSpeedComputer;
import net.osmand.plus.views.mapwidgets.WidgetType;
import net.osmand.plus.views.mapwidgets.widgetstates.GlideAverageWidgetState;
import net.osmand.util.Algorithms;

import java.util.Objects;

public class GlideAverageWidget extends GlideBaseWidget {

	private static final String MEASURED_INTERVAL_PREF_ID = "average_glide_measured_interval_millis";

	private final GlideAverageWidgetState widgetState;
	protected final AverageGlideComputer averageGlideComputer;
	private final String intervalPrefBaseId;
	private final long defaultInterval;
	private final CommonPreference<Long> measuredIntervalPref;

	private String cachedText = null;
	private boolean cachedVerticalSpeedMode;
	private boolean forceUpdate; // becomes 'true' when widget state switched

	public GlideAverageWidget(@NonNull MapActivity mapActivity, @NonNull GlideAverageWidgetState widgetState, @Nullable String customId, @Nullable WidgetsPanel widgetsPanel) {
		this(mapActivity, widgetState, WidgetType.GLIDE_AVERAGE, MEASURED_INTERVAL_PREF_ID,
				AverageSpeedComputer.DEFAULT_INTERVAL_MILLIS, customId, widgetsPanel);
	}

	protected GlideAverageWidget(@NonNull MapActivity mapActivity, @NonNull GlideAverageWidgetState widgetState,
	                             @NonNull WidgetType widgetType, @NonNull String intervalPrefBaseId, long defaultInterval,
	                             @Nullable String customId, @Nullable WidgetsPanel widgetsPanel) {
		super(mapActivity, widgetType, customId, widgetsPanel);
		this.widgetState = widgetState;
		this.intervalPrefBaseId = intervalPrefBaseId;
		this.defaultInterval = defaultInterval;
		averageGlideComputer = app.getAverageGlideComputer();
		measuredIntervalPref = registerMeasuredIntervalPref(customId);
	}

	@Override
	protected void setupView(@NonNull View view) {
		super.setupView(view);
		updateModeViews();
		updateInfo(null);
	}

	@Override
	protected View.OnClickListener getOnClickListener() {
		return v -> {
			widgetState.changeToNextState();
			updateInfo(null);
		};
	}

	@Nullable
	@Override
	protected String getWidgetName() {
		if (widgetState != null && isInVerticalSpeedState()) {
			return getString(R.string.average_vertical_speed);
		}
		return widgetType != null ? getString(widgetType.titleId) : null;
	}

	@Override
	public GlideAverageWidgetState getWidgetState() {
		return widgetState;
	}

	@NonNull
	public Long getMeasuredInterval(@NonNull ApplicationMode appMode) {
		return measuredIntervalPref.getModeValue(appMode);
	}

	public void setMeasuredInterval(@NonNull ApplicationMode appMode, long measuredInterval) {
		measuredIntervalPref.setModeValue(appMode, measuredInterval);
	}

	@Override
	protected void updateSimpleWidgetInfo(@Nullable DrawSettings drawSettings) {
		// the mode is switched either by tap or from the widget settings
		if (cachedVerticalSpeedMode != isInVerticalSpeedState()) {
			forceUpdate = true;
			updateModeViews();
		}
		if (forceUpdate || isTimeToUpdate()) {
			markUpdated();
			long measuredInterval = measuredIntervalPref.get();
			FormattedValue value = isInVerticalSpeedState()
					? getVerticalSpeed(measuredInterval)
					: getRatio(measuredInterval);
			String text = value != null ? value.value + " " + value.unit : null;
			if (forceUpdate || !Objects.equals(text, cachedText)) {
				cachedText = text;
				if (value == null) {
					setText(NO_VALUE, null);
				} else {
					setText(value.value, value.unit);
				}
			}
			forceUpdate = false;
		}
	}

	@Nullable
	protected FormattedValue getRatio(long measuredInterval) {
		String ratio = averageGlideComputer.getFormattedAverageGlideRatio(measuredInterval);
		return Algorithms.isEmpty(ratio) ? null : new FormattedValue(0, ratio, null);
	}

	@Nullable
	protected FormattedValue getVerticalSpeed(long measuredInterval) {
		Double metersPerSecond = averageGlideComputer.getAverageVerticalSpeed(measuredInterval);
		if (metersPerSecond == null) {
			return null;
		}
		String unit;
		float speed;
		if (settings.SPEED_SYSTEM.get().getImperial()) {
			speed = (float) (metersPerSecond * OsmAndFormatter.FEET_IN_ONE_METER);
			unit = getString(R.string.ltr_or_rtl_combine_via_slash, getString(R.string.foot), getString(R.string.shared_string_sec));
		} else {
			speed = metersPerSecond.floatValue();
			unit = getString(R.string.m_s);
		}
		// round first, so that a slight sink is shown as "0.0" and not as "-0.0"
		speed = Math.round(speed * 10) / 10f;
		return OsmAndFormatter.formatValue(speed, unit, true, 1, app);
	}

	private void updateModeViews() {
		cachedVerticalSpeedMode = isInVerticalSpeedState();
		updateModeIcons();
		updateWidgetName();
	}

	private void updateModeIcons() {
		if (isInVerticalSpeedState()) {
			setIcons(R.drawable.widget_vertical_average_speed_day, R.drawable.widget_vertical_average_speed_night);
		} else {
			setIcons(widgetType);
		}
	}

	public boolean isInVerticalSpeedState() {
		return widgetState.getPreference().get();
	}

	@NonNull
	public OsmandPreference<Boolean> getModePreference() {
		return widgetState.getPreference();
	}

	@Override
	public void copySettings(@NonNull ApplicationMode appMode, @Nullable String customId) {
		copySettingsFromMode(appMode, appMode, customId);
	}

	@Override
	public void copySettingsFromMode(@NonNull ApplicationMode sourceAppMode, @NonNull ApplicationMode appMode, @Nullable String customId) {
		super.copySettingsFromMode(sourceAppMode, appMode, customId);
		widgetState.copyPrefsFromMode(sourceAppMode, appMode, customId);
		registerMeasuredIntervalPref(customId).setModeValue(appMode, measuredIntervalPref.getModeValue(sourceAppMode));
	}

	@NonNull
	private CommonPreference<Long> registerMeasuredIntervalPref(@Nullable String customId) {
		String prefId = Algorithms.isEmpty(customId)
				? intervalPrefBaseId
				: intervalPrefBaseId + customId;
		return settings.registerLongPreference(prefId, defaultInterval)
				.makeProfile()
				.cache();
	}
}
