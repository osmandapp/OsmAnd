package net.osmand.plus.mapcontextmenu.editors

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import androidx.annotation.ColorInt
import net.osmand.plus.utils.ColorUtilities
import net.osmand.shared.gpx.primitives.PointCircle
import kotlin.math.PI
import kotlin.math.min

class PointCircleDrawable(
	private val circle: PointCircle,
	@param:ColorInt private val color: Int,
	private val density: Float,
	@param:ColorInt private val selectionColor: Int? = null
) : Drawable() {

	private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

	override fun draw(canvas: Canvas) {
		val x = bounds.exactCenterX()
		val y = bounds.exactCenterY()
		val half = min(bounds.width(), bounds.height()) / 2f
		val stroke = LINE_WIDTH_DP * density
		val radius = if (half > RING_MIN_SIZE_DP * density) half * 0.68f else half - stroke

		if (circle.filled) {
			paint.style = Paint.Style.FILL
			paint.color = ColorUtilities.getColorWithAlpha(color, FILL_ALPHA)
			canvas.drawCircle(x, y, radius, paint)
		}
		paint.style = Paint.Style.FILL
		paint.color = color
		canvas.drawCircle(x, y, stroke * 1.4f, paint)

		paint.style = Paint.Style.STROKE
		paint.strokeWidth = stroke
		if (circle.isDashed()) {
			val step = (2 * PI * radius / DASHES).toFloat()
			paint.pathEffect = DashPathEffect(floatArrayOf(step * 0.6f, step * 0.4f), 0f)
		}
		canvas.drawCircle(x, y, radius, paint)
		paint.pathEffect = null

		if (selectionColor != null) {
			paint.color = selectionColor
			canvas.drawCircle(x, y, half - stroke / 2, paint)
		}
	}

	override fun setAlpha(alpha: Int) {}

	override fun setColorFilter(colorFilter: ColorFilter?) {}

	@Deprecated("Deprecated in Java")
	override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

	companion object {
		private const val LINE_WIDTH_DP = 2f
		private const val RING_MIN_SIZE_DP = 16f
		private const val FILL_ALPHA = 0.2f
		private const val DASHES = 10
	}
}
