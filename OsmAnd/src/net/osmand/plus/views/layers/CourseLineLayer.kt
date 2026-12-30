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
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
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
		val width = tileBox.pixWidth
		val height = tileBox.pixHeight
		val screenSize = tileBox.getDistance(0, 0, width, height)
		if (screenSize <= 0) {
			return
		}
		val dp = tileBox.density
		val metersPerPixel = screenSize / hypot(width.toDouble(), height.toDouble())
		val center = tileBox.centerLatLon
		val toCenter = FloatArray(2)
		Location.distanceBetween(start.latitude, start.longitude, center.latitude, center.longitude, toCenter)
		val alongToCenter = toCenter[0] * cos(Math.toRadians(toCenter[1] - course))
		val reach = screenSize * VIEW_REACH_FACTOR
		val from = max(MARKER_GAP_DP * dp * textScale * metersPerPixel, alongToCenter - reach)
		val to = alongToCenter + reach
		if (to <= from) {
			return
		}
		val points = projectLine(tileBox, start, course, from, to)
		if (points.size < 2) {
			return
		}
		val color = settings.applicationMode.getProfileColor(nightMode)
		val casingColor = app.getColor(if (nightMode) R.color.widgettext_shadow_night else R.color.widgettext_shadow_day)
		drawSegments(canvas, points, casingColor, (LINE_WIDTH_DP + 2 * CASING_WIDTH_DP) * dp)
		drawSegments(canvas, points, color, LINE_WIDTH_DP * dp)
		val visible = points.filter { isOnScreen(tileBox, it) }
		if (visible.isNotEmpty()) {
			drawTimeMarks(canvas, tileBox, start, course, speed, from, to, metersPerPixel, visible, color, casingColor)
		}
	}

	private fun projectLine(
		tileBox: RotatedTileBox, start: LatLon, course: Double, from: Double, to: Double
	): List<PointF> {
		val points = ArrayList<PointF>(SEGMENTS + 1)
		for (i in 0..SEGMENTS) {
			val pixel = project(tileBox, start, course, from + (to - from) * i / SEGMENTS)
			if (isNearScreen(tileBox, pixel)) {
				points.add(pixel)
			} else if (points.isNotEmpty()) {
				break
			}
		}
		return points
	}

	private fun project(tileBox: RotatedTileBox, start: LatLon, course: Double, distance: Double): PointF {
		val point = MapUtils.rhumbDestinationPoint(start, distance, course)
		return NativeUtilities.getElevatedPixelFromLatLon(mapRenderer, tileBox, point.latitude, point.longitude)
	}

	private fun isNearScreen(tileBox: RotatedTileBox, pixel: PointF): Boolean {
		val width = tileBox.pixWidth.toFloat()
		val height = tileBox.pixHeight.toFloat()
		return pixel.x in -width..2 * width && pixel.y in -height..2 * height
	}

	private fun isOnScreen(tileBox: RotatedTileBox, pixel: PointF): Boolean =
		pixel.x in 0f..tileBox.pixWidth.toFloat() && pixel.y in 0f..tileBox.pixHeight.toFloat()

	private fun distance(a: PointF, b: PointF): Float = hypot(b.x - a.x, b.y - a.y)

	private fun drawSegments(canvas: Canvas, points: List<PointF>, color: Int, strokeWidth: Float) {
		linePaint.color = color
		linePaint.strokeWidth = strokeWidth
		for (i in 1 until points.size) {
			canvas.drawLine(points[i - 1].x, points[i - 1].y, points[i].x, points[i].y, linePaint)
		}
	}

	private fun drawTimeMarks(
		canvas: Canvas, tileBox: RotatedTileBox, start: LatLon, course: Double, speed: Double,
		from: Double, to: Double, metersPerPixel: Double, visibleLine: List<PointF>, color: Int, casingColor: Int
	) {
		val dp = tileBox.density
		val minSpacing = MIN_MARK_SPACING_DP * dp * textScale
		textPaint.textSize = TEXT_SIZE_DP * dp * textScale
		for (stepMinutes in MARK_STEPS_MIN) {
			val step = stepMinutes * 60 * speed
			if (step < minSpacing * metersPerPixel) {
				continue
			}
			val minReach = distance(visibleLine.first(), visibleLine.last()) * MIN_MARKS_REACH
			val marks = findTimeMarks(tileBox, start, course, step, from, to, minSpacing, visibleLine.first(), minReach)
			if (marks.isNotEmpty() && marks.size <= MAX_MARKS) {
				for ((index, pixel) in marks) {
					val before = project(tileBox, start, course, index * step - step * TANGENT_STEP)
					val dx = pixel.x - before.x
					val dy = pixel.y - before.y
					val length = hypot(dx, dy)
					if (length > 0) {
						drawTimeMark(canvas, pixel, -dy / length, dx / length, index * stepMinutes, dp, color, casingColor)
					}
				}
				return
			}
		}
	}

	private fun findTimeMarks(
		tileBox: RotatedTileBox, start: LatLon, course: Double, step: Double,
		from: Double, to: Double, minSpacing: Float, lineStart: PointF, minReach: Float
	): List<Pair<Int, PointF>> {
		val marks = ArrayList<Pair<Int, PointF>>()
		var index = max(1, ceil(from / step).toInt())
		while (index * step <= to && marks.size <= MAX_MARKS) {
			val pixel = project(tileBox, start, course, index * step)
			val visible = isOnScreen(tileBox, pixel)
			val last = marks.lastOrNull()?.second
			if (!visible && last != null) {
				break
			}
			if (last != null && distance(last, pixel) < minSpacing) {
				return if (distance(lineStart, last) >= minReach) marks else emptyList()
			}
			if (visible) {
				marks.add(index to pixel)
			}
			index++
		}
		return marks
	}

	private fun drawTimeMark(
		canvas: Canvas, pixel: PointF, normalX: Float, normalY: Float, minutes: Int,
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
		val x = anchorX - textWidth * (1 - normalX * side) / 2
		val y = anchorY + normalY * side * textPaint.textSize / 2 - (textPaint.ascent() + textPaint.descent()) / 2
		textPaint.style = Paint.Style.STROKE
		textPaint.strokeWidth = TEXT_CASING_DP * dp
		textPaint.color = casingColor
		canvas.drawText(text, x, y, textPaint)
		textPaint.style = Paint.Style.FILL
		textPaint.color = color
		canvas.drawText(text, x, y, textPaint)
	}

	companion object {
		private const val MIN_SPEED_MPS = 0.5f
		private const val SMOOTHING_SEC = 3.0
		private const val MAX_FIX_GAP_SEC = 10.0

		private const val SEGMENTS = 48
		private const val VIEW_REACH_FACTOR = 3.0
		private const val MARKER_GAP_DP = 24f
		private const val LINE_WIDTH_DP = 2.5f
		private const val CASING_WIDTH_DP = 1f

		private val MARK_STEPS_MIN = intArrayOf(1, 2, 5, 10, 20, 30, 60)
		private const val MIN_MARK_SPACING_DP = 40f
		private const val MAX_MARKS = 5
		private const val MIN_MARKS_REACH = 0.5f
		private const val MARK_HALF_LENGTH_DP = 6f
		private const val TANGENT_STEP = 0.05
		private const val TEXT_SIZE_DP = 13f
		private const val TEXT_GAP_DP = 4f
		private const val TEXT_CASING_DP = 3f
	}
}
