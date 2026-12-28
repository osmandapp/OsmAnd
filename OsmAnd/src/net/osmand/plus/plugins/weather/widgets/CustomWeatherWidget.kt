package net.osmand.plus.plugins.weather.widgets

import androidx.annotation.LayoutRes
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.plugins.weather.enums.WeatherPeriod
import net.osmand.plus.views.mapwidgets.WidgetType

class CustomWeatherWidget(
	mapActivity: MapActivity,
	widgetType: WidgetType,
	customId: String?,
	band: Short) : WeatherWidget(mapActivity, widgetType, customId, null, band) {

	@LayoutRes
	override fun getContentLayoutId(): Int {
		return R.layout.widget_custom_vertical
	}

	override fun getPeriod(): WeatherPeriod = WeatherPeriod.NOW

	override fun openForecast() {
	}
}