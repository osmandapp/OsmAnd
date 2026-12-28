package net.osmand.plus.plugins.weather.widgets

import net.osmand.plus.OsmandApplication
import net.osmand.plus.plugins.weather.enums.WeatherPeriod
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.views.mapwidgets.WidgetType
import net.osmand.plus.views.mapwidgets.widgetstates.WidgetState

class WeatherWidgetState(
	app: OsmandApplication,
	customId: String?,
	private val widgetType: WidgetType
) : WidgetState(app) {

	val periodPref: OsmandPreference<WeatherPeriod> = registerPeriodPref(customId)

	override fun getTitle(): String = app.getString(widgetType.titleId)

	override fun getSettingsIconId(nightMode: Boolean): Int = widgetType.getIconId(nightMode)

	override fun changeToNextState() {
		periodPref.set(WeatherPeriod.entries[(periodPref.get().ordinal + 1) % WeatherPeriod.entries.size])
	}

	override fun copyPrefs(appMode: ApplicationMode, customId: String?) {
		registerPeriodPref(customId).setModeValue(appMode, periodPref.getModeValue(appMode))
	}

	override fun copyPrefsFromMode(sourceAppMode: ApplicationMode, appMode: ApplicationMode, customId: String?) {
		registerPeriodPref(customId).setModeValue(appMode, periodPref.getModeValue(sourceAppMode))
	}

	private fun registerPeriodPref(customId: String?): OsmandPreference<WeatherPeriod> {
		val prefId = "weather_widget_period_" + widgetType.id + customId.orEmpty()
		return settings.registerEnumStringPreference(
			prefId, WeatherPeriod.NOW, WeatherPeriod.entries.toTypedArray(), WeatherPeriod::class.java
		).makeProfile()
	}
}
