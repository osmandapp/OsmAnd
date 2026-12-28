package net.osmand.plus.views.mapwidgets.configure.settings

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.StringRes
import net.osmand.plus.R
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.views.mapwidgets.WidgetType
import net.osmand.plus.views.mapwidgets.widgets.BarometerWidget
import net.osmand.plus.widgets.alert.AlertDialogData
import net.osmand.plus.widgets.alert.SingleSelectionDialogFragment

class BarometerWidgetInfoFragment : BaseSimpleWidgetInfoFragment() {

	private var widget: BarometerWidget? = null
	private var verticalSpeedMode = false
	private lateinit var modeDescription: TextView

	override fun getWidget(): WidgetType = WidgetType.BAROMETER

	override fun initParams(bundle: Bundle) {
		super.initParams(bundle)
		val barometerWidget = widgetInfo?.widget as? BarometerWidget
		if (barometerWidget == null) {
			dismiss()
			return
		}
		widget = barometerWidget
		val savedMode = barometerWidget.widgetState.verticalSpeedMode.getModeValue(appMode)
		verticalSpeedMode = bundle.getBoolean(KEY_VERTICAL_SPEED_MODE, savedMode)
	}

	override fun setupMainContent(container: ViewGroup) {
		inflate(R.layout.fragment_widget_settings_glide_target, container)

		val modeButton = container.findViewById<View>(R.id.mode_container)
		modeButton.setOnClickListener { showModeDialog() }
		modeButton.background = pressedStateDrawable
		modeDescription = container.findViewById(R.id.mode_description)
		updateModeDescription()
		SingleSelectionDialogFragment.setResultListener(this, MODE_REQUEST_KEY) { index ->
			verticalSpeedMode = index == 1
			updateModeDescription()
		}
	}

	private fun showModeDialog() {
		val items = arrayOf<CharSequence>(getString(getModeTitleId(false)), getString(getModeTitleId(true)))
		val dialogData = AlertDialogData(modeDescription.context, nightMode)
			.setTitle(R.string.shared_string_mode)
			.setControlsColor(ColorUtilities.getActiveColor(app, nightMode))
		SingleSelectionDialogFragment.showInstance(this, MODE_REQUEST_KEY, dialogData, items, if (verticalSpeedMode) 1 else 0)
	}

	private fun updateModeDescription() {
		modeDescription.setText(getModeTitleId(verticalSpeedMode))
	}

	@StringRes
	private fun getModeTitleId(verticalSpeed: Boolean): Int =
		if (verticalSpeed) R.string.vertical_speed else R.string.map_settings_weather_air_pressure

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putBoolean(KEY_VERTICAL_SPEED_MODE, verticalSpeedMode)
	}

	override fun applySettings() {
		super.applySettings()
		widget?.widgetState?.verticalSpeedMode?.setModeValue(appMode, verticalSpeedMode)
	}

	override fun getAnalyticsScreen(): String = "barometer_widget_info"

	companion object {
		private const val KEY_VERTICAL_SPEED_MODE = "vertical_speed_mode"
		private const val MODE_REQUEST_KEY = "mode_request_key"
	}
}
