package net.osmand.plus.views.mapwidgets.configure.settings

import net.osmand.plus.R
import net.osmand.plus.views.mapwidgets.widgets.CourseWidget
import net.osmand.plus.views.mapwidgets.widgetstates.CourseWidgetState.CourseReference

class CourseWidgetSettingFragment : WidgetOptionSettingFragment<CourseReference>() {

	override val optionTitleId = R.string.shared_string_show
	override val options = CourseReference.entries

	override fun findPref() = (widgetInfo.widget as? CourseWidget)?.widgetState?.referencePref

	override fun getOptionTitleId(option: CourseReference) = option.titleId
}
