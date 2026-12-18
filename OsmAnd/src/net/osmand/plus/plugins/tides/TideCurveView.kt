package net.osmand.plus.plugins.tides

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import androidx.core.graphics.ColorUtils
import net.osmand.plus.utils.ColorUtilities

/** Tide curve over one day with the current moment and the high and low waters marked. */
class TideCurveView(
	context: Context,
	private val nightMode: Boolean,
	private val dayStartMillis: Long,
	private val heights: DoubleArray,
	private val extremes: List<TideExtreme>,
	private val nowMillis: Long
) : View(context) {

	private val scale = context.resources.displayMetrics.density
	private val format = TideFormat(context)
	private val activeColor = ColorUtilities.getActiveColor(context, nightMode)
	private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeWidth = 2f * scale
		color = activeColor
	}
	private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.FILL
		color = ColorUtils.setAlphaComponent(activeColor, 50)
	}
	private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		color = ColorUtilities.getDividerColor(context, nightMode)
		strokeWidth = scale
	}
	private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		textSize = 11f * scale
		color = ColorUtilities.getSecondaryTextColor(context, nightMode)
		textAlign = Paint.Align.CENTER
	}
	private val nowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		color = 0xFFE53935.toInt()
		strokeWidth = 2f * scale
	}
	private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = activeColor }

	override fun onDraw(canvas: Canvas) {
		if (heights.size < 2) {
			return
		}
		val pad = 6f * scale
		val w = width.toFloat()
		val h = height.toFloat()
		val hourBand = textPaint.textSize + 8f * scale
		val top = textPaint.textSize + 10f * scale
		val bottom = h - hourBand
		val min = heights.min()
		val max = heights.max()
		val span = (max - min).coerceAtLeast(0.1)
		fun x(fraction: Double) = (pad + fraction * (w - 2 * pad)).toFloat()
		fun y(value: Double) = (bottom - 4f * scale - (value - min) / span * (bottom - 4f * scale - top)).toFloat()
		fun clampText(text: String, px: Float): Float {
			val half = textPaint.measureText(text) / 2
			return px.coerceIn(half, w - half)
		}

		val line = Path()
		for (i in heights.indices) {
			val px = x(i.toDouble() / (heights.size - 1))
			val py = y(heights[i])
			if (i == 0) line.moveTo(px, py) else line.lineTo(px, py)
		}
		val area = Path(line)
		area.lineTo(x(1.0), bottom)
		area.lineTo(x(0.0), bottom)
		area.close()
		canvas.drawPath(area, fillPaint)
		canvas.drawPath(line, linePaint)
		canvas.drawLine(x(0.0), bottom, x(1.0), bottom, axisPaint)
		// hour ticks live in their own band below the axis, extreme times stay inside the chart
		for (hour in 0..24 step 6) {
			val px = x(hour / 24.0)
			canvas.drawLine(px, bottom, px, bottom + 3f * scale, axisPaint)
			val text = String.format("%02d", hour % 24)
			canvas.drawText(text, clampText(text, px), h - 3f * scale, textPaint)
		}
		val nowFraction = (nowMillis - dayStartMillis) / DAY_MILLIS
		if (nowFraction in 0.0..1.0) {
			val px = x(nowFraction)
			canvas.drawLine(px, top, px, bottom, nowPaint)
		}
		for (e in extremes) {
			val fraction = (e.timeMillis - dayStartMillis) / DAY_MILLIS
			if (fraction < 0 || fraction > 1) continue
			val px = x(fraction)
			val py = y(e.height)
			canvas.drawCircle(px, py, 3.5f * scale, dotPaint)
			// high water: label above the crest; low water: label above the trough, inside the filled area
			val text = format.time(e.timeMillis)
			canvas.drawText(text, clampText(text, px), py - 7f * scale, textPaint)
		}
	}

	companion object {
		const val DAY_MILLIS = 86_400_000.0
	}
}
