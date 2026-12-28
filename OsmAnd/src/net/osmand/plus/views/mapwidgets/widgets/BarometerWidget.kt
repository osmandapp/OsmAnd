package net.osmand.plus.views.mapwidgets.widgets

import android.os.SystemClock
import android.view.View
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.plugins.weather.units.PressureUnit
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.utils.FormattedValue
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings
import net.osmand.plus.views.mapwidgets.WidgetType
import net.osmand.plus.views.mapwidgets.WidgetsPanel
import net.osmand.plus.views.mapwidgets.utils.Barometer.BarometerListener
import net.osmand.plus.views.mapwidgets.widgetstates.BarometerWidgetState
import kotlin.math.roundToInt

class BarometerWidget(
	mapActivity: MapActivity,
	private val widgetState: BarometerWidgetState,
	customId: String?,
	widgetsPanel: WidgetsPanel?
) : SimpleWidget(mapActivity, WidgetType.BAROMETER, customId, widgetsPanel),
	BarometerListener, DefaultLifecycleObserver, View.OnAttachStateChangeListener {

	private val barometer = app.barometer
	private var cachedText: String? = null
	private var cachedVerticalSpeedMode = false
	private var lastUpdateTime = 0L

	val isVerticalSpeedMode: Boolean
		get() = widgetState.verticalSpeedMode.get()

	override fun setupView(view: View) {
		super.setupView(view)
		view.addOnAttachStateChangeListener(this)
		setText(NO_VALUE, null)
		updateModeViews()
	}

	override fun onViewAttachedToWindow(view: View) {
		mapActivity.lifecycle.addObserver(this)
	}

	override fun onViewDetachedFromWindow(view: View) {
		mapActivity.lifecycle.removeObserver(this)
		barometer.removeListener(this)
	}

	override fun onStart(owner: LifecycleOwner) {
		barometer.addListener(this)
	}

	override fun onStop(owner: LifecycleOwner) {
		barometer.removeListener(this)
	}

	override fun onBarometerUpdated() {
		val now = SystemClock.elapsedRealtime()
		if (now - lastUpdateTime >= UPDATE_INTERVAL_MILLIS) {
			lastUpdateTime = now
			updateInfo(null)
		}
	}

	override fun getOnClickListener() = View.OnClickListener {
		widgetState.changeToNextState()
		updateInfo(null)
	}

	override fun getWidgetState(): BarometerWidgetState = widgetState

	override fun getWidgetName(): String =
		getString(if (isVerticalSpeedMode) R.string.vertical_speed else R.string.map_settings_weather_air_pressure)

	override fun updateSimpleWidgetInfo(drawSettings: DrawSettings?) {
		if (cachedVerticalSpeedMode != isVerticalSpeedMode) {
			updateModeViews()
		}
		val value = if (isVerticalSpeedMode) formatVerticalSpeed() else formatAirPressure()
		val text = value?.let { "${it.value} ${it.unit}" }
		if (text != cachedText) {
			cachedText = text
			setText(value?.value ?: NO_VALUE, value?.unit)
		}
	}

	private fun formatVerticalSpeed(): FormattedValue? {
		val metersPerSecond = barometer.verticalSpeed ?: return null
		val imperial = settings.SPEED_SYSTEM.get().imperial
		val speed = if (imperial) metersPerSecond * OsmAndFormatter.FEET_IN_ONE_METER else metersPerSecond
		val unit = if (imperial) {
			getString(R.string.ltr_or_rtl_combine_via_slash, getString(R.string.foot), getString(R.string.shared_string_sec))
		} else {
			getString(R.string.m_s)
		}
		val tenths = (speed * 10).roundToInt()
		val formatted = OsmAndFormatter.formatValue(tenths / 10f, unit, true, 1, app)
		return if (tenths > 0) FormattedValue(formatted.valueSrc, "+" + formatted.value, unit) else formatted
	}

	private fun formatAirPressure(): FormattedValue? {
		val hpa = barometer.pressureHpa ?: return null
		val unitPref = app.weatherHelper.weatherSettings.weatherPressureUnit
		val unit = if (unitPref.isSet) unitPref.get() else PressureUnit.HECTOPASCALS
		return when (unit) {
			PressureUnit.MILLIMETERS_OF_MERCURY -> formatPressure(hpa * MMHG_IN_HPA, unit, 1)
			PressureUnit.INCHES_OF_MERCURY -> formatPressure(hpa * INHG_IN_HPA, unit, 2)
			else -> formatPressure(hpa, PressureUnit.HECTOPASCALS, 1)
		}
	}

	private fun formatPressure(value: Float, unit: PressureUnit, decimals: Int): FormattedValue =
		OsmAndFormatter.formatValue(value, getString(unit.unitId), true, decimals, app)

	private fun updateModeViews() {
		cachedVerticalSpeedMode = isVerticalSpeedMode
		if (cachedVerticalSpeedMode) {
			setIcons(R.drawable.widget_vertical_average_speed_day, R.drawable.widget_vertical_average_speed_night)
		} else {
			setIcons(widgetType)
		}
		updateWidgetName()
	}

	override fun copySettingsFromMode(sourceAppMode: ApplicationMode, appMode: ApplicationMode, customId: String?) {
		super.copySettingsFromMode(sourceAppMode, appMode, customId)
		widgetState.copyPrefsFromMode(sourceAppMode, appMode, customId)
	}

	companion object {
		private const val UPDATE_INTERVAL_MILLIS = 300L
		private const val MMHG_IN_HPA = 0.750062f
		private const val INHG_IN_HPA = 0.02953f
	}
}
