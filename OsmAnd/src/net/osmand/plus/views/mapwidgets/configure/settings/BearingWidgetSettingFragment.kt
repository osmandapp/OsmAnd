package net.osmand.plus.views.mapwidgets.configure.settings

import net.osmand.plus.R
import net.osmand.plus.views.mapwidgets.widgets.BearingWidget
import net.osmand.plus.views.mapwidgets.widgetstates.BearingWidgetState.BearingTarget

class BearingWidgetSettingFragment : WidgetOptionSettingFragment() {

	override fun createOptions(): List<WidgetOption<*>> {
		val state = (widgetInfo.widget as BearingWidget).widgetState
		return listOf(WidgetOption(R.string.bearing_widget_target, state.targetPref, BearingTarget.entries) { it.titleId })
	}
}
