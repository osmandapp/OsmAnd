package net.osmand.plus.routepreparationmenu

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import net.osmand.Location
import net.osmand.data.LatLon
import net.osmand.data.RotatedTileBox
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.layers.base.OsmandMapLayer

class PreferredTerrainLayer(context: Context, @ColorInt private val color: Int) : OsmandMapLayer(context) {

	private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeCap = Paint.Cap.ROUND
		strokeJoin = Paint.Join.ROUND
	}
	private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val path = Path()
	private var otherRoutes: List<List<Location>> = emptyList()
	private var selectedRoute: List<Location>? = null
	var selectedPoint: LatLon? = null

	fun setRoutes(others: List<List<Location>>, selected: List<Location>?) {
		otherRoutes = others.map(::simplify)
		selectedRoute = selected?.let(::simplify)
	}

	override fun onDraw(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) {
		otherRoutes.forEach { drawRoute(canvas, tileBox, it, ColorUtils.blendARGB(color, Color.WHITE, 0.55f)) }
		selectedRoute?.let { drawRoute(canvas, tileBox, it, color) }
		selectedPoint?.let { drawPoint(canvas, tileBox, it) }
	}

	private fun drawPoint(canvas: Canvas, tileBox: RotatedTileBox, latLon: LatLon) {
		val point = NativeUtilities.getPixelFromLatLon(mapRenderer, tileBox, latLon.latitude, latLon.longitude)
		pointPaint.color = Color.WHITE
		canvas.drawCircle(point.x, point.y, AndroidUtils.dpToPxF(context, 9f), pointPaint)
		pointPaint.color = color
		canvas.drawCircle(point.x, point.y, AndroidUtils.dpToPxF(context, 6f), pointPaint)
	}

	private fun drawRoute(canvas: Canvas, tileBox: RotatedTileBox, route: List<Location>, @ColorInt lineColor: Int) {
		path.rewind()
		route.forEachIndexed { index, location ->
			val point = NativeUtilities.getPixelFromLatLon(mapRenderer, tileBox, location.latitude, location.longitude)
			if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
		}
		paint.color = Color.WHITE
		paint.strokeWidth = AndroidUtils.dpToPxF(context, 9f)
		canvas.drawPath(path, paint)
		paint.color = lineColor
		paint.strokeWidth = AndroidUtils.dpToPxF(context, 6f)
		canvas.drawPath(path, paint)
	}

	private fun simplify(route: List<Location>): List<Location> {
		val step = route.size / MAX_POINTS + 1
		return route.filterIndexed { index, _ -> index % step == 0 || index == route.lastIndex }
	}

	override fun drawInScreenPixels(): Boolean = true

	companion object {
		private const val MAX_POINTS = 600
	}
}
