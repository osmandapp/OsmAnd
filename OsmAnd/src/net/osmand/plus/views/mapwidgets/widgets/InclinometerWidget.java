package net.osmand.plus.views.mapwidgets.widgets;

import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.view.View;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;

import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings;
import net.osmand.plus.views.mapwidgets.WidgetType;
import net.osmand.plus.views.mapwidgets.WidgetsPanel;
import net.osmand.plus.views.mapwidgets.appearance.PanelAppearanceApplier;
import net.osmand.plus.views.mapwidgets.appearance.ResolvedPanelAppearance;
import net.osmand.plus.views.mapwidgets.configure.settings.InclinometerCalibrationFragment;
import net.osmand.plus.views.mapwidgets.utils.InclinometerSensor;
import net.osmand.plus.views.mapwidgets.utils.InclinometerSensor.InclinometerListener;
import net.osmand.plus.views.mapwidgets.widgetstates.InclinometerWidgetState;
import net.osmand.plus.views.mapwidgets.widgetstates.ResizableWidgetState;

import java.util.Locale;
import java.util.Objects;

public class InclinometerWidget extends SimpleWidget implements InclinometerListener {

	private static final float ZONE_HYSTERESIS_DEGREES = 1f;

	private static final String ARROW_UP = "\u2191";
	private static final String ARROW_RIGHT = "\u2192";
	private static final String ARROW_DOWN = "\u2193";
	private static final String ARROW_LEFT = "\u2190";

	private enum TiltZone {
		SAFE, WARNING, CRITICAL
	}

	private final InclinometerWidgetState widgetState;
	private final InclinometerSensor sensor;

	private TiltZone zone = TiltZone.SAFE;
	private boolean hasValue;
	private float angle;
	@Nullable
	private String cachedText;
	@Nullable
	private String cachedDirection;
	@Nullable
	private InclinometerIconDrawable iconDrawable;

	public InclinometerWidget(@NonNull MapActivity mapActivity, @NonNull InclinometerWidgetState widgetState,
	                          @Nullable String customId, @Nullable WidgetsPanel widgetsPanel) {
		super(mapActivity, widgetState.getWidgetType(), customId, widgetsPanel);
		this.widgetState = widgetState;
		this.sensor = app.getInclinometerSensor();
	}

	@Override
	protected void setupView(@NonNull View view) {
		super.setupView(view);
		setIcons(widgetType);
		cachedText = null;
		cachedDirection = null;
		if (hasValue) {
			updateText();
		} else {
			setText(NO_VALUE, null);
		}
		applyZoneStyle();
	}

	@Override
	public InclinometerWidgetState getWidgetState() {
		return widgetState;
	}

	@Override
	protected View.OnClickListener getOnClickListener() {
		return v -> {
			if (!sensor.isCalibrated()) {
				InclinometerCalibrationFragment.showInstance(mapActivity.getSupportFragmentManager());
				return;
			}
			// the units are switched either by tap or from the widget settings
			widgetState.changeToNextState();
			updateInfo(null);
		};
	}

	@Override
	protected void updateSimpleWidgetInfo(@Nullable DrawSettings drawSettings) {
		if (!sensor.isCalibrated()) {
			clearValue();
			return;
		}
		if (sensor.isSensorAvailable()) {
			sensor.requestUpdates(this);
		}
		if (hasValue) {
			updateText();
		}
	}

	@Override
	public void onInclinationChanged(float pitchDegrees, float rollDegrees) {
		if (!sensor.isCalibrated()) {
			clearValue();
			return;
		}
		angle = widgetType == WidgetType.INCLINOMETER_PITCH ? pitchDegrees : rollDegrees;
		hasValue = true;
		updateZone();
		updateText();
		updateIcon(angle);
	}

	// Without the calibration the tilt of the mount would look like the tilt of the vehicle
	private void clearValue() {
		if (!hasValue) {
			return;
		}
		hasValue = false;
		zone = TiltZone.SAFE;
		cachedText = null;
		cachedDirection = null;
		updateIcon(0);
		setText(NO_VALUE, null);
		ResolvedPanelAppearance appearance = getPanelAppearance();
		if (appearance != null) {
			onPanelAppearanceChanged(appearance);
		}
	}

	@Override
	public boolean isInclinometerActive() {
		return sensor.isCalibrated() && isAttached() && isViewVisible() && !mapActivity.isActivityDestroyed()
				&& mapActivity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED);
	}

	private void updateText() {
		String text = formatAngle(angle, widgetState.getPercentUnitsPref().get());
		String direction = getDirectionArrow(widgetType, angle);
		if (!Objects.equals(text, cachedText) || !Objects.equals(direction, cachedDirection)) {
			cachedText = text;
			cachedDirection = direction;
			CharSequence value = addDirectionArrow(widgetType, angle, text);
			setText(value.toString(), null);
			textView.setText(value);
		}
	}

	private void updateIcon(float degrees) {
		if (iconDrawable != null) {
			iconDrawable.setTilt(degrees);
		}
	}

	@Override
	public void setImageDrawable(@DrawableRes int iconId) {
		boolean nightIcon = iconId == widgetType.nightIconId;
		int outlineColor = ContextCompat.getColor(app, nightIcon
				? R.color.inclinometer_icon_outline_night : R.color.inclinometer_icon_outline_day);
		iconDrawable = new InclinometerIconDrawable(widgetType == WidgetType.INCLINOMETER_PITCH, outlineColor);
		updateIcon(hasValue ? angle : 0);
		setImageDrawable(iconDrawable);
	}

	@NonNull
	public static String formatAngle(float degrees, boolean percentUnits) {
		int value = Math.round(Math.abs(percentUnits ? InclinometerWidgetState.toPercent(degrees) : degrees));
		return String.format(Locale.getDefault(), percentUnits ? "%d%%" : "%d°", value);
	}

	// Arrow in place of a sign: up/down for the front (pitch), left/right for the lowered side (roll)
	@NonNull
	public static CharSequence addDirectionArrow(@NonNull WidgetType widgetType, float degrees, @NonNull String value) {
		String arrow = getDirectionArrow(widgetType, degrees);
		if (arrow == null) {
			return value;
		}
		float rotation = switch (arrow) {
			case ARROW_RIGHT -> 90;
			case ARROW_DOWN -> 180;
			case ARROW_LEFT -> 270;
			default -> 0;
		};
		SpannableString text = new SpannableString(arrow + value);
		text.setSpan(new TiltArrowSpan(rotation), 0, arrow.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		return text;
	}

	@Nullable
	private static String getDirectionArrow(@NonNull WidgetType widgetType, float degrees) {
		if (Math.round(Math.abs(degrees)) == 0) {
			return null;
		}
		if (widgetType == WidgetType.INCLINOMETER_PITCH) {
			return degrees > 0 ? ARROW_UP : ARROW_DOWN;
		}
		return degrees > 0 ? ARROW_RIGHT : ARROW_LEFT;
	}

	private void updateZone() {
		float tilt = Math.abs(angle);
		int warningAngle = widgetState.getWarningAnglePref().get();
		int criticalAngle = widgetState.getCriticalAnglePref().get();
		TiltZone newZone = switch (zone) {
			case SAFE -> tilt >= criticalAngle ? TiltZone.CRITICAL
					: tilt >= warningAngle ? TiltZone.WARNING : TiltZone.SAFE;
			case WARNING -> tilt >= criticalAngle ? TiltZone.CRITICAL
					: tilt < warningAngle - ZONE_HYSTERESIS_DEGREES ? TiltZone.SAFE : TiltZone.WARNING;
			case CRITICAL -> tilt >= criticalAngle - ZONE_HYSTERESIS_DEGREES ? TiltZone.CRITICAL
					: tilt >= warningAngle ? TiltZone.WARNING : TiltZone.SAFE;
		};
		if (newZone != zone) {
			zone = newZone;
			applyZoneStyle();
		}
	}

	private void applyZoneStyle() {
		ResolvedPanelAppearance appearance = getPanelAppearance();
		if (textView == null || !hasValue || appearance == null) {
			return;
		}
		PanelAppearanceApplier.applyPrimaryText(textView, appearance);
		boolean nightMode = isNightMode();
		if (zone == TiltZone.WARNING) {
			textView.setTextColor(ContextCompat.getColor(app, nightMode
					? R.color.inclinometer_level_warning_night : R.color.inclinometer_level_warning));
		} else if (zone == TiltZone.CRITICAL) {
			textView.setTextColor(ContextCompat.getColor(app, nightMode
					? R.color.inclinometer_level_critical_night : R.color.inclinometer_level_critical));
			textView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
		}
	}

	@Override
	protected void onPanelAppearanceChanged(@NonNull ResolvedPanelAppearance appearance) {
		super.onPanelAppearanceChanged(appearance);
		applyZoneStyle();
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
}
