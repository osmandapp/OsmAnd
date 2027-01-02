package net.osmand.plus.views.layers

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import net.osmand.Location
import net.osmand.data.LatLon
import net.osmand.data.RotatedTileBox
import net.osmand.plus.R
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.util.MapUtils
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

class CourseLineLayer(
	context: Context,
	private val locationLayer: PointLocationLayer
) : OsmandMapLayer(context) {

	private val app = application
	private val settings = app.settings

	private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeCap = Paint.Cap.ROUND
	}
	private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.LEFT }

	private var lastFix: Location? = null
	private var velocityEast = 0.0
	private var velocityNorth = 0.0
	private var selectedMarks: TimeMarks? = null

	override fun drawInScreenPixels() = true

	override fun onDraw(canvas: Canvas, tileBox: RotatedTileBox, drawSettings: DrawSettings) {
		if (!settings.SHOW_COURSE_LINE.get()) {
			lastFix = null
			return
		}
		val location = app.locationProvider.lastKnownLocation
		if (location == null || !updateVelocity(location) || locationLayer.isLocationSnappedToRoad) {
			return
		}
		val speed = hypot(velocityEast, velocityNorth)
		if (speed < MIN_SPEED_MPS) {
			return
		}
		val course = Math.toDegrees(atan2(velocityEast, velocityNorth))
		val start = locationLayer.currentMarkerLocation ?: LatLon(location.latitude, location.longitude)
		drawCourse(canvas, tileBox, start, course, speed, drawSettings.isNightMode)
	}

	private fun updateVelocity(location: Location): Boolean {
		if (!location.hasBearing() || !location.hasSpeed() || location.speed < MIN_SPEED_MPS) {
			lastFix = null
			return false
		}
		val previous = lastFix
		if (previous != null && previous.time == location.time) {
			return true
		}
		val bearing = Math.toRadians(location.bearing.toDouble())
		val east = location.speed * sin(bearing)
		val north = location.speed * cos(bearing)
		val elapsed = if (previous != null) (location.time - previous.time) / 1000.0 else -1.0
		val weight = if (elapsed <= 0 || elapsed > MAX_FIX_GAP_SEC) 1.0 else 1 - exp(-elapsed / SMOOTHING_SEC)
		velocityEast += (east - velocityEast) * weight
		velocityNorth += (north - velocityNorth) * weight
		lastFix = location
		return true
	}

	private fun drawCourse(
		canvas: Canvas, tileBox: RotatedTileBox, start: LatLon,
		course: Double, speed: Double, nightMode: Boolean
	) {
		val dp = tileBox.density
		val pixelsPerMeter = tileBox.pixDensity
		if (pixelsPerMeter <= 0) {
			return
		}
		val maxLength = app.resources.getDimension(R.dimen.map_ruler_width) * MAX_LENGTH_IN_RULERS / pixelsPerMeter
		val timeMarks = selectTimeMarks(speed, maxLength)
		selectedMarks = timeMarks
		val length = timeMarks?.getLength(speed) ?: maxLength
		if (length < maxLength * MIN_LENGTH_RATIO) {
			return
		}
		val points = projectLine(tileBox, start, course, MARKER_GAP_DP * dp * textScale / pixelsPerMeter, length)
		val color = settings.applicationMode.getProfileColor(nightMode)
		val casingColor = app.getColor(if (nightMode) R.color.widgettext_shadow_night else R.color.widgettext_shadow_day)
		drawSegments(canvas, points, casingColor, (LINE_WIDTH_DP + 2 * CASING_WIDTH_DP) * dp)
		drawSegments(canvas, points, color, LINE_WIDTH_DP * dp)
		if (timeMarks != null) {
			drawTimeMarks(canvas, tileBox, start, course, speed, timeMarks, color, casingColor)
		}
	}

	private fun selectTimeMarks(speed: Double, maxLength: Double): TimeMarks? {
		val current = selectedMarks
		if (current != null) {
			val ratio = current.getLength(speed) / maxLength
			if (ratio in KEEP_MARKS_MIN_RATIO..KEEP_MARKS_MAX_RATIO) {
				return current
			}
		}
		return TIME_MARKS.lastOrNull { it.getLength(speed) <= maxLength }
	}

	private fun projectLine(
		tileBox: RotatedTileBox, start: LatLon, course: Double, from: Double, to: Double
	): List<PointF> = (0..SEGMENTS)
		.map { project(tileBox, start, course, from + (to - from) * it / SEGMENTS) }
		.filter { isNearScreen(tileBox, it) }

	private fun project(tileBox: RotatedTileBox, start: LatLon, course: Double, distance: Double): PointF {
		val point = MapUtils.rhumbDestinationPoint(start, distance, course)
		return NativeUtilities.getElevatedPixelFromLatLon(mapRenderer, tileBox, point.latitude, point.longitude)
	}

	private fun isNearScreen(tileBox: RotatedTileBox, pixel: PointF): Boolean {
		val width = tileBox.pixWidth.toFloat()
		val height = tileBox.pixHeight.toFloat()
		return pixel.x in -width..2 * width && pixel.y in -height..2 * height
	}

	private fun drawSegments(canvas: Canvas, points: List<PointF>, color: Int, strokeWidth: Float) {
		linePaint.color = color
		linePaint.strokeWidth = strokeWidth
		for (i in 1 until points.size) {
			canvas.drawLine(points[i - 1].x, points[i - 1].y, points[i].x, points[i].y, linePaint)
		}
	}

	private fun drawTimeMarks(
		canvas: Canvas, tileBox: RotatedTileBox, start: LatLon, course: Double, speed: Double,
		timeMarks: TimeMarks, color: Int, casingColor: Int
	) {
		val dp = tileBox.density
		val step = timeMarks.stepMinutes * 60 * speed
		textPaint.textSize = TEXT_SIZE_DP * dp * textScale
		for (index in 1..timeMarks.count) {
			val pixel = project(tileBox, start, course, index * step)
			val before = project(tileBox, start, course, index * step - step * TANGENT_STEP)
			val dx = pixel.x - before.x
			val dy = pixel.y - before.y
			val length = hypot(dx, dy)
			if (length > 0 && isNearScreen(tileBox, pixel)) {
				drawTimeMark(canvas, tileBox, pixel, -dy / length, dx / length, index * timeMarks.stepMinutes, dp, color, casingColor)
			}
		}
	}

	private fun drawTimeMark(
		canvas: Canvas, tileBox: RotatedTileBox, pixel: PointF, normalX: Float, normalY: Float, minutes: Int,
		dp: Float, color: Int, casingColor: Int
	) {
		val half = MARK_HALF_LENGTH_DP * dp
		val points = listOf(
			PointF(pixel.x - normalX * half, pixel.y - normalY * half),
			PointF(pixel.x + normalX * half, pixel.y + normalY * half)
		)
		drawSegments(canvas, points, casingColor, (LINE_WIDTH_DP + 2 * CASING_WIDTH_DP) * dp)
		drawSegments(canvas, points, color, LINE_WIDTH_DP * dp)

		val text = app.getString(
			R.string.ltr_or_rtl_combine_via_space, minutes.toString(), app.getString(R.string.shared_string_minute_lowercase)
		)
		val side = if (normalX < 0) -1 else 1
		val textWidth = textPaint.measureText(text)
		val offset = half + TEXT_GAP_DP * dp
		val anchorX = pixel.x + normalX * side * offset
		val anchorY = pixel.y + normalY * side * offset
		var x = anchorX - textWidth * (1 - normalX * side) / 2
		if (pixel.x in 0f..tileBox.pixWidth.toFloat()) {
			x = x.coerceAtMost(tileBox.pixWidth - textWidth - TEXT_GAP_DP * dp).coerceAtLeast(TEXT_GAP_DP * dp)
		}
		val y = anchorY + normalY * side * textPaint.textSize / 2 - (textPaint.ascent() + textPaint.descent()) / 2
		textPaint.style = Paint.Style.STROKE
		textPaint.strokeWidth = TEXT_CASING_DP * dp
		textPaint.color = casingColor
		canvas.drawText(text, x, y, textPaint)
		textPaint.style = Paint.Style.FILL
		textPaint.color = color
		canvas.drawText(text, x, y, textPaint)
	}

	private data class TimeMarks(val stepMinutes: Int, val count: Int) {
		fun getLength(speed: Double): Double = stepMinutes * count * 60 * speed
	}

	companion object {
		private const val MIN_SPEED_MPS = 0.5f
		private const val SMOOTHING_SEC = 3.0
		private const val MAX_FIX_GAP_SEC = 10.0

		private const val SEGMENTS = 12
		private const val MAX_LENGTH_IN_RULERS = 1.75
		private const val MIN_LENGTH_RATIO = 0.45
		private const val KEEP_MARKS_MIN_RATIO = 0.57
		private const val KEEP_MARKS_MAX_RATIO = 1.1
		private const val MARKER_GAP_DP = 24f
		private const val LINE_WIDTH_DP = 2.5f
		private const val CASING_WIDTH_DP = 1f

		private val TIME_MARKS = listOf(
			TimeMarks(1, 1), TimeMarks(1, 2), TimeMarks(1, 3), TimeMarks(2, 2), TimeMarks(2, 3),
			TimeMarks(5, 2), TimeMarks(5, 3), TimeMarks(10, 2), TimeMarks(10, 3), TimeMarks(20, 2),
			TimeMarks(20, 3), TimeMarks(30, 3), TimeMarks(60, 2), TimeMarks(60, 3)
		)
		private const val MARK_HALF_LENGTH_DP = 6f
		private const val TANGENT_STEP = 0.05
		private const val TEXT_SIZE_DP = 13f
		private const val TEXT_GAP_DP = 4f
		private const val TEXT_CASING_DP = 3f
	}
}
