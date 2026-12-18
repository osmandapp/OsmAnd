package net.osmand.plus.plugins.tides

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Tide clock for the widget: the hand points up at high water and down at low water.
 * Drawn in a 24x24 box like the vector widget icons, without an outline so the clock fills the icon.
 */
class TideClockDrawable(private val angle: Float, night: Boolean, private val sizePx: Int) : Drawable() {

	private val face = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (night) 0xFF2B3A55.toInt() else 0xFFD6E6FF.toInt() }
	private val water = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1D73FA.toInt() }
	private val hand = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		color = if (night) 0xFFFFFFFF.toInt() else 0xFF2D2C52.toInt()
		style = Paint.Style.STROKE
		strokeCap = Paint.Cap.ROUND
	}
	private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hand.color }

	override fun draw(canvas: Canvas) {
		val b = bounds
		val s = min(b.width(), b.height()) / 24f
		canvas.save()
		canvas.translate(b.left + (b.width() - 24 * s) / 2, b.top + (b.height() - 24 * s) / 2)
		canvas.scale(s, s)
		canvas.drawCircle(12f, 12f, 11.5f, face)
		canvas.save()
		canvas.clipPath(Path().apply { addCircle(12f, 12f, 11.5f, Path.Direction.CW) })
		canvas.drawPath(Path().apply {
			moveTo(0f, 14f)
			cubicTo(4f, 12.4f, 8f, 12.4f, 12f, 14f)
			cubicTo(16f, 15.6f, 20f, 15.6f, 24f, 14f)
			lineTo(24f, 24f)
			lineTo(0f, 24f)
			close()
		}, water)
		canvas.restore()
		canvas.drawCircle(12f, 3.2f, 1.4f, dot)
		val rad = Math.toRadians(angle.toDouble())
		hand.strokeWidth = 3f
		canvas.drawLine(12f, 12f, (12 + 8.2 * sin(rad)).toFloat(), (12 - 8.2 * cos(rad)).toFloat(), hand)
		canvas.drawCircle(12f, 12f, 2.4f, dot)
		canvas.restore()
	}

	override fun getIntrinsicWidth() = sizePx

	override fun getIntrinsicHeight() = sizePx

	override fun setAlpha(alpha: Int) {}

	override fun setColorFilter(colorFilter: ColorFilter?) {}

	@Deprecated("Deprecated in Java")
	override fun getOpacity() = PixelFormat.TRANSLUCENT
}
