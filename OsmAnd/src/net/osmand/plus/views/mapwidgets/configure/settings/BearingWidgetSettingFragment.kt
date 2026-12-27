package net.osmand.plus.views.mapwidgets.configure.settings

import net.osmand.plus.R
import net.osmand.plus.views.mapwidgets.widgets.BearingWidget
import net.osmand.plus.views.mapwidgets.widgetstates.BearingWidgetState.BearingTarget

class BearingWidgetSettingFragment : WidgetOptionSettingFragment<BearingTarget>() {

	override val optionTitleId = R.string.bearing_widget_target
	override val options = BearingTarget.entries

	override fun findPref() = (widgetInfo.widget as? BearingWidget)?.widgetState?.targetPref

	override fun getOptionTitleId(option: BearingTarget) = option.titleId
}
