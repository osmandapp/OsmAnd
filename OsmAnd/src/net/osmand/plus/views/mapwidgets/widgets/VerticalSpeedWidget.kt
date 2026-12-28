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
import net.osmand.plus.views.mapwidgets.widgetstates.VerticalSpeedWidgetState
import kotlin.math.roundToInt

class VerticalSpeedWidget(
	mapActivity: MapActivity,
	private val widgetState: VerticalSpeedWidgetState,
	customId: String?,
	widgetsPanel: WidgetsPanel?
) : SimpleWidget(mapActivity, WidgetType.VERTICAL_SPEED, customId, widgetsPanel),
	BarometerListener, DefaultLifecycleObserver, View.OnAttachStateChangeListener {

	private val barometer = app.barometer
	private var cachedText: String? = null
	private var cachedAirPressureMode = false
	private var lastUpdateTime = 0L

	val isAirPressureMode: Boolean
		get() = widgetState.airPressureMode.get()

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

	override fun getWidgetState(): VerticalSpeedWidgetState = widgetState

	override fun getWidgetName(): String =
		getString(if (isAirPressureMode) R.string.map_settings_weather_air_pressure else R.string.vertical_speed)

	override fun updateSimpleWidgetInfo(drawSettings: DrawSettings?) {
		if (cachedAirPressureMode != isAirPressureMode) {
			updateModeViews()
		}
		val value = if (isAirPressureMode) formatAirPressure() else formatVerticalSpeed()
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
		val unit = app.weatherHelper.weatherSettings.weatherPressureUnit.get()
		return when (unit) {
			PressureUnit.MILLIMETERS_OF_MERCURY -> formatPressure(hpa * MMHG_IN_HPA, unit, 1)
			PressureUnit.INCHES_OF_MERCURY -> formatPressure(hpa * INHG_IN_HPA, unit, 2)
			else -> formatPressure(hpa, PressureUnit.HECTOPASCALS, 1)
		}
	}

	private fun formatPressure(value: Float, unit: PressureUnit, decimals: Int): FormattedValue =
		OsmAndFormatter.formatValue(value, getString(unit.unitId), true, decimals, app)

	private fun updateModeViews() {
		cachedAirPressureMode = isAirPressureMode
		if (cachedAirPressureMode) {
			setIcons(R.drawable.widget_weather_air_pressure_day, R.drawable.widget_weather_air_pressure_night)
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
