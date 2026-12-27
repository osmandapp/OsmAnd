package net.osmand.plus.views.mapwidgets.widgets

import android.hardware.GeomagneticField
import android.view.View
import net.osmand.Location
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings
import net.osmand.plus.views.mapwidgets.WidgetType
import net.osmand.plus.views.mapwidgets.WidgetsPanel
import net.osmand.plus.views.mapwidgets.widgetstates.CourseWidgetState
import net.osmand.plus.views.mapwidgets.widgetstates.CourseWidgetState.CourseFormat
import net.osmand.plus.views.mapwidgets.widgetstates.CourseWidgetState.CourseReference

class CourseWidget(
	mapActivity: MapActivity,
	private val courseState: CourseWidgetState,
	customId: String?,
	panel: WidgetsPanel?
) : SimpleWidget(mapActivity, WidgetType.COURSE, customId, panel) {

	private var cachedText: String? = null

	override fun getWidgetState(): CourseWidgetState = courseState

	override fun setupView(view: View) {
		super.setupView(view)
		setIcons(WidgetType.COURSE)
		setText(NO_VALUE, null)
	}

	override fun updateSimpleWidgetInfo(drawSettings: DrawSettings?) {
		val text = getCourseText()
		if (isUpdateNeeded || text != cachedText) {
			cachedText = text
			setText(text, null)
		}
	}

	private fun getCourseText(): String {
		val location = app.locationProvider.lastKnownLocation
		if (location == null || !location.hasBearing() || !app.locationProvider.isMoving) {
			return NO_VALUE
		}
		val magnetic = courseState.reference == CourseReference.MAGNETIC_NORTH
		val course = (if (magnetic) location.bearing - getDeclination(location) else location.bearing).toDouble()
		return when (courseState.format) {
			CourseFormat.DEGREES -> OsmAndFormatter.getFormattedCompassAzimuth(course, app) + if (magnetic) " M" else ""
			CourseFormat.CARDINAL_DIRECTIONS -> OsmAndFormatter.getLocalizedCompassPoint(app, course)
		}
	}

	private fun getDeclination(location: Location): Float =
		GeomagneticField(location.latitude.toFloat(), location.longitude.toFloat(), location.altitude.toFloat(),
			System.currentTimeMillis()).declination

	override fun isAngularUnitsDepended(): Boolean = true
}
