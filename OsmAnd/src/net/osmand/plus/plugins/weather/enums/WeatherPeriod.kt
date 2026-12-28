package net.osmand.plus.plugins.weather.enums

import net.osmand.plus.OsmandApplication
import net.osmand.plus.R

enum class WeatherPeriod(val hours: Int) {
	NOW(0),
	HOURS_3(3),
	HOURS_6(6),
	HOURS_9(9),
	HOURS_12(12),
	HOURS_24(24),
	HOURS_48(48);

	fun getTitle(app: OsmandApplication): String {
		return if (this == NOW) {
			app.getString(R.string.weather_widget_period_now)
		} else {
			app.getString(R.string.ltr_or_rtl_combine_via_space, hours.toString(), app.getString(R.string.int_hour))
		}
	}
}
