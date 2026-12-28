package net.osmand.plus.plugins.externalsensors.power

import android.graphics.Color
import android.view.View
import androidx.annotation.ColorInt
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.plugins.externalsensors.devices.sensors.SensorTextWidget
import net.osmand.plus.plugins.externalsensors.devices.sensors.SensorWidgetDataFieldType.BIKE_POWER
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.settings.bottomsheets.FtpBottomSheet
import net.osmand.plus.views.mapwidgets.WidgetsPanel
import net.osmand.plus.views.mapwidgets.appearance.ResolvedPanelAppearance
import net.osmand.shared.power.PowerAccumulator
import net.osmand.shared.power.PowerZone
import java.util.Locale
import kotlin.math.roundToInt

class BikePowerWidget @JvmOverloads constructor(
	mapActivity: MapActivity,
	appMode: ApplicationMode,
	private val ridePower: RidePower,
	customId: String? = null,
	widgetsPanel: WidgetsPanel? = null
) : SensorTextWidget(mapActivity, appMode, BIKE_POWER, customId, widgetsPanel) {

	val powerModePreference: OsmandPreference<BikePowerMode> = registerPowerModePref(customId)
	val averageIntervalPreference: OsmandPreference<Int> = registerAverageIntervalPref(customId)

	private var shownText: Pair<String, String?>? = null
	private var shownZone: PowerZone? = null

	private val ftp: Int
		get() = settings.FUNCTIONAL_THRESHOLD_POWER.get()

	private fun getShownMode(): BikePowerMode? =
		if (isShowSensorData) powerModePreference.get() else null

	override fun updateDeviceValue() {
		val mode = getShownMode()
		if (mode == null || mode == BikePowerMode.CURRENT) {
			shownText = null
			showZone(null)
			super.updateDeviceValue()
			return
		}
		if (mode.needsFtp && ftp <= 0) {
			showZone(null)
			showText(getString(R.string.set_ftp), null)
			return
		}
		val watts = widgetDevice?.let { ridePower.getWatts(it.deviceId, mode, averageIntervalPreference.get()) }
		if (watts == null || mode.isZone && !hasActualSensorData()) {
			showZone(null)
			showText(NO_VALUE, null)
			return
		}
		when (mode) {
			BikePowerMode.ZONE -> {
				showZone(null)
				showText(PowerZone.of(watts, ftp).number.toString(), null)
			}
			BikePowerMode.COLORED_ZONE -> {
				val zone = PowerZone.of(watts, ftp)
				showText(zone.number.toString(), null)
				showZone(zone)
			}
			BikePowerMode.INTENSITY -> {
				showZone(null)
				showText(String.format(Locale.US, "%.2f", watts / ftp), getString(mode.unitId))
			}
			else -> {
				showZone(null)
				showText(watts.roundToInt().toString(), getString(mode.unitId))
			}
		}
	}

	private fun showText(text: String, unit: String?) {
		val newText = text to unit
		if (isUpdateNeeded || newText != shownText) {
			shownText = newText
			setText(text, unit)
		}
	}

	private fun showZone(zone: PowerZone?) {
		if (zone != shownZone) {
			shownZone = zone
			applyZoneColors()
			if (zone == null) {
				panelAppearance?.let { super.onPanelAppearanceChanged(it) }
			}
		}
	}

	private fun applyZoneColors() {
		val zone = shownZone ?: return
		val textColor = if (zone >= PowerZone.ANAEROBIC) Color.WHITE else Color.BLACK
		val background = view.findViewById<View>(R.id.widget_bg) ?: view
		background.setBackgroundColor(getZoneColor(zone))
		textView?.setTextColor(textColor)
		textView?.showOutline(false)
		widgetName?.setTextColor(textColor)
		widgetName?.showOutline(false)
	}

	@ColorInt
	private fun getZoneColor(zone: PowerZone): Int = app.getColor(zone.colorId)

	override fun onPanelAppearanceChanged(appearance: ResolvedPanelAppearance) {
		super.onPanelAppearanceChanged(appearance)
		applyZoneColors()
	}

	override fun getOnClickListener(): View.OnClickListener {
		val sensorClickListener = super.getOnClickListener()
		return View.OnClickListener { view ->
			if (getShownMode()?.needsFtp == true && ftp <= 0) {
				FtpBottomSheet.showInstance(mapActivity.supportFragmentManager, null, true, settings.applicationMode)
			} else {
				sensorClickListener.onClick(view)
			}
		}
	}

	override fun getWidgetName(): String? {
		val mode = getShownMode()
		return when (mode) {
			null, BikePowerMode.CURRENT -> super.getWidgetName()
			BikePowerMode.COLORED_ZONE -> getString(BikePowerMode.ZONE.titleId)
			else -> getString(mode.titleId)
		}
	}

	override fun copySettingsFromMode(sourceAppMode: ApplicationMode, appMode: ApplicationMode, customId: String?) {
		super.copySettingsFromMode(sourceAppMode, appMode, customId)
		registerPowerModePref(customId).setModeValue(appMode, powerModePreference.getModeValue(sourceAppMode))
		registerAverageIntervalPref(customId).setModeValue(appMode, averageIntervalPreference.getModeValue(sourceAppMode))
	}

	private fun registerPowerModePref(customId: String?): OsmandPreference<BikePowerMode> =
		settings.registerEnumStringPreference(
			POWER_MODE_PREF_ID + customId.orEmpty(), BikePowerMode.CURRENT,
			BikePowerMode.values(), BikePowerMode::class.java
		).makeProfile()

	private fun registerAverageIntervalPref(customId: String?): OsmandPreference<Int> =
		settings.registerIntPreference(AVERAGE_INTERVAL_PREF_ID + customId.orEmpty(), 0).makeProfile()

	companion object {
		private const val POWER_MODE_PREF_ID = "bike_power_widget_mode"
		private const val AVERAGE_INTERVAL_PREF_ID = "bike_power_average_interval"

		@JvmField
		val AVERAGE_INTERVALS = listOf(0, 3, 10, 30, 60, 300, 600, 1200, PowerAccumulator.HISTORY_SECONDS)

		@JvmStatic
		fun formatInterval(app: OsmandApplication, seconds: Int): String = when {
			seconds == 0 -> app.getString(R.string.bike_power_whole_ride)
			seconds < 60 -> app.getString(R.string.ltr_or_rtl_combine_via_space, seconds.toString(), app.getString(R.string.shared_string_sec))
			else -> app.getString(R.string.ltr_or_rtl_combine_via_space, (seconds / 60).toString(), app.getString(R.string.shared_string_minute_lowercase))
		}
	}
}
