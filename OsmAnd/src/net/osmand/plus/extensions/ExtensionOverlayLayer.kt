package net.osmand.plus.extensions

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import net.osmand.PlatformUtil
import net.osmand.data.RotatedTileBox
import net.osmand.plus.views.layers.base.OsmandMapLayer
import org.json.JSONObject

/**
 * Vector shapes set by an extension (`osmand.setOverlay`): polygons and lines in lat/lon.
 * Drawn on the canvas over the map, so it works with both renderers. Lives only while the extension is open.
 */
class ExtensionOverlayLayer(context: Context) : OsmandMapLayer(context) {

	private class Shape(
		val lats: DoubleArray,
		val lons: DoubleArray,
		val closed: Boolean,
		val stroke: Int,
		val fill: Int,
		val width: Float,
		val dashed: Boolean
	)

	@Volatile
	private var shapes: List<Shape> = emptyList()
	private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeJoin = Paint.Join.ROUND
	}
	private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
	private val path = Path()

	/**
	 * `{"shapes":[{"type":"polygon"|"line","points":[[lat,lon],...],"stroke":"#cc0000","fill":"#330000ff","width":3,"dashed":true}]}`
	 */
	fun setShapes(json: JSONObject) {
		val list = mutableListOf<Shape>()
		val arr = json.optJSONArray("shapes")
		if (arr != null) {
			for (i in 0 until arr.length()) {
				val o = arr.optJSONObject(i) ?: continue
				val pts = o.optJSONArray("points")
				if (pts == null || pts.length() < 2) {
					continue
				}
				val lats = DoubleArray(pts.length())
				val lons = DoubleArray(pts.length())
				for (j in 0 until pts.length()) {
					val p = pts.optJSONArray(j) ?: continue
					lats[j] = p.optDouble(0)
					lons[j] = p.optDouble(1)
				}
				list.add(Shape(
					lats, lons,
					closed = o.optString("type", "polygon") == "polygon",
					stroke = parseColor(o.optString("stroke", "#d32f2f"), Color.RED),
					fill = parseColor(o.optString("fill", "#00000000"), Color.TRANSPARENT),
					width = o.optDouble("width", 3.0).toFloat(),
					dashed = o.optBoolean("dashed", false)
				))
			}
		}
		shapes = list
	}

	private fun parseColor(color: String, def: Int): Int = try {
		Color.parseColor(color)
	} catch (e: IllegalArgumentException) {
		LOG.warn("Bad color $color")
		def
	}

	override fun onDraw(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) {
		val density = tileBox.density
		for (s in shapes) {
			path.reset()
			for (i in s.lats.indices) {
				val x = tileBox.getPixXFromLatLon(s.lats[i], s.lons[i])
				val y = tileBox.getPixYFromLatLon(s.lats[i], s.lons[i])
				if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
			}
			if (s.closed) {
				path.close()
				if (Color.alpha(s.fill) > 0) {
					fillPaint.color = s.fill
					canvas.drawPath(path, fillPaint)
				}
			}
			strokePaint.color = s.stroke
			strokePaint.strokeWidth = s.width * density
			strokePaint.pathEffect =
				if (s.dashed) DashPathEffect(floatArrayOf(8 * density, 6 * density), 0f) else null
			canvas.drawPath(path, strokePaint)
		}
	}

	override fun drawInScreenPixels(): Boolean = false

	companion object {
		private val LOG = PlatformUtil.getLog(ExtensionOverlayLayer::class.java)
	}
}
