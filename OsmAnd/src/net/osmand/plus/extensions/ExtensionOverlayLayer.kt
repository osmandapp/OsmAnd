package net.osmand.plus.extensions

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import net.osmand.PlatformUtil
import net.osmand.core.android.MapRendererView
import net.osmand.core.jni.PointI
import net.osmand.data.RotatedTileBox
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.util.MapUtils
import org.json.JSONObject
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max

/**
 * Vector shapes set by an extension (`osmand.setOverlay`): polygons and lines
 * in lat/lon, drawn on the canvas over the rendered map — the same realtime
 * pattern as the radius ruler. Printing uses the extension's own SVG output;
 * this layer is only preview.
 *
 * The terrain-following projection (`getElevatedPointFromLocation`) takes the
 * renderer state lock per call. The many geography-anchored vertices are
 * projected on a worker into a cached snapshot — `onDraw` only shifts and
 * scales the cached screen points by the current frame's pan/zoom delta —
 * while the handful of centre-following frame vertices keep the exact
 * per-frame ruler projection.
 */
class ExtensionOverlayLayer(context: Context) : OsmandMapLayer(context) {

	private class Shape(
		val lats: DoubleArray,
		val lons: DoubleArray,
		val closed: Boolean,
		val stroke: Int,
		val fill: Int,
		val width: Float,
		val dashed: Boolean,
		/** Non-NaN when the vertices are offsets from this origin lat/lon. */
		val originLat: Double,
		val originLon: Double
	)

	/** Cached screen projection of the geography-anchored shapes. */
	private class AnchoredProjection(
		val counts: IntArray,
		val xs: FloatArray,
		val ys: FloatArray,
		val centerLat: Double,
		val centerLon: Double,
		val centerPxX: Float,
		val centerPxY: Float,
		val zoom: Double,
		val density: Float,
		val version: Int
	)

	@Volatile
	private var shapes: List<Shape> = emptyList()

	@Volatile
	private var shapesVersion = 0
	private var lastLoggedVersion = -1

	private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeJoin = Paint.Join.ROUND
	}
	private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
	private val path = Path()
	// Reusable per-frame projected vertex buffers (x/y lists).
	private val projectedXs = ArrayList<Float>()
	private val projectedYs = ArrayList<Float>()

	// Background projection cache of the geography-anchored shapes.
	private val anchoredLock = Any()
	private var anchoredProjection: AnchoredProjection? = null
	private var anchoredComputing = false
	private val projectionExecutor = Executors.newSingleThreadExecutor { r ->
		Thread(r, "ext-overlay-projection")
	}

	/**
	 * `{"shapes":[{"type":"polygon"|"line","points":[[lat,lon],...],
	 * "stroke":"#cc0000","fill":"#330000ff","width":3,"dashed":true,
	 * "origin":{"lat":..,"lon":..}}]`
	 *
	 * A shape with a per-shape `origin` carries degree offsets from it and is
	 * re-centred on the live map centre every frame (the preview frame); plain
	 * lat/lon shapes stay anchored to geography.
	 */
	fun setShapes(json: JSONObject) {
		LOG.info("setShapes: version=" + (shapesVersion + 1))
		val list = mutableListOf<Shape>()
		val arr = json.optJSONArray("shapes")
		if (arr != null) {
			for (i in 0 until arr.length()) {
				val o = arr.optJSONObject(i) ?: continue
				val pts = o.optJSONArray("points")
				if (pts == null || pts.length() < 2) {
					continue
				}
				val shapeOrigin = o.optJSONObject("origin")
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
					dashed = o.optBoolean("dashed", false),
					originLat = shapeOrigin?.optDouble("lat", Double.NaN) ?: Double.NaN,
					originLon = shapeOrigin?.optDouble("lon", Double.NaN) ?: Double.NaN
				))
			}
		}
		shapes = list
		shapesVersion++
	}

	private fun parseColor(color: String, def: Int): Int = try {
		Color.parseColor(color)
	} catch (e: IllegalArgumentException) {
		def
	}

	override fun onDraw(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) {
		val density = tileBox.density
		val zoom = tileBox.zoom + tileBox.zoomFloatPart
		val renderer = mapRenderer
		val location31 = PointI()
		val screenPoint = PointI()
		if (shapesVersion != lastLoggedVersion) {
			lastLoggedVersion = shapesVersion
			LOG.info("onDraw: shapes=" + shapes.size
					+ " anchored=" + shapes.count { it.originLat.isNaN() }
					+ " following=" + shapes.count { !it.originLat.isNaN() }
					+ " renderer=" + (renderer != null))
		}

		// 1) Geography-anchored shapes: the background
		//    projection is re-based onto the live frame — the cached screen
		//    points are translated by the centre's flat pan delta and
		//    rescaled around it on zoom — until the worker refreshes them.
		val anchored = shapes.filter { it.originLat.isNaN() }
		if (anchored.isNotEmpty()) {
			val proj = synchronized(anchoredLock) { anchoredProjection }
			val stale = proj == null || proj.version != shapesVersion
					|| proj.counts.size != anchored.size
					|| Math.abs(zoom - proj.zoom) > 0.02 || proj.density != density
			if (stale) {
				maybeComputeAnchored(anchored, renderer, zoom, shapesVersion)
			}
			// Draw only a projection made for exactly this shape list: a
			// cache from a previous list has a different vertex layout.
			if (proj != null && proj.version == shapesVersion && proj.counts.size == anchored.size) {
				val cx = tileBox.getPixXFromLatLon(proj.centerLat, proj.centerLon)
				val cy = tileBox.getPixYFromLatLon(proj.centerLat, proj.centerLon)
				val scale = if (Math.abs(zoom - proj.zoom) < 0.02) 1f
				else Math.pow(2.0, zoom - proj.zoom).toFloat()
				var idx = 0
				var shapeIdx = 0
				for (s in anchored) {
					// counts is indexed by shape, idx walks the vertex buffer.
					val count = proj.counts[shapeIdx]
					if (count < 2 || idx + count > proj.xs.size) {
						idx += count
						shapeIdx++
						continue
					}
					path.reset()
					for (v in 0 until count) {
						val x = cx + (proj.xs[idx + v] - proj.centerPxX) * scale
						val y = cy + (proj.ys[idx + v] - proj.centerPxY) * scale
						if (v == 0) path.moveTo(x, y) else path.lineTo(x, y)
					}
					idx += count
					shapeIdx++
					if (s.closed) {
						path.close()
					}
					strokePaint.color = s.stroke
					strokePaint.strokeWidth = s.width * density
					strokePaint.pathEffect =
						if (s.dashed) DashPathEffect(floatArrayOf(8 * density, 6 * density), 0f) else null
					canvas.drawPath(path, strokePaint)
				}
			}
		}

		// 2) Centre-following shapes (the printed frame): the ruler recipe on
		//    the fly — every edge resampled at the minimum screen step and
		//    each sample projected onto the elevated terrain, so the border
		//    and the filled polygon hug the ground instead of cutting
		//    straight through it between the few corner vertices.
		val following = shapes.filter { !it.originLat.isNaN() }
		val minStep = MIN_STEP_DP * density
		for (s in following) {
			if (s.lats.isEmpty()) continue
			// The vertices are offsets from the centre they were generated
			// for; the offset set is re-based onto the live map centre — the
			// zoom anchor — so zooming keeps the frame fixed on its ground.
			// Use the tile box's own centre (what getMapState reports to the
			// extension), not the pixel-derived geometric centre: the two
			// differ, and using the pixel one shifts the frame off the anchor.
			val shiftLat = tileBox.latitude
			val shiftLon = tileBox.longitude
			projectedXs.clear()
			projectedYs.clear()
			var prevLat = s.lats[0] + shiftLat
			var prevLon = s.lons[0] + shiftLon
			var prev = elevate(prevLat, prevLon, tileBox, renderer, location31, screenPoint)
			projectedXs.add(prev.first)
			projectedYs.add(prev.second)
			for (i in 1 until s.lats.size) {
				val lat = s.lats[i] + shiftLat
				val lon = s.lons[i] + shiftLon
				val cur = elevate(lat, lon, tileBox, renderer, location31, screenPoint)
				val dist = Math.hypot((cur.first - prev.first).toDouble(),
					(cur.second - prev.second).toDouble())
				val steps = ceil(dist / minStep).toInt().coerceIn(1, MAX_SUBSTEPS)
				for (k in 1 until steps) {
					val t = k.toDouble() / steps
					val mid = elevate(prevLat + (lat - prevLat) * t, prevLon + (lon - prevLon) * t,
						tileBox, renderer, location31, screenPoint)
					projectedXs.add(mid.first)
					projectedYs.add(mid.second)
				}
				projectedXs.add(cur.first)
				projectedYs.add(cur.second)
				prev = cur
				prevLat = lat
				prevLon = lon
			}
			val count = projectedXs.size
			if (count < 2) continue
			// Typical projected step = the median between neighbour vertices;
			// a jump beyond 4x of it (or of the minimum step) is a break.
			val steps = FloatArray(count - 1)
			for (i in 1 until count) {
				steps[i - 1] = Math.hypot((projectedXs[i] - projectedXs[i - 1]).toDouble(),
					(projectedYs[i] - projectedYs[i - 1]).toDouble()).toFloat()
			}
			steps.sort()
			val maxStep = max(minStep, steps[steps.size / 2] * PROJECTED_STEP_SLACK)
			path.reset()
			path.moveTo(projectedXs[0], projectedYs[0])
			for (i in 1 until count) {
				val step = Math.hypot((projectedXs[i] - projectedXs[i - 1]).toDouble(),
					(projectedYs[i] - projectedYs[i - 1]).toDouble()).toFloat()
				if (step > maxStep) path.moveTo(projectedXs[i], projectedYs[i])
				else path.lineTo(projectedXs[i], projectedYs[i])
			}
			if (s.closed) {
				path.close()
			}
			if (Color.alpha(s.fill) > 0) {
				fillPaint.color = s.fill
				canvas.drawPath(path, fillPaint)
			}
			strokePaint.color = s.stroke
			strokePaint.strokeWidth = s.width * density
			strokePaint.pathEffect =
				if (s.dashed) DashPathEffect(floatArrayOf(8 * density, 6 * density), 0f) else null
			canvas.drawPath(path, strokePaint)
		}
	}

	/** Kicks off the background projection unless one is already running. */
	private fun maybeComputeAnchored(
		anchored: List<Shape>,
		renderer: MapRendererView?,
		zoom: Double,
		version: Int
	) {
		synchronized(anchoredLock) {
			if (anchoredComputing) return
			anchoredComputing = true
		}
		val snapshot = anchored.map { s -> Pair(s.lats, s.lons) }
		val tb = view?.rotatedTileBox
		if (tb == null) {
			synchronized(anchoredLock) { anchoredComputing = false }
			return
		}
		val d = tb.density
		val centerLat = tb.latitude
		val centerLon = tb.longitude
		// The pan baseline is the centre's FLAT screen position: the cached
		// vertices are shifted by the flat centre delta, so an elevated
		// baseline would add the centre's own elevation offset to every draw.
		val centerPxX = tb.getPixXFromLatLon(centerLat, centerLon)
		val centerPxY = tb.getPixYFromLatLon(centerLat, centerLon)
		projectionExecutor.execute {
			try {
				val location31 = PointI()
				val screenPoint = PointI()
				val metersPerPx = 156543.03392 * cos(Math.toRadians(centerLat)) / Math.pow(2.0, zoom)
				val counts = IntArray(snapshot.size)
				val xsList = ArrayList<Float>()
				val ysList = ArrayList<Float>()
				for ((shapeIdx, s) in snapshot.withIndex()) {
					val lats = s.first
					val lons = s.second
					if (lats.isEmpty()) continue
					var count = 0
					val first = elevate(lats[0], lons[0], tb, renderer, location31, screenPoint)
					xsList.add(first.first)
					ysList.add(first.second)
					count++
					for (i in 1 until lats.size) {
						val lat = lats[i]
						val lon = lons[i]
						val segPrevLat = lats[i - 1]
						val segPrevLon = lons[i - 1]
						val segMeters = MapUtils.getDistance(segPrevLat, segPrevLon, lat, lon)
						val stepMeters = MIN_STEP_DP.toDouble() * d * metersPerPx
						val steps = ceil(segMeters / stepMeters).toInt().coerceIn(1, MAX_SUBSTEPS)
						for (k in 1 until steps) {
							val t = k.toDouble() / steps
							val pt = elevate(
								segPrevLat + (lat - segPrevLat) * t, segPrevLon + (lon - segPrevLon) * t,
								tb, renderer, location31, screenPoint)
							xsList.add(pt.first)
							ysList.add(pt.second)
							count++
						}
						val end = elevate(lat, lon, tb, renderer, location31, screenPoint)
						xsList.add(end.first)
						ysList.add(end.second)
						count++
					}
					counts[shapeIdx] = count
				}
				val xs = FloatArray(xsList.size)
				val ys = FloatArray(ysList.size)
				for (i in xsList.indices) {
					xs[i] = xsList[i]
					ys[i] = ysList[i]
				}
				LOG.info("anchored projection done: shapes=" + snapshot.size
						+ " pts=" + xsList.size
						+ " first=(" + (if (xsList.isNotEmpty()) xsList[0] else 0f) + "," + (if (ysList.isNotEmpty()) ysList[0] else 0f) + ")"
						+ " centerPx=(" + centerPxX + "," + centerPxY + ")")
				val result = AnchoredProjection(
					counts, xs, ys, centerLat, centerLon, centerPxX, centerPxY, zoom, d, version)
				synchronized(anchoredLock) {
					anchoredProjection = result
					anchoredComputing = false
				}
				Handler(Looper.getMainLooper()).post { view?.refreshMap() }
			} catch (e: Exception) {
				LOG.warn("anchored projection failed", e)
				synchronized(anchoredLock) { anchoredComputing = false }
			}
		}
	}

	/**
	 * Terrain-elevated projection with the flat-map fallback (same recipe as
	 * `NativeUtilities.getElevatedPointFromLocation`): when the core cannot
	 * project the point (outside the rendered viewport, elevation not ready),
	 * fall back to the flat tile-box position — never to (0, 0), which would
	 * drag the shape to the screen's top-left corner.
	 */
	private fun elevate(
		lat: Double,
		lon: Double,
		tileBox: RotatedTileBox?,
		renderer: MapRendererView?,
		location31: PointI,
		screenPoint: PointI
	): Pair<Float, Float> {
		var x = 0f
		var y = 0f
		if (tileBox != null) {
			x = tileBox.getPixXFromLatLon(lat, lon)
			y = tileBox.getPixYFromLatLon(lat, lon)
		}
		if (renderer != null) {
			location31.x = MapUtils.get31TileNumberX(lon)
			location31.y = MapUtils.get31TileNumberY(lat)
			if (renderer.getElevatedPointFromLocation(location31, screenPoint, true)) {
				x = screenPoint.x.toFloat()
				y = screenPoint.y.toFloat()
			}
		}
		return Pair(x, y)
	}

	override fun drawInScreenPixels(): Boolean = false

	companion object {
		private val LOG = PlatformUtil.getLog(ExtensionOverlayLayer::class.java)
		/** Minimum screen step between resampled vertices, same as the ruler. */
		private const val MIN_STEP_DP = 24f
		/** A projected jump beyond this multiple of the typical step is a break. */
		private const val PROJECTED_STEP_SLACK = 4f
		private const val MAX_SUBSTEPS = 128
	}
}
