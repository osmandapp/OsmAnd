package net.osmand.plus.charts

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.components.YAxis
import com.github.mikephil.charting.data.LineDataSet
import com.github.mikephil.charting.utils.MPPointD
import com.github.mikephil.charting.utils.Transformer
import kotlin.math.max
import kotlin.math.min

/** A stretch of the chart between [start] and [end] on the X axis drawn in one [color]. */
class ChartColorRun(val start: Float, val end: Float, val color: Int)

/**
 * Colors a line of the chart and the area under it by runs of values.
 *
 * The chart library skips the segments of a line of several colors on a distance axis (it checks the bounds
 * with values instead of pixels), so the colors go to the paint of the line as a gradient with hard stops.
 * The fill drawable is drawn just before the line in the same pass, which is where the gradient is set.
 */
class ChartLineColors(
	private val chart: LineChart,
	private val axis: YAxis.AxisDependency,
	private val runs: List<ChartColorRun>
) : Drawable() {

	private val fill = ChartFillColors(chart, axis, runs.map { run ->
		ChartColorRun(run.start, run.end, ColorUtils.setAlphaComponent(run.color, min(Color.alpha(run.color), FILL_ALPHA)))
	})

	override fun draw(canvas: Canvas) {
		fill.bounds = bounds
		fill.draw(canvas)
		if (runs.isEmpty()) {
			return
		}
		val transformer = chart.getTransformer(axis)
		val left = pixelX(transformer, runs.first().start)
		val right = max(pixelX(transformer, runs.last().end), left + 1f)
		val width = right - left
		val colors = IntArray(runs.size * 2)
		val positions = FloatArray(runs.size * 2)
		for ((i, run) in runs.withIndex()) {
			colors[i * 2] = run.color
			colors[i * 2 + 1] = run.color
			positions[i * 2] = ((pixelX(transformer, run.start) - left) / width).coerceIn(0f, 1f)
			positions[i * 2 + 1] = ((pixelX(transformer, run.end) - left) / width).coerceIn(0f, 1f)
		}
		chart.renderer?.paintRender?.shader = LinearGradient(left, 0f, right, 0f, colors, positions, Shader.TileMode.CLAMP)
	}

	override fun setAlpha(alpha: Int) {
	}

	override fun setColorFilter(colorFilter: ColorFilter?) {
	}

	@Deprecated("Deprecated in Java")
	override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

	companion object {
		const val LINE_WIDTH = 2.5f
		private const val FILL_ALPHA = 150

		/** Colors the line of [dataSet] by [runs]; [ChartLineColors.clear] gives it back its own color. */
		fun apply(chart: LineChart, dataSet: LineDataSet, runs: List<ChartColorRun>) {
			dataSet.lineWidth = LINE_WIDTH
			dataSet.setDrawFilled(true)
			dataSet.fillDrawable = ChartLineColors(chart, dataSet.axisDependency, runs)
		}

		fun clear(chart: LineChart, dataSet: LineDataSet, lineWidth: Float) {
			if (dataSet.fillDrawable is ChartLineColors) {
				dataSet.fillDrawable = null
				dataSet.lineWidth = lineWidth
			}
			chart.renderer?.paintRender?.shader = null
		}
	}
}

/** Paints vertical bands of [runs] under a line of the chart; the chart clips it to the area under the line. */
class ChartFillColors(
	private val chart: LineChart,
	private val axis: YAxis.AxisDependency,
	private val runs: List<ChartColorRun>
) : Drawable() {

	private val paint = Paint().apply { style = Paint.Style.FILL }

	override fun draw(canvas: Canvas) {
		val transformer = chart.getTransformer(axis)
		val area = bounds
		for (run in runs) {
			val left = max(pixelX(transformer, run.start), area.left.toFloat())
			val right = min(pixelX(transformer, run.end), area.right.toFloat())
			if (right <= left) {
				continue
			}
			paint.color = run.color
			canvas.drawRect(left, area.top.toFloat(), right, area.bottom.toFloat(), paint)
		}
	}

	override fun setAlpha(alpha: Int) {
	}

	override fun setColorFilter(colorFilter: ColorFilter?) {
	}

	@Deprecated("Deprecated in Java")
	override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

private fun pixelX(transformer: Transformer, x: Float): Float {
	val point = transformer.getPixelForValues(x, 0f)
	val result = point.x.toFloat()
	MPPointD.recycleInstance(point)
	return result
}
