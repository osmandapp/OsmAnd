package net.osmand.plus.views.layers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import net.osmand.Location
import net.osmand.core.android.MapRendererView
import net.osmand.core.jni.PointI
import net.osmand.core.jni.QVectorPointI
import net.osmand.core.jni.VectorLine
import net.osmand.core.jni.VectorLineArrowsProvider
import net.osmand.core.jni.VectorLineBuilder
import net.osmand.core.jni.VectorLinesCollection
import net.osmand.data.RotatedTileBox
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.plus.views.layers.geometry.GeometryWayDrawer
import net.osmand.util.MapUtils
import kotlin.math.cos
import kotlin.math.hypot

class AlternativeRoutesLayer(context: Context, private val routeLayer: RouteLayer) : OsmandMapLayer(context) {

	private data class LinesState(val routes: List<RouteCalculationResult>, val selected: RouteCalculationResult,
		@ColorInt val color: Int, val night: Boolean, val renderer: MapRendererView)

	private class RouteLine(val line: VectorLine, val share: Float, val casing: Float)

	private class Bubble(val route: RouteCalculationResult, val anchors: List<Location>, val time: String, val distance: String) {
		var anchor: Location? = null
		var side = 0
		val rect = RectF()
	}

	private val app = getApplication()
	private val alternativeRoutes = app.routingHelper.alternativeRoutes
	private var linesState: LinesState? = null
	private var lines: VectorLinesCollection? = null
	private var arrows: VectorLineArrowsProvider? = null
	private var routeLines: List<RouteLine> = emptyList()
	private var linesWidth = 0f
	private var bubbleRoutes: List<RouteCalculationResult> = emptyList()
	private var bubbles: List<Bubble> = emptyList()

	private val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		textSize = dp(15f)
		typeface = Typeface.DEFAULT_BOLD
	}
	private val distancePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(12f) }
	private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { setShadowLayer(dp(3f), 0f, dp(1f), 0x55000000) }
	private val path = Path()

	init {
		alternativeRoutes.onRoutesChanged = Runnable {
			mapActivity?.mapRouteInfoMenu?.findMenuFragment()?.get()?.fitRouteToMap()
			app.osmandMap.mapView.refreshMap()
		}
	}

	private fun dp(value: Float) = AndroidUtils.dpToPxF(context, value)

	private fun isShown() = alternativeRoutes.isRoutePreparation() && !routeLayer.isPreviewRouteLineVisible

	override fun onPrepareBufferImage(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) {
		super.onPrepareBufferImage(canvas, tileBox, settings)
		val renderer = mapRenderer
		if (renderer == null || !isShown()) {
			clearLines()
			return
		}
		val selected = app.routingHelper.route
		val state = LinesState(alternativeRoutes.routes, selected, routeLayer.routeLineColor, settings.isNightMode, renderer)
		val width = routeLayer.getLineWidth(tileBox)
		if (state != linesState || mapActivityInvalidated || mapRendererChanged) {
			clearLines(REMOVE_DELAY_MS)
			linesState = state
			drawLines(state, width)
		} else if (width != linesWidth) {
			routeLines.forEach { it.line.setLineWidth(getVectorWidth(width * it.share + it.casing)) }
		}
		linesWidth = width
		mapActivityInvalidated = false
		mapRendererChanged = false
	}

	private fun drawLines(state: LinesState, width: Float) {
		val colors = RouteLineColors(state.color, state.night)
		val collection = VectorLinesCollection()
		val created = ArrayList<RouteLine>()
		var order = routeLayer.baseOrder
		fun add(points: QVectorPointI, share: Float, casing: Float, @ColorInt color: Int, setup: (VectorLineBuilder) -> Unit = {}) {
			created.add(RouteLine(addLine(collection, points, width * share + casing, color, order--, setup), share, casing))
		}
		val alternatives = state.routes.filter { it !== state.selected }.map { getPoints(it) }
		alternatives.forEach { add(it, ALTERNATIVE_WIDTH, dp(2f), colors.alternativeCasing) }
		alternatives.forEach { points ->
			add(points, ALTERNATIVE_WIDTH, 0f, colors.alternative) { showArrows(it, width * ALTERNATIVE_ARROW_SIZE, colors.alternativeCasing) }
		}
		val selectedPoints = getPoints(state.selected)
		add(selectedPoints, 1f, dp(4f), colors.selectedCasing)
		add(selectedPoints, 1f, 0f, colors.selected) { showArrows(it, width * ARROW_SIZE, getContrastColor(colors.selected)) }
		state.renderer.addSymbolsProvider(collection)
		arrows = VectorLineArrowsProvider(collection).also { state.renderer.addSymbolsProvider(it) }
		lines = collection
		routeLines = created
	}

	private fun remove(renderer: MapRendererView, delay: Long, action: () -> Unit) {
		if (delay == 0L) {
			action()
		} else {
			app.runInUIThread({ if (mapRenderer === renderer) action() }, delay)
		}
	}

	private fun getVectorWidth(width: Float) = (width * GeometryWayDrawer.getVectorLineScale(context)).toDouble()

	private fun addLine(collection: VectorLinesCollection, points: QVectorPointI, width: Float, @ColorInt color: Int, order: Int,
		setup: (VectorLineBuilder) -> Unit): VectorLine =
		VectorLineBuilder().setPoints(points)
			.setIsHidden(false)
			.setLineId(collection.linesCount.toInt())
			.setLineWidth(getVectorWidth(width))
			.setFillColor(NativeUtilities.createFColorARGB(color))
			.setApproximationEnabled(false)
			.setBaseOrder(order)
			.also(setup)
			.buildAndAddToCollection(collection)

	private fun showArrows(builder: VectorLineBuilder, size: Float, @ColorInt color: Int) {
		builder.setShouldShowArrows(true)
			.setPathIconOnSurface(true)
			.setPathIconStep(dp(ARROW_STEP_DP))
			.setPathIcon(NativeUtilities.createSkImageFromBitmap(createArrow(size, color)))
	}

	private fun createArrow(size: Float, @ColorInt color: Int): Bitmap {
		val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
			style = Paint.Style.STROKE
			strokeWidth = size * 0.2f
			strokeCap = Paint.Cap.ROUND
			strokeJoin = Paint.Join.ROUND
			this.color = color
		}
		val bitmap = Bitmap.createBitmap(size.toInt() + 1, size.toInt() + 1, Bitmap.Config.ARGB_8888)
		Canvas(bitmap).drawPath(Path().apply {
			moveTo(size * 0.2f, size * 0.68f)
			lineTo(size * 0.5f, size * 0.34f)
			lineTo(size * 0.8f, size * 0.68f)
		}, paint)
		return bitmap
	}

	private fun getPoints(route: RouteCalculationResult) = getPoints(route.immutableAllLocations)

	private fun getPoints(locations: List<Location>) = QVectorPointI().apply {
		locations.forEach {
			add(PointI(MapUtils.get31TileNumberX(it.longitude), MapUtils.get31TileNumberY(it.latitude)))
		}
	}

	private fun clearLines(delay: Long = 0) {
		val renderer = linesState?.renderer
		val oldArrows = arrows
		val oldLines = lines
		if (renderer != null) {
			remove(renderer, delay) {
				oldArrows?.let { renderer.removeSymbolsProvider(it) }
				oldLines?.let { renderer.removeSymbolsProvider(it) }
			}
		}
		arrows = null
		lines = null
		routeLines = emptyList()
		linesState = null
	}

	override fun onDraw(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) {
		val routes = alternativeRoutes.routes
		if (routes !== bubbleRoutes) {
			bubbleRoutes = routes
			bubbles = createBubbles(routes)
		}
		if (bubbles.isEmpty() || mapRenderer == null || !isShown()) {
			return
		}
		val colors = RouteLineColors(routeLayer.routeLineColor, settings.isNightMode)
		val area = getBubblesArea(tileBox)
		val selected = app.routingHelper.route
		val placed = ArrayList<Bubble>()
		bubbles.sortedByDescending { it.route === selected }.forEach { bubble ->
			if (placeBubble(bubble, tileBox, area, placed)) {
				placed.add(bubble)
			} else {
				bubble.anchor = null
				bubble.rect.setEmpty()
			}
		}
		placed.asReversed().forEach { drawBubble(canvas, tileBox, it, it.route === selected, colors, settings.isNightMode) }
	}

	private fun createBubbles(routes: List<RouteCalculationResult>): List<Bubble> {
		val samples = routes.map { sample(it.immutableAllLocations, MAX_SAMPLES) }
		return routes.mapIndexed { index, route ->
			val others = samples.filterIndexed { i, _ -> i != index }.flatten()
			val anchors = sample(route.immutableAllLocations, MAX_ANCHORS).sortedByDescending { point ->
				val lonScale = cos(Math.toRadians(point.latitude))
				others.minOf { hypot(it.latitude - point.latitude, (it.longitude - point.longitude) * lonScale) }
			}
			Bubble(route, anchors.take(anchors.size * 2 / 3 + 1),
				OsmAndFormatter.getFormattedDuration(route.getLeftTime(null).toLong(), app),
				OsmAndFormatter.getFormattedDistance(route.wholeDistance.toFloat(), app))
		}
	}

	private fun sample(locations: List<Location>, count: Int): List<Location> {
		val step = locations.size / count + 1
		return locations.filterIndexed { index, _ -> index % step == 0 }
	}

	private fun getBubblesArea(tileBox: RotatedTileBox): RectF {
		val area = RectF(dp(8f), dp(64f), tileBox.pixWidth - dp(8f), tileBox.pixHeight - dp(8f))
		val menu = mapActivity?.mapRouteInfoMenu?.findMenuFragment()?.get() ?: return area
		if (menu.isPortrait) {
			area.bottom = minOf(area.bottom, menu.viewY - dp(8f))
		} else {
			area.left += menu.width
		}
		return area
	}

	private fun placeBubble(bubble: Bubble, tileBox: RotatedTileBox, area: RectF, placed: List<Bubble>): Boolean {
		bubble.anchor?.let {
			if (fits(bubble, getPixel(tileBox, it), bubble.side, area, placed)) return true
		}
		for (anchor in bubble.anchors) {
			val point = getPixel(tileBox, anchor)
			if (!area.contains(point.x, point.y)) {
				continue
			}
			for (side in 0..3) {
				if (fits(bubble, point, side, area, placed)) {
					bubble.anchor = anchor
					bubble.side = side
					return true
				}
			}
		}
		return false
	}

	private fun fits(bubble: Bubble, point: PointF, side: Int, area: RectF, placed: List<Bubble>): Boolean {
		val width = maxOf(timePaint.measureText(bubble.time), distancePaint.measureText(bubble.distance)) + dp(20f)
		val height = dp(44f)
		val offset = dp(12f)
		val left = if (side % 2 == 0) point.x + offset else point.x - offset - width
		val top = if (side < 2) point.y - offset - height else point.y + offset
		bubble.rect.set(left, top, left + width, top + height)
		return area.contains(bubble.rect) && placed.none { RectF.intersects(it.rect, bubble.rect) }
	}

	private fun getPixel(tileBox: RotatedTileBox, location: Location): PointF =
		NativeUtilities.getPixelFromLatLon(mapRenderer, tileBox, location.latitude, location.longitude)

	private fun drawBubble(canvas: Canvas, tileBox: RotatedTileBox, bubble: Bubble, selected: Boolean, colors: RouteLineColors, night: Boolean) {
		val rect = bubble.rect
		val point = getPixel(tileBox, bubble.anchor ?: return)
		val background = if (selected) colors.selected else if (night) 0xFF2B3342.toInt() else Color.WHITE
		val textColor = getContrastColor(background)
		val cornerX = if (bubble.side % 2 == 0) rect.left else rect.right
		val cornerY = if (bubble.side < 2) rect.bottom else rect.top
		val inX = if (bubble.side % 2 == 0) 1 else -1
		val inY = if (bubble.side < 2) -1 else 1
		path.rewind()
		path.addRoundRect(rect, dp(10f), dp(10f), Path.Direction.CW)
		val tail = Path().apply {
			moveTo(point.x, point.y)
			lineTo(cornerX + inX * dp(16f), cornerY + inY * dp(1f))
			lineTo(cornerX + inX * dp(1f), cornerY + inY * dp(16f))
			close()
		}
		path.op(tail, Path.Op.UNION)
		bubblePaint.color = background
		canvas.drawPath(path, bubblePaint)
		timePaint.color = textColor
		distancePaint.color = ColorUtils.setAlphaComponent(textColor, 200)
		canvas.drawText(bubble.time, rect.left + dp(10f), rect.top + dp(19f), timePaint)
		canvas.drawText(bubble.distance, rect.left + dp(10f), rect.top + dp(35f), distancePaint)
	}

	@ColorInt
	private fun getContrastColor(@ColorInt background: Int): Int =
		if (ColorUtils.calculateContrast(Color.WHITE, background) >= 3) Color.WHITE else 0xFF1B1B1B.toInt()

	override fun onSingleTap(point: PointF, tileBox: RotatedTileBox): Boolean {
		if (alternativeRoutes.routes.isEmpty() || mapRenderer == null || !isShown()) {
			return false
		}
		val route = bubbles.firstOrNull { it.rect.contains(point.x, point.y) }?.route ?: findAlternative(point, tileBox) ?: return false
		alternativeRoutes.select(route)
		app.osmandMap.mapView.refreshMap()
		return true
	}

	private fun findAlternative(point: PointF, tileBox: RotatedTileBox): RouteCalculationResult? {
		val nearest = alternativeRoutes.routes.associateWith { getPixelDistance(it, point, tileBox) }.filterValues { it < dp(20f) }
		return if (app.routingHelper.route in nearest) null else nearest.minByOrNull { it.value }?.key
	}

	private fun getPixelDistance(route: RouteCalculationResult, point: PointF, tileBox: RotatedTileBox): Float {
		var previous: PointF? = null
		var distance = Float.MAX_VALUE
		route.immutableAllLocations.forEach { location ->
			val current = getPixel(tileBox, location)
			distance = minOf(distance, getSegmentDistance(point, previous ?: current, current))
			previous = current
		}
		return distance
	}

	private fun getSegmentDistance(point: PointF, start: PointF, end: PointF): Float {
		val dx = end.x - start.x
		val dy = end.y - start.y
		val length = dx * dx + dy * dy
		val share = if (length == 0f) 0f else (((point.x - start.x) * dx + (point.y - start.y) * dy) / length).coerceIn(0f, 1f)
		return hypot(point.x - start.x - share * dx, point.y - start.y - share * dy)
	}

	override fun destroyLayer() {
		super.destroyLayer()
		clearLines()
	}

	override fun drawInScreenPixels(): Boolean = true

	companion object {
		private const val ALTERNATIVE_WIDTH = 0.8f
		private const val REMOVE_DELAY_MS = 300L
		private const val ARROW_SIZE = 0.95f
		private const val ALTERNATIVE_ARROW_SIZE = 0.7f
		private const val ARROW_STEP_DP = 96f
		private const val MAX_SAMPLES = 400
		private const val MAX_ANCHORS = 60
	}
}
