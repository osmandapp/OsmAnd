package net.osmand.plus.views.mapwidgets.widgets

import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.utils.FormattedValue
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.views.mapwidgets.WidgetType
import net.osmand.plus.views.mapwidgets.WidgetsPanel
import net.osmand.plus.views.mapwidgets.widgetstates.GlideAverageWidgetState
import kotlin.math.roundToInt

class AverageGradeWidget(
	mapActivity: MapActivity,
	widgetState: GlideAverageWidgetState,
	customId: String?,
	widgetsPanel: WidgetsPanel?
) : GlideAverageWidget(
	mapActivity, widgetState, WidgetType.AVERAGE_GRADE, INTERVAL_PREF_ID, DEFAULT_INTERVAL_MILLIS,
	customId, widgetsPanel
) {

	override fun getRatio(measuredInterval: Long): FormattedValue? {
		val grade = averageGlideComputer.getAverageGrade(measuredInterval) ?: return null
		val rounded = (grade * 1000).roundToInt() / 10f
		val formatted = OsmAndFormatter.formatValue(rounded, "%", true, 1, app)
		return if (rounded > 0) FormattedValue(rounded, "+" + formatted.value, formatted.unit) else formatted
	}

	override fun getVerticalSpeed(measuredInterval: Long): FormattedValue? {
		val metersPerSecond = averageGlideComputer.getAverageVerticalSpeed(measuredInterval) ?: return null
		val imperial = settings.SPEED_SYSTEM.get().imperial
		val perHour = metersPerSecond * SECONDS_IN_HOUR * (if (imperial) OsmAndFormatter.FEET_IN_ONE_METER.toDouble() else 1.0)
		val rounded = (perHour / ROUNDING_STEP).roundToInt() * ROUNDING_STEP
		val unit = getString(
			R.string.ltr_or_rtl_combine_via_slash,
			getString(if (imperial) R.string.foot else R.string.m), getString(R.string.int_hour)
		)
		return OsmAndFormatter.formatValue(rounded.toFloat(), unit, false, 0, app)
	}

	companion object {
		private const val INTERVAL_PREF_ID = "average_grade_measured_interval_millis"
		private const val DEFAULT_INTERVAL_MILLIS = 60_000L
		private const val SECONDS_IN_HOUR = 3600
		private const val ROUNDING_STEP = 10
	}
}
