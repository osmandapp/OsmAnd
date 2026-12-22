package net.osmand.plus.views.layers

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.text.format.DateFormat
import androidx.core.content.ContextCompat
import io.github.cosinekitty.astronomy.Aberration
import io.github.cosinekitty.astronomy.Body
import io.github.cosinekitty.astronomy.Direction
import io.github.cosinekitty.astronomy.EquatorEpoch
import io.github.cosinekitty.astronomy.Observer
import io.github.cosinekitty.astronomy.Refraction
import io.github.cosinekitty.astronomy.Time
import io.github.cosinekitty.astronomy.equator
import io.github.cosinekitty.astronomy.horizon
import io.github.cosinekitty.astronomy.searchRiseSet
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.settings.enums.RadiusRulerSunMode
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.utils.FontCache
import net.osmand.util.MapUtils
import java.util.Date
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The sun on the radius ruler: only the point where it is now, or its whole way like on SunCalc -
 * the curve from sunrise to sunset and the directions of sunrise, sunset and now. The higher the sun,
 * the closer the curve is to the center. At night the way is the one of the next day.
 */
class RulerSun(private val app: OsmandApplication) {

	/** Canvas point at the azimuth and the pixel radius from the map center, null if it is not on the map. */
	interface Projection {
		fun toPixel(radius: Float, azimuth: Double): PointF?

		/** Part of the way from the center to [point] that is on the screen, not closer than [margin] to its edge. */
		fun visiblePart(point: PointF, margin: Float): Float
	}

	private class Position(val time: Long, val azimuth: Double, val altitude: Double) {
		/** Radius of the sun on a circle of radius 1 seen from above. */
		val radius = cos(Math.toRadians(altitude.coerceAtLeast(0.0))).toFloat()
	}

	/** [way] goes from sunrise to sunset, both are null and it is empty on a polar day or night. */
	private class State(val now: Position?, val sunrise: Position?, val sunset: Position?, val way: List<Position>)

	private val sunColor = ContextCompat.getColor(app, R.color.radius_ruler_sun)
	private val nowColor = ContextCompat.getColor(app, R.color.radius_ruler_sun_now)
	private val sunsetColor = ContextCompat.getColor(app, R.color.radius_ruler_sunset)
	private val outlineColor = ContextCompat.getColor(app, R.color.radius_ruler_sun_outline)
	private val textColor = ContextCompat.getColor(app, R.color.radius_ruler_sun_text)

	private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeJoin = Paint.Join.ROUND
		strokeCap = Paint.Cap.ROUND
	}
	private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		textAlign = Paint.Align.CENTER
		typeface = FontCache.getMediumFont()
	}
	private val path = Path()

	private var state: State? = null
	private var stateCenter: LatLon? = null
	private var stateMinute = 0L

	fun draw(canvas: Canvas, mode: RadiusRulerSunMode, mapCenter: LatLon, start: PointF, radius: Float,
	         density: Float, projection: Projection) {
		val state = getState(mapCenter, System.currentTimeMillis())
		if (mode == RadiusRulerSunMode.DAY) {
			drawDay(canvas, state, start, radius, density, projection)
		} else if (state.now != null) {
			val sun = projection.toPixel(radius, state.now.azimuth) ?: return
			// beside the screen half of the sun stays visible at the edge, in the same direction
			val part = projection.visiblePart(sun, 0f)
			drawSun(canvas, PointF(start.x + (sun.x - start.x) * part, start.y + (sun.y - start.y) * part), density)
		}
	}

	private fun drawDay(canvas: Canvas, state: State, start: PointF, circleRadius: Float, density: Float,
	                    projection: Projection) {
		// the whole figure gets smaller when the circle of the ruler does not fit on the screen
		val part = (state.way + listOfNotNull(state.now))
			.mapNotNull { projection.toPixel(circleRadius * it.radius, it.azimuth) }
			.minOfOrNull { projection.visiblePart(it, FIGURE_MARGIN_DP * density) } ?: return
		val radius = circleRadius * part.coerceAtLeast(MIN_FIGURE_PART)
		val now = state.now
		if (now == null) {
			drawWay(canvas, state.way, WAY_ALPHA, radius, density, projection)
		} else {
			drawWay(canvas, state.way.filter { it.time <= now.time } + now, PASSED_WAY_ALPHA, radius, density, projection)
			drawWay(canvas, listOf(now) + state.way.filter { it.time > now.time }, WAY_ALPHA, radius, density, projection)
		}
		if (state.sunrise != null && state.sunset != null) {
			val clockwise = MapUtils.degreesDiff(state.way[1].azimuth, state.way[0].azimuth) > 0
			val labelTurn = if (clockwise) LABEL_TURN_DEGREES else -LABEL_TURN_DEGREES
			drawEvent(canvas, state.sunrise, -labelTurn, start, sunColor, radius, density, projection)
			drawEvent(canvas, state.sunset, labelTurn, start, sunsetColor, radius, density, projection)
		}
		if (now != null) {
			val sun = projection.toPixel(radius * now.radius, now.azimuth) ?: return
			drawDirection(canvas, start, sun, nowColor, density)
			drawSun(canvas, sun, density)
		}
	}

	private fun getState(center: LatLon, now: Long): State {
		val cachedCenter = stateCenter
		val cached = state
		val minute = now / 60_000L
		if (cached != null && cachedCenter != null && minute == stateMinute
			&& abs(cachedCenter.latitude - center.latitude) < CACHE_DEGREES
			&& abs(cachedCenter.longitude - center.longitude) < CACHE_DEGREES) {
			return cached
		}
		return calculateState(center, now).also {
			state = it
			stateCenter = center
			stateMinute = minute
		}
	}

	private fun calculateState(center: LatLon, now: Long): State {
		val observer = Observer(center.latitude, center.longitude, 0.0)
		val time = Time.fromMillisecondsSince1970(now)
		val position = getPosition(observer, now)
		val isUp = position.altitude > 0
		val visible = if (isUp) position else null
		val rise = searchRiseSet(Body.Sun, observer, Direction.Rise, time, if (isUp) -1.0 else 1.0)
		val set = searchRiseSet(Body.Sun, observer, Direction.Set, if (isUp) time else rise ?: time, 1.0)
		if (rise == null || set == null) {
			return State(visible, null, null, emptyList())
		}
		val from = rise.toMillisecondsSince1970()
		val to = set.toMillisecondsSince1970()
		val steps = ((to - from) / WAY_STEP_MS + 1).toInt()
		val way = (0..steps).map { getPosition(observer, from + (to - from) * it / steps) }
		return State(visible, way.first(), way.last(), way)
	}

	private fun getPosition(observer: Observer, timeMillis: Long): Position {
		val time = Time.fromMillisecondsSince1970(timeMillis)
		val sun = equator(Body.Sun, time, observer, EquatorEpoch.OfDate, Aberration.Corrected)
		val horizontal = horizon(time, observer, sun.ra, sun.dec, Refraction.Normal)
		return Position(timeMillis, horizontal.azimuth, horizontal.altitude)
	}

	private fun drawWay(canvas: Canvas, way: List<Position>, alpha: Float, radius: Float, density: Float,
	                    projection: Projection) {
		path.reset()
		var connected = false
		for (position in way) {
			val point = projection.toPixel(radius * position.radius, position.azimuth)
			if (point != null) {
				if (connected) path.lineTo(point.x, point.y) else path.moveTo(point.x, point.y)
			}
			connected = point != null
		}
		strokeTranslucentPath(canvas, sunColor, alpha, WAY_WIDTH_DP * density)
	}

	private fun drawEvent(canvas: Canvas, event: Position, labelTurn: Double, start: PointF, color: Int,
	                      radius: Float, density: Float, projection: Projection) {
		val end = projection.toPixel(radius, event.azimuth) ?: return
		drawDirection(canvas, start, end, color, density)
		val label = projection.toPixel(radius * LABEL_RADIUS_PART, event.azimuth + labelTurn) ?: return
		val text = DateFormat.getTimeFormat(app).format(Date(event.time))
		textPaint.textSize = TEXT_SIZE_DP * density
		val y = label.y - (textPaint.ascent() + textPaint.descent()) / 2
		textPaint.style = Paint.Style.STROKE
		textPaint.strokeWidth = 3 * density
		textPaint.color = outlineColor
		canvas.drawText(text, label.x, y, textPaint)
		textPaint.style = Paint.Style.FILL
		textPaint.color = textColor
		canvas.drawText(text, label.x, y, textPaint)
	}

	private fun drawDirection(canvas: Canvas, start: PointF, end: PointF, color: Int, density: Float) {
		val length = hypot(end.x - start.x, end.y - start.y)
		val gap = START_GAP_DP * density
		if (length > gap) {
			path.reset()
			path.moveTo(start.x + (end.x - start.x) * gap / length, start.y + (end.y - start.y) * gap / length)
			path.lineTo(end.x, end.y)
			strokeTranslucentPath(canvas, color, DIRECTION_ALPHA, DIRECTION_WIDTH_DP * density)
		}
	}

	private fun drawSun(canvas: Canvas, sun: PointF, density: Float) {
		path.reset()
		for (i in 0 until RAYS_COUNT) {
			val angle = 2 * Math.PI * i / RAYS_COUNT
			val dx = cos(angle).toFloat() * density
			val dy = sin(angle).toFloat() * density
			path.moveTo(sun.x + dx * RAY_START_DP, sun.y + dy * RAY_START_DP)
			path.lineTo(sun.x + dx * RAY_END_DP, sun.y + dy * RAY_END_DP)
		}
		strokePath(canvas, sunColor, RAY_WIDTH_DP * density, density)
		fillPaint.color = outlineColor
		canvas.drawCircle(sun.x, sun.y, (DISC_RADIUS_DP + OUTLINE_DP) * density, fillPaint)
		fillPaint.color = sunColor
		canvas.drawCircle(sun.x, sun.y, DISC_RADIUS_DP * density, fillPaint)
	}

	/** Without the outline, so the map stays readable under the line. */
	private fun strokeTranslucentPath(canvas: Canvas, color: Int, alpha: Float, width: Float) {
		linePaint.color = ColorUtilities.getColorWithAlpha(color, alpha)
		linePaint.strokeWidth = width
		canvas.drawPath(path, linePaint)
	}

	private fun strokePath(canvas: Canvas, color: Int, width: Float, density: Float) {
		linePaint.color = outlineColor
		linePaint.strokeWidth = width + 2 * OUTLINE_DP * density
		canvas.drawPath(path, linePaint)
		linePaint.color = color
		linePaint.strokeWidth = width
		canvas.drawPath(path, linePaint)
	}

	companion object {
		private const val CACHE_DEGREES = 0.5
		private const val WAY_STEP_MS = 15 * 60_000L
		private const val WAY_WIDTH_DP = 3f
		private const val DIRECTION_WIDTH_DP = 2.5f
		private const val DIRECTION_ALPHA = 0.5f
		private const val WAY_ALPHA = 0.6f
		private const val PASSED_WAY_ALPHA = 0.25f
		private const val FIGURE_MARGIN_DP = 20f
		private const val MIN_FIGURE_PART = 0.3f
		private const val LABEL_TURN_DEGREES = 12.0
		private const val LABEL_RADIUS_PART = 0.85f
		private const val TEXT_SIZE_DP = 13f
		private const val START_GAP_DP = 14f
		private const val DISC_RADIUS_DP = 7f
		private const val RAYS_COUNT = 8
		private const val RAY_START_DP = 10f
		private const val RAY_END_DP = 13f
		private const val RAY_WIDTH_DP = 2f
		private const val OUTLINE_DP = 1f
	}
}
