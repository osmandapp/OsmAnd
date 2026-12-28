package net.osmand.plus.views.mapwidgets.widgetstates

import net.osmand.plus.OsmandApplication
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.views.mapwidgets.WidgetType

class VerticalSpeedWidgetState(app: OsmandApplication, customId: String?) : WidgetState(app) {

	val airPressureMode: OsmandPreference<Boolean> = registerPreference(customId)

	override fun getTitle(): String = app.getString(WidgetType.VERTICAL_SPEED.titleId)

	override fun getSettingsIconId(nightMode: Boolean): Int = WidgetType.VERTICAL_SPEED.getIconId(nightMode)

	override fun changeToNextState() {
		airPressureMode.set(!airPressureMode.get())
	}

	override fun copyPrefs(appMode: ApplicationMode, customId: String?) {
		copyPrefsFromMode(appMode, appMode, customId)
	}

	override fun copyPrefsFromMode(sourceAppMode: ApplicationMode, appMode: ApplicationMode, customId: String?) {
		registerPreference(customId).setModeValue(appMode, airPressureMode.getModeValue(sourceAppMode))
	}

	private fun registerPreference(customId: String?): OsmandPreference<Boolean> {
		val prefId = if (customId.isNullOrEmpty()) PREF_BASE_ID else "${PREF_BASE_ID}_$customId"
		return settings.registerBooleanPreference(prefId, false).makeProfile()
	}

	companion object {
		private const val PREF_BASE_ID = "vertical_speed_widget_show_air_pressure"
	}
}
