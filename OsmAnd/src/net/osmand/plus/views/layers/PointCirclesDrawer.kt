package net.osmand.plus.views.layers

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import androidx.annotation.ColorInt
import net.osmand.core.android.MapRendererView
import net.osmand.core.jni.PointI
import net.osmand.core.jni.PolygonBuilder
import net.osmand.core.jni.PolygonsCollection
import net.osmand.core.jni.QVectorPointI
import net.osmand.core.jni.VectorDouble
import net.osmand.core.jni.VectorLineBuilder
import net.osmand.core.jni.VectorLinesCollection
import net.osmand.core.jni.ZoomLevel
import net.osmand.data.RotatedTileBox
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.utils.NativeUtilities
import net.osmand.shared.gpx.primitives.PointCircle
import net.osmand.util.MapUtils

class PointCirclesDrawer(private val density: Float) {

	private class Circle(val lat: Double, val lon: Double, val circle: PointCircle, @ColorInt val color: Int)

	private val circles = ArrayList<Circle>()
	private var lines: VectorLinesCollection? = null
	private var polygons: PolygonsCollection? = null
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeWidth = LINE_WIDTH_DP * density
	}
	private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
	private val dashEffect = DashPathEffect(floatArrayOf(DASH_DP * density, GAP_DP * density), 0f)

	fun add(lat: Double, lon: Double, circle: PointCircle, @ColorInt color: Int) {
		if (circle.isVisible()) {
			circles.add(Circle(lat, lon, circle, color))
		}
	}

	fun clear(mapRenderer: MapRendererView?) {
		circles.clear()
		if (mapRenderer != null) {
			lines?.let { mapRenderer.removeSymbolsProvider(it) }
			polygons?.let { mapRenderer.removeSymbolsProvider(it) }
		}
		lines = null
		polygons = null
	}

	fun draw(mapRenderer: MapRendererView, baseOrder: Int) {
		if (circles.isEmpty()) {
			return
		}
		val lines = VectorLinesCollection()
		val polygons = PolygonsCollection(ZoomLevel.ZoomLevel1, ZoomLevel.ZoomLevel22)
		circles.forEachIndexed { index, circle ->
			val points = QVectorPointI()
			forEachVertex(circle) { lat, lon ->
				points.add(PointI(MapUtils.get31TileNumberX(lon), MapUtils.get31TileNumberY(lat)))
			}
			if (circle.circle.filled) {
				PolygonBuilder()
					.setBaseOrder(baseOrder + FILL_ORDER_OFFSET)
					.setIsHidden(false)
					.setPolygonId(index + 1)
					.setPoints(points)
					.setFillColor(NativeUtilities.createFColorARGB(fillColor(circle.color)))
					.buildAndAddToCollection(polygons)
			}
			val builder = VectorLineBuilder()
				.setBaseOrder(baseOrder + LINE_ORDER_OFFSET)
				.setIsHidden(false)
				.setLineId(index + 1)
				.setLineWidth((LINE_WIDTH_DP * density * 2).toDouble())
				.setPoints(points)
				.setFillColor(NativeUtilities.createFColorARGB(lineColor(circle.color)))
			if (circle.circle.isDashed()) {
				val dash = VectorDouble()
				dash.add(DASH_DP * density * DASH_SCALE)
				dash.add(GAP_DP * density * DASH_SCALE)
				builder.setLineDash(dash)
			}
			builder.buildAndAddToCollection(lines)
		}
		mapRenderer.addSymbolsProvider(polygons)
		mapRenderer.addSymbolsProvider(lines)
		this.polygons = polygons
		this.lines = lines
	}

	fun draw(canvas: Canvas, tileBox: RotatedTileBox) {
		val path = Path()
		for (circle in circles) {
			path.reset()
			var first = true
			forEachVertex(circle) { lat, lon ->
				val x = tileBox.getPixXFromLatLon(lat, lon)
				val y = tileBox.getPixYFromLatLon(lat, lon)
				if (first) path.moveTo(x, y) else path.lineTo(x, y)
				first = false
			}
			path.close()
			if (circle.circle.filled) {
				fillPaint.color = fillColor(circle.color)
				canvas.drawPath(path, fillPaint)
			}
			paint.color = lineColor(circle.color)
			paint.pathEffect = if (circle.circle.isDashed()) dashEffect else null
			canvas.drawPath(path, paint)
		}
	}

	private inline fun forEachVertex(circle: Circle, action: (Double, Double) -> Unit) {
		for (i in 0..VERTICES) {
			val bearing = 360.0 * (i % VERTICES) / VERTICES
			val point = MapUtils.greatCircleDestinationPoint(circle.lat, circle.lon, circle.circle.radius, bearing)
			action(point.latitude, point.longitude)
		}
	}

	@ColorInt
	private fun lineColor(@ColorInt color: Int) = ColorUtilities.getColorWithAlpha(color, LINE_ALPHA)

	@ColorInt
	private fun fillColor(@ColorInt color: Int) = ColorUtilities.getColorWithAlpha(color, FILL_ALPHA)

	companion object {
		private const val VERTICES = 90
		private const val LINE_WIDTH_DP = 2f
		private const val DASH_DP = 8f
		private const val GAP_DP = 5f
		private const val DASH_SCALE = 2.0 // the native line pattern is in half pixels, as its width
		private const val LINE_ALPHA = 0.9f
		private const val FILL_ALPHA = 0.12f
		private const val LINE_ORDER_OFFSET = 1000
		private const val FILL_ORDER_OFFSET = 1001
	}
}
