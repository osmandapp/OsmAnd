package net.osmand.plus.plugins.weather.widgets

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import net.osmand.plus.R
import net.osmand.plus.plugins.weather.enums.WeatherPeriod
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.views.mapwidgets.configure.settings.BaseSimpleWidgetInfoFragment
import net.osmand.plus.widgets.alert.AlertDialogData
import net.osmand.plus.widgets.alert.SingleSelectionDialogFragment

class WeatherWidgetInfoFragment : BaseSimpleWidgetInfoFragment() {

	companion object {
		private const val PERIOD_KEY = "weather_period"
		private const val PERIOD_REQUEST_KEY = "weather_period_request_key"
	}

	private var periodPref: OsmandPreference<WeatherPeriod>? = null
	private var period = WeatherPeriod.NOW
	private var periodText: TextView? = null

	override fun initParams(bundle: Bundle) {
		super.initParams(bundle)
		val widget = widgetInfo?.widget as? WeatherWidget
		if (widget != null) {
			val pref = widget.widgetState.periodPref
			periodPref = pref
			period = WeatherPeriod.entries[bundle.getInt(PERIOD_KEY, pref.getModeValue(appMode).ordinal)]
		} else {
			dismiss()
		}
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putInt(PERIOD_KEY, period.ordinal)
	}

	override fun setupMainContent(container: ViewGroup) {
		inflate(R.layout.fragment_widget_settings_weather, container)
		val periodContainer = container.findViewById<View>(R.id.period_container)
		periodContainer.setOnClickListener { showPeriodDialog() }
		periodContainer.background = pressedStateDrawable
		periodText = container.findViewById(R.id.selected_period)
		updatePeriodText()
		SingleSelectionDialogFragment.setResultListener(this, PERIOD_REQUEST_KEY) { index ->
			period = WeatherPeriod.entries[index]
			updatePeriodText()
		}
	}

	private fun showPeriodDialog() {
		val items = WeatherPeriod.entries.map { it.getTitle(app) as CharSequence }.toTypedArray()
		val dialogData = AlertDialogData(requireContext(), nightMode)
			.setTitle(R.string.weather_widget_period)
			.setControlsColor(ColorUtilities.getActiveColor(app, nightMode))
		SingleSelectionDialogFragment.showInstance(this, PERIOD_REQUEST_KEY, dialogData, items, period.ordinal)
	}

	private fun updatePeriodText() {
		periodText?.text = period.getTitle(app)
	}

	override fun applySettings() {
		periodPref?.setModeValue(appMode, period)
		super.applySettings()
	}

	override fun getAnalyticsScreen(): String = "weather_widget_info"
}
