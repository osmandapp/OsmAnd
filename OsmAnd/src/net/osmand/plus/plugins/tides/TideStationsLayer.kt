package net.osmand.plus.plugins.tides

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import net.osmand.core.jni.MapMarker
import net.osmand.core.jni.MapMarkerBuilder
import net.osmand.core.jni.MapMarkersCollection
import net.osmand.core.jni.PointI
import net.osmand.core.jni.SingleSkImage
import net.osmand.data.QuadRect
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.data.RotatedTileBox
import net.osmand.plus.R
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.layers.ContextMenuLayer.IContextMenuProvider
import net.osmand.plus.views.layers.MapSelectionResult
import net.osmand.plus.views.layers.MapSelectionRules
import net.osmand.plus.views.layers.MapTextLayer
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.util.MapUtils
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * Tide gauges as tide clocks: the hand points up at high water and down at low water,
 * clockwise in between; optionally the current height as a caption. Tapping a gauge opens its menu.
 * OpenGL: native map markers; legacy renderer: drawn on the canvas.
 */
class TideStationsLayer(
	context: Context,
	private val tideStations: TideStations,
	private val isShown: () -> Boolean,
	private val showHeights: () -> Boolean
) : OsmandMapLayer(context), IContextMenuProvider {

	private val scale = context.resources.displayMetrics.density
	private val radius = RADIUS_DP * scale
	private val format = TideFormat(context)

	private val phases = ConcurrentHashMap<TideStation, TidePhase>()
	private val executor = Executors.newSingleThreadExecutor()
	private val computing = AtomicBoolean(false)
	@Volatile
	private var phasesVersion = 0

	/** Gauges left after decluttering at the current zoom; used for drawing and tapping. */
	@Volatile
	private var shown: List<TideStation> = emptyList()
	private var shownKey: String? = null
	private var markersKey: String? = null
	private var markersArea: QuadRect? = null
	private val clockBitmaps = HashMap<String, Bitmap>()
	private val clockImages = HashMap<String, SingleSkImage>()

	private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
	private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeWidth = 2.5f * scale
	}
	private val handPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeWidth = 2.5f * scale
		strokeCap = Paint.Cap.ROUND
	}
	private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
	private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		textSize = 13f * scale
		isFakeBoldText = true
	}
	private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		textSize = 13f * scale
		isFakeBoldText = true
		style = Paint.Style.STROKE
		strokeWidth = 4f * scale
		strokeJoin = Paint.Join.ROUND
	}

	override fun drawInScreenPixels() = true

	/** OpenGL: (re)build the native markers when zoom, labels, theme or the computed phases change. */
	override fun onPrepareBufferImage(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) {
		super.onPrepareBufferImage(canvas, tileBox, settings)
		val mapRenderer = mapRenderer ?: return
		if (tileBox.zoom < MIN_ZOOM || !isShown()) {
			clearMapMarkersCollections()
			markersKey = null
			shown = emptyList()
			shownKey = null
			return
		}
		val labels = labelsVisible(tileBox)
		updateShown(tileBox, labels)
		refreshPhasesIfNeeded(System.currentTimeMillis(), tileBox)
		val night = settings.isNightMode
		val key = "${tileBox.zoom}|$night|$labels|$phasesVersion|$textScale"
		val visible = tileBox.latLonBounds
		val built = markersArea
		if (key == markersKey && mapMarkersCollection != null && built != null && built.contains(visible)) {
			return
		}
		// markers only around the visible area (one screen of margin), rebuilt when the map leaves it
		val area = QuadRect(visible.left - visible.width(), visible.top + visible.height(),
			visible.right + visible.width(), visible.bottom - visible.height())
		clearMapMarkersCollections()
		val collection = MapMarkersCollection()
		val textStyle = if (labels) MapTextLayer.getTextStyle(context, night, textScale, view.density) else null
		for (station in shown) {
			if (station.longitude < area.left || station.longitude > area.right
				|| station.latitude > area.top || station.latitude < area.bottom) {
				continue
			}
			val phase = phases[station] ?: continue
			val builder = MapMarkerBuilder()
			builder.setPosition(PointI(MapUtils.get31TileNumberX(station.longitude), MapUtils.get31TileNumberY(station.latitude)))
				.setIsHidden(false)
				.setBaseOrder(pointsOrder)
				.setIsAccuracyCircleSupported(false)
				.setPinIcon(clockImage(phase.clockAngle(), night))
				.setPinIconHorisontalAlignment(MapMarker.PinIconHorisontalAlignment.CenterHorizontal)
				.setPinIconVerticalAlignment(MapMarker.PinIconVerticalAlignment.CenterVertical)
			if (textStyle != null) {
				builder.setCaptionStyle(textStyle).setCaptionTopSpace(0.0).setCaption(label(phase))
			}
			builder.buildAndAddToCollection(collection)
		}
		mapRenderer.addSymbolsProvider(collection)
		mapMarkersCollection = collection
		markersKey = key
		markersArea = area
	}

	/** Legacy (non-OpenGL) renderer. */
	override fun onDraw(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) {
		if (mapRenderer != null) {
			return
		}
		if (tileBox.zoom < MIN_ZOOM || !isShown()) {
			shown = emptyList()
			shownKey = null
			return
		}
		val labels = labelsVisible(tileBox)
		updateShown(tileBox, labels)
		refreshPhasesIfNeeded(System.currentTimeMillis(), tileBox)
		val night = settings.isNightMode
		textPaint.color = ColorUtilities.getPrimaryTextColor(context, night)
		haloPaint.color = if (night) Color.BLACK else Color.WHITE
		for (station in shown) {
			val phase = phases[station] ?: continue
			if (!tileBox.containsLatLon(station.latitude, station.longitude)) {
				continue
			}
			val x = tileBox.getPixXFromLatLon(station.latitude, station.longitude)
			val y = tileBox.getPixYFromLatLon(station.latitude, station.longitude)
			val bitmap = clockBitmap(phase.clockAngle(), night)
			canvas.drawBitmap(bitmap, x - bitmap.width / 2f, y - bitmap.height / 2f, null)
			if (labels) {
				val text = label(phase)
				val tx = x - textPaint.measureText(text) / 2
				val ty = y + radius + textPaint.textSize
				canvas.drawText(text, tx, ty, haloPaint)
				canvas.drawText(text, tx, ty, textPaint)
			}
		}
	}

	private fun labelsVisible(tileBox: RotatedTileBox) = showHeights() && tileBox.zoom >= LABEL_ZOOM

	private fun label(phase: TidePhase) = format.level(phase)

	/**
	 * Declutter on a grid fixed to the map (31-bit tile coordinates), so the choice of gauges
	 * does not change while panning; gauges with more constituents come first and win a cell.
	 */
	private fun updateShown(tileBox: RotatedTileBox, labels: Boolean) {
		val key = "${tileBox.zoom}|$labels"
		if (key == shownKey) {
			return
		}
		// minimum distance between two gauges, in 31-bit units; checked against the 3x3 neighbouring cells
		val minDistance = (radius * (if (labels) 5f else 2.4f) * units31PerPixel(tileBox)).coerceAtLeast(1.0)
		val cells = HashMap<Long, MutableList<LongArray>>()
		val result = ArrayList<TideStation>()
		for (station in tideStations.stations) {
			val x = MapUtils.get31TileNumberX(station.longitude).toLong()
			val y = MapUtils.get31TileNumberY(station.latitude).toLong()
			val cx = (x / minDistance).toLong()
			val cy = (y / minDistance).toLong()
			var free = true
			loop@ for (dx in -1L..1L) {
				for (dy in -1L..1L) {
					val near = cells[((cx + dx) shl 32) or ((cy + dy) and 0xffffffffL)] ?: continue
					if (near.any { hypot((it[0] - x).toDouble(), (it[1] - y).toDouble()) < minDistance }) {
						free = false
						break@loop
					}
				}
			}
			if (free) {
				cells.getOrPut((cx shl 32) or (cy and 0xffffffffL)) { ArrayList() }.add(longArrayOf(x, y))
				result.add(station)
			}
		}
		shown = result
		shownKey = key
	}

	/** 31-bit tile units per screen pixel at the integer zoom of the tile box. */
	private fun units31PerPixel(tileBox: RotatedTileBox): Double {
		val y = tileBox.pixHeight / 2f
		val left = tileBox.getLatLonFromPixel(0f, y)
		val right = tileBox.getLatLonFromPixel(tileBox.pixWidth.toFloat(), y)
		val dx = (MapUtils.get31TileNumberX(right.longitude) - MapUtils.get31TileNumberX(left.longitude)).toDouble()
		val dy = (MapUtils.get31TileNumberY(right.latitude) - MapUtils.get31TileNumberY(left.latitude)).toDouble()
		val fraction = tileBox.zoomFloatPart + tileBox.zoomAnimation
		return hypot(dx, dy) / tileBox.pixWidth * 2.0.pow(fraction)
	}

	/** Tide extremes are the expensive part, so they are computed off the UI thread; the map is redrawn when ready. */
	private fun refreshPhasesIfNeeded(now: Long, tileBox: RotatedTileBox) {
		val b = tileBox.latLonBounds
		val w = b.width()
		val h = b.height()
		val stations = shown.filter {
			it.longitude >= b.left - w && it.longitude <= b.right + w && it.latitude <= b.top + h && it.latitude >= b.bottom - h
		}
		val stale = stations.any { station ->
			val phase = phases[station]
			phase == null || now - phase.timeMillis > REFRESH_MILLIS
		}
		if (!stale || !computing.compareAndSet(false, true)) {
			return
		}
		executor.execute {
			try {
				val time = System.currentTimeMillis()
				val nodal = tideStations.prediction.nodalFactors(time)
				for (station in stations) {
					val phase = phases[station]
					if (phase == null || time - phase.timeMillis > REFRESH_MILLIS) {
						phases[station] = tideStations.phase(station, time, nodal)
					}
				}
				phasesVersion++
			} finally {
				computing.set(false)
			}
			view?.refreshMap()
		}
	}

	private fun clockImage(angle: Float, night: Boolean): SingleSkImage {
		val bucket = Math.round(angle / (360f / ANGLE_BUCKETS)) % ANGLE_BUCKETS
		return clockImages.getOrPut("$bucket|$night") { NativeUtilities.createSkImageFromBitmap(clockBitmap(angle, night)) }
	}

	private fun clockBitmap(angle: Float, night: Boolean): Bitmap {
		val bucket = Math.round(angle / (360f / ANGLE_BUCKETS)) % ANGLE_BUCKETS
		return clockBitmaps.getOrPut("$bucket|$night") {
			val size = (2 * radius + ringPaint.strokeWidth * 2).toInt()
			val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
			val active = ColorUtilities.getActiveColor(context, night)
			facePaint.color = if (night) 0xFF1E2A33.toInt() else Color.WHITE
			ringPaint.color = active
			handPaint.color = active
			markPaint.color = active
			drawClock(Canvas(bitmap), size / 2f, size / 2f, radius, bucket * 360f / ANGLE_BUCKETS)
			bitmap
		}
	}

	private fun drawClock(canvas: Canvas, x: Float, y: Float, r: Float, angle: Float) {
		canvas.drawCircle(x, y, r, facePaint)
		canvas.drawCircle(x, y, r, ringPaint)
		// high water mark at the top, low water mark at the bottom
		canvas.drawCircle(x, y - r * 0.68f, 1.6f * scale, markPaint)
		canvas.drawCircle(x, y + r * 0.68f, 1.0f * scale, markPaint)
		val rad = Math.toRadians(angle.toDouble())
		val len = r * 0.62f
		canvas.drawLine(x, y, x + (len * sin(rad)).toFloat(), y - (len * cos(rad)).toFloat(), handPaint)
		canvas.drawCircle(x, y, 1.8f * scale, markPaint)
	}

	override fun collectObjectsFromPoint(result: MapSelectionResult, rules: MapSelectionRules) {
		val tileBox = result.tileBox
		if (tileBox.zoom < MIN_ZOOM || !isShown()) {
			return
		}
		val point = result.point
		val touch = (RADIUS_DP + 6) * scale
		for (station in shown) {
			if (!tileBox.containsLatLon(station.latitude, station.longitude)) {
				continue
			}
			val pixel = NativeUtilities.getElevatedPixelFromLatLon(mapRenderer, tileBox, station.latitude, station.longitude)
			if (hypot((pixel.x - point.x).toDouble(), (pixel.y - point.y).toDouble()) <= touch) {
				result.collect(station, this)
			}
		}
	}

	override fun getObjectLocation(o: Any?): LatLon? =
		(o as? TideStation)?.let { LatLon(it.latitude, it.longitude) }

	override fun getObjectName(o: Any?): PointDescription? =
		(o as? TideStation)?.let { PointDescription(POINT_TYPE, context.getString(R.string.tide_gauge)) }

	companion object {
		const val POINT_TYPE = "tide_gauge"
		private const val MIN_ZOOM = 6
		private const val LABEL_ZOOM = 9
		private const val RADIUS_DP = 11f
		private const val ANGLE_BUCKETS = 48
		private const val REFRESH_MILLIS = 5 * 60_000L
	}
}
