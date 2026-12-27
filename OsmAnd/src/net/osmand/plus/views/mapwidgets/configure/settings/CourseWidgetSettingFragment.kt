package net.osmand.plus.views.mapwidgets.configure.settings

import net.osmand.plus.R
import net.osmand.plus.views.mapwidgets.widgets.CourseWidget
import net.osmand.plus.views.mapwidgets.widgetstates.CourseWidgetState.CourseFormat
import net.osmand.plus.views.mapwidgets.widgetstates.CourseWidgetState.CourseReference

class CourseWidgetSettingFragment : WidgetOptionSettingFragment() {

	override fun createOptions(): List<WidgetOption<*>> {
		val state = (widgetInfo.widget as CourseWidget).widgetState
		return listOf(
			WidgetOption(R.string.shared_string_show, state.referencePref, CourseReference.entries) { it.titleId },
			WidgetOption(R.string.shared_string_format, state.formatPref, CourseFormat.entries) { it.titleId }
		)
	}
}
