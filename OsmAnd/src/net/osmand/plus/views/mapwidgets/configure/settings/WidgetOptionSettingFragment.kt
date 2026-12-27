package net.osmand.plus.views.mapwidgets.configure.settings

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.StringRes
import net.osmand.plus.R
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.widgets.alert.AlertDialogData
import net.osmand.plus.widgets.alert.SingleSelectionDialogFragment

abstract class WidgetOptionSettingFragment<T : Enum<T>> : BaseSimpleWidgetInfoFragment() {

	private var pref: OsmandPreference<T>? = null
	private var selectedIndex = 0

	@get:StringRes
	protected abstract val optionTitleId: Int
	protected abstract val options: List<T>

	protected abstract fun findPref(): OsmandPreference<T>?

	@StringRes
	protected abstract fun getOptionTitleId(option: T): Int

	override fun initParams(bundle: Bundle) {
		super.initParams(bundle)
		pref = if (widgetInfo != null) findPref() else null
		val current = pref?.getModeValue(appMode)?.ordinal ?: 0
		selectedIndex = bundle.getInt(SELECTED_OPTION_KEY, current)
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putInt(SELECTED_OPTION_KEY, selectedIndex)
	}

	override fun applySettings() {
		super.applySettings()
		pref?.setModeValue(appMode, options[selectedIndex])
	}

	override fun setupMainContent(container: ViewGroup) {
		inflate(R.layout.fragment_widget_settings_option, container)

		val optionContainer = container.findViewById<View>(R.id.option_container)
		optionContainer.setOnClickListener { showSelectionDialog() }
		optionContainer.background = pressedStateDrawable
		container.findViewById<TextView>(R.id.option_title).setText(optionTitleId)

		val selectedOption = container.findViewById<TextView>(R.id.selected_option)
		selectedOption.setText(getOptionTitleId(options[selectedIndex]))
		SingleSelectionDialogFragment.setResultListener(this, SELECT_OPTION_REQUEST_KEY) { index ->
			selectedIndex = index
			selectedOption.setText(getOptionTitleId(options[index]))
		}
	}

	private fun showSelectionDialog() {
		val items = options.map { getString(getOptionTitleId(it)) as CharSequence }.toTypedArray()
		val dialogData = AlertDialogData(requireContext(), nightMode)
			.setTitle(optionTitleId)
			.setControlsColor(ColorUtilities.getActiveColor(app, nightMode))
		SingleSelectionDialogFragment.showInstance(this, SELECT_OPTION_REQUEST_KEY, dialogData, items, selectedIndex)
	}

	companion object {
		private const val SELECTED_OPTION_KEY = "selected_option"
		private const val SELECT_OPTION_REQUEST_KEY = "select_option_request_key"
	}
}
