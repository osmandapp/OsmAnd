package net.osmand.plus.charts

import android.graphics.Canvas
import android.graphics.drawable.Drawable
import com.github.mikephil.charting.charts.ElevationChart
import com.github.mikephil.charting.components.YAxis.AxisDependency
import com.github.mikephil.charting.renderer.XAxisRenderer
import com.github.mikephil.charting.utils.Utils
import kotlin.math.roundToInt

class IntermediatePointsXAxisRenderer(
	chart: ElevationChart,
	private val icon: Drawable,
	private val positions: List<Float>
) : XAxisRenderer(chart.viewPortHandler, chart.xAxis, chart.getTransformer(AxisDependency.LEFT)) {

	private val iconSize = Utils.convertDpToPixel(ICON_SIZE_DP)
	private val point = FloatArray(2)

	override fun renderAxisLabels(canvas: Canvas) {
		super.renderAxisLabels(canvas)

		val bottom = mViewPortHandler.contentBottom() + iconSize * (1 - POLE_BOTTOM)
		for (position in positions) {
			point[0] = position
			point[1] = 0f
			mTrans.pointValuesToPixel(point)
			if (mViewPortHandler.isInBoundsX(point[0])) {
				val left = point[0] - iconSize * POLE_CENTER
				icon.setBounds(
					left.roundToInt(), (bottom - iconSize).roundToInt(),
					(left + iconSize).roundToInt(), bottom.roundToInt()
				)
				icon.draw(canvas)
			}
		}
	}

	companion object {
		private const val ICON_SIZE_DP = 18f
		private const val POLE_CENTER = 5f / 24f
		private const val POLE_BOTTOM = 22f / 24f
	}
}
