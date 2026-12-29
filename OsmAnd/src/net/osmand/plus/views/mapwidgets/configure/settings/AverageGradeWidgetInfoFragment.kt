package net.osmand.plus.views.mapwidgets.configure.settings

import android.view.ViewGroup
import android.widget.TextView
import net.osmand.plus.R
import net.osmand.plus.views.mapwidgets.WidgetType

class AverageGradeWidgetInfoFragment : AverageGlideWidgetInfoFragment() {

	override fun getWidget() = WidgetType.AVERAGE_GRADE

	override fun setupMainContent(container: ViewGroup) {
		super.setupMainContent(container)
		view.findViewById<TextView>(R.id.time_interval_description)
			.setText(R.string.average_grade_time_interval_desc)
	}

	override fun getAnalyticsScreen() = "average_grade_widget_info"
}
