package net.osmand.plus.views.mapwidgets.configure.settings

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.StringRes
import net.osmand.plus.R
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.views.mapwidgets.WidgetType
import net.osmand.plus.views.mapwidgets.widgets.VerticalSpeedWidget
import net.osmand.plus.widgets.alert.AlertDialogData
import net.osmand.plus.widgets.alert.SingleSelectionDialogFragment

class VerticalSpeedWidgetInfoFragment : BaseSimpleWidgetInfoFragment() {

	private var widget: VerticalSpeedWidget? = null
	private var airPressureMode = false
	private lateinit var modeDescription: TextView

	override fun getWidget(): WidgetType = WidgetType.VERTICAL_SPEED

	override fun initParams(bundle: Bundle) {
		super.initParams(bundle)
		val verticalSpeedWidget = widgetInfo?.widget as? VerticalSpeedWidget
		if (verticalSpeedWidget == null) {
			dismiss()
			return
		}
		widget = verticalSpeedWidget
		val savedMode = verticalSpeedWidget.widgetState.airPressureMode.getModeValue(appMode)
		airPressureMode = bundle.getBoolean(KEY_AIR_PRESSURE_MODE, savedMode)
	}

	override fun setupMainContent(container: ViewGroup) {
		inflate(R.layout.fragment_widget_settings_glide_target, container)

		val modeButton = container.findViewById<View>(R.id.mode_container)
		modeButton.setOnClickListener { showModeDialog() }
		modeButton.background = pressedStateDrawable
		modeDescription = container.findViewById(R.id.mode_description)
		updateModeDescription()
		SingleSelectionDialogFragment.setResultListener(this, MODE_REQUEST_KEY) { index ->
			airPressureMode = index == 1
			updateModeDescription()
		}
	}

	private fun showModeDialog() {
		val items = arrayOf<CharSequence>(getString(getModeTitleId(false)), getString(getModeTitleId(true)))
		val dialogData = AlertDialogData(modeDescription.context, nightMode)
			.setTitle(R.string.shared_string_mode)
			.setControlsColor(ColorUtilities.getActiveColor(app, nightMode))
		SingleSelectionDialogFragment.showInstance(this, MODE_REQUEST_KEY, dialogData, items, if (airPressureMode) 1 else 0)
	}

	private fun updateModeDescription() {
		modeDescription.setText(getModeTitleId(airPressureMode))
	}

	@StringRes
	private fun getModeTitleId(airPressure: Boolean): Int =
		if (airPressure) R.string.map_settings_weather_air_pressure else R.string.vertical_speed

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putBoolean(KEY_AIR_PRESSURE_MODE, airPressureMode)
	}

	override fun applySettings() {
		super.applySettings()
		widget?.widgetState?.airPressureMode?.setModeValue(appMode, airPressureMode)
	}

	override fun getAnalyticsScreen(): String = "vertical_speed_widget_info"

	companion object {
		private const val KEY_AIR_PRESSURE_MODE = "air_pressure_mode"
		private const val MODE_REQUEST_KEY = "mode_request_key"
	}
}
