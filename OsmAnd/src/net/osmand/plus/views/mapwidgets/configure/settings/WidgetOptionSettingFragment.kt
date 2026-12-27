package net.osmand.plus.views.mapwidgets.configure.settings

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import net.osmand.plus.R
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.widgets.alert.AlertDialogData
import net.osmand.plus.widgets.alert.SingleSelectionDialogFragment

abstract class WidgetOptionSettingFragment : BaseSimpleWidgetInfoFragment() {

	private var options: List<WidgetOption<*>> = emptyList()

	protected abstract fun createOptions(): List<WidgetOption<*>>

	override fun initParams(bundle: Bundle) {
		super.initParams(bundle)
		options = if (widgetInfo != null) createOptions() else emptyList()
		options.forEach { it.load(appMode) }
		bundle.getIntArray(SELECTED_OPTIONS_KEY)?.forEachIndexed { i, index -> options.getOrNull(i)?.selectedIndex = index }
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putIntArray(SELECTED_OPTIONS_KEY, options.map { it.selectedIndex }.toIntArray())
	}

	override fun applySettings() {
		super.applySettings()
		options.forEach { it.save(appMode) }
	}

	override fun setupMainContent(container: ViewGroup) {
		options.forEachIndexed { i, option -> addOptionRow(container, option, SELECT_OPTION_REQUEST_KEY + i) }
	}

	private fun addOptionRow(container: ViewGroup, option: WidgetOption<*>, requestKey: String) {
		val row = inflate(R.layout.fragment_widget_settings_option, container, false)
		container.addView(row)

		val titles = option.getValueTitles(app)
		val selectedOption = row.findViewById<TextView>(R.id.selected_option)
		selectedOption.text = titles[option.selectedIndex]
		row.findViewById<TextView>(R.id.option_title).setText(option.titleId)

		val optionContainer = row.findViewById<View>(R.id.option_container)
		optionContainer.background = pressedStateDrawable
		optionContainer.setOnClickListener {
			val dialogData = AlertDialogData(requireContext(), nightMode)
				.setTitle(option.titleId)
				.setControlsColor(ColorUtilities.getActiveColor(app, nightMode))
			SingleSelectionDialogFragment.showInstance(this, requestKey, dialogData, titles, option.selectedIndex)
		}
		SingleSelectionDialogFragment.setResultListener(this, requestKey) { index ->
			option.selectedIndex = index
			selectedOption.text = titles[index]
		}
	}

	companion object {
		private const val SELECTED_OPTIONS_KEY = "selected_options"
		private const val SELECT_OPTION_REQUEST_KEY = "select_option_request_key"
	}
}
