package net.osmand.plus.auto.cluster

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.annotation.ColorRes
import androidx.core.graphics.withSave
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.routing.CurrentStreetName
import net.osmand.plus.routing.NextDirectionInfo
import net.osmand.plus.routing.RoadShield
import net.osmand.plus.routing.data.AnnounceTimeDistances
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.utils.OsmAndFormatterParams
import net.osmand.plus.views.mapwidgets.LanesDrawable
import net.osmand.plus.views.mapwidgets.TurnDrawable
import net.osmand.plus.views.mapwidgets.widgets.StreetNameWidget
import net.osmand.router.TurnType
import kotlin.math.min

class ClusterWidgets(private val app: OsmandApplication, private val density: Float) {

	private class NavigationInfo(
		val turnType: TurnType?,
		val turnImminent: Int,
		val deviatedFromRoute: Boolean,
		val turnDistance: Int,
		val streetName: CurrentStreetName?,
		val lanes: IntArray?,
		val turnLanes: String?,
		val busLanes: BooleanArray?,
		val lanesImminent: Boolean,
		val lanesDistance: Int,
		val leftTime: Int,
		val leftDistance: Int
	)

	private val routingHelper = app.routingHelper
	private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
	private val exitTextPaint = TextPaint(textPaint)
	private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

	private var timeDistances: AnnounceTimeDistances? = null
	private var turnDrawable: TurnDrawable? = null
	private var lanesDrawable: LanesDrawable? = null
	private var lanesScale = 0f
	private var shields: List<RoadShield> = emptyList()
	private var shieldBitmaps: List<Bitmap> = emptyList()

	private var info: NavigationInfo? = null

	val isVisible: Boolean
		get() = info != null

	fun update() {
		info = if (routingHelper.isRouteCalculated && routingHelper.isFollowingMode) createInfo() else null
	}

	fun getBottomInset(area: Rect): Int {
		return if (info != null) (BOTTOM_HEIGHT * getScale(area)).toInt() else 0
	}

	fun draw(canvas: Canvas, area: Rect) {
		val info = info ?: return
		val scale = getScale(area)
		drawTurnCard(canvas, area, scale, info)
		drawArrivalCard(canvas, area, scale, info)
	}

	private fun createInfo(): NavigationInfo {
		val deviated = routingHelper.isDeviatedFromRoute
		val spokenTurn = routingHelper.getNextRouteDirectionInfo(NextDirectionInfo(), true)
		val nextTurn = routingHelper.getNextRouteDirectionInfo(NextDirectionInfo(), false)
		val direction = spokenTurn?.directionInfo?.takeIf { spokenTurn.distanceTo >= 0 }
		val leftSide = app.settings.DRIVING_REGION.get().leftHandDriving

		val lanesTurn = nextTurn?.directionInfo?.turnType?.takeIf {
			!deviated && !getTimeDistances().tooFarToDisplayLanes(it, nextTurn.distanceTo)
		}
		var leftTime = 0
		var leftDistance = 0
		if (app.settings.USE_LEFT_DISTANCE_TO_INTERMEDIATE.get()) {
			leftDistance = routingHelper.leftDistanceNextIntermediate
			leftTime = routingHelper.leftTimeNextIntermediate
		}
		if (leftDistance == 0) {
			leftDistance = routingHelper.leftDistance
			leftTime = routingHelper.leftTime
		}
		return NavigationInfo(
			turnType = if (deviated) TurnType.valueOf(TurnType.OFFR, leftSide) else direction?.turnType,
			turnImminent = if (deviated) 0 else spokenTurn?.imminent ?: -1,
			deviatedFromRoute = deviated,
			turnDistance = if (deviated) routingHelper.routeDeviation.toInt() else spokenTurn?.distanceTo ?: 0,
			streetName = if (deviated || spokenTurn == null) null else routingHelper.getCurrentName(spokenTurn, true),
			lanes = lanesTurn?.lanes?.takeIf { it.isNotEmpty() },
			turnLanes = nextTurn?.directionInfo?.turnLanes,
			busLanes = nextTurn?.directionInfo?.busLanes,
			lanesImminent = nextTurn?.imminent == 0,
			lanesDistance = nextTurn?.distanceTo?.takeIf { spokenTurn != null && spokenTurn.distanceTo - it >= MIN_LANES_DISTANCE_GAP } ?: 0,
			leftTime = leftTime,
			leftDistance = leftDistance
		)
	}

	private fun getTimeDistances(): AnnounceTimeDistances {
		val appMode = routingHelper.appMode
		return timeDistances?.takeIf { it.appMode == appMode }
			?: AnnounceTimeDistances(appMode, app).also { timeDistances = it }
	}

	private fun getScale(area: Rect): Float {
		return min(density, min(area.width() / MIN_WIDTH, area.height() / MIN_HEIGHT))
	}

	private fun drawTurnCard(canvas: Canvas, area: Rect, scale: Float, info: NavigationInfo) {
		val turnType = info.turnType ?: return
		val margin = MARGIN * scale
		val padding = PADDING * scale
		val width = min(area.width() - 2 * margin, MAX_CARD_WIDTH * scale)
		val left = area.exactCenterX() - width / 2
		val card = RectF(left, area.top.toFloat(), left + width, area.top + CARD_HEIGHT * scale)
		drawBackground(canvas, card, scale)

		val turnSize = (CARD_HEIGHT * scale - 2 * padding).toInt()
		canvas.withSave {
			translate(card.left + padding, card.top + padding)
			getTurnDrawable(turnSize, info).draw(this)
		}

		val textLeft = card.left + 2 * padding + turnSize
		val textRight = card.right - padding
		val distance = OsmAndFormatter.getFormattedDistance(info.turnDistance.toFloat(), app,
			OsmAndFormatterParams.USE_LOWER_BOUNDS)
		val street = info.streetName?.takeIf { !it.text.isNullOrEmpty() || it.shields.isNotEmpty() || !it.exitRef.isNullOrEmpty() }
		val distanceCenter = if (street != null) card.top + card.height() * 0.32f else card.centerY()
		setText(DISTANCE_TEXT_SIZE * scale, R.color.text_color_primary_dark)
		drawText(canvas, distance, textLeft, distanceCenter)
		val distanceRight = textLeft + textPaint.measureText(distance)

		if (street != null) {
			drawStreetName(canvas, street, textLeft, textRight, card.top + card.height() * 0.74f, scale)
		}
		if (info.lanes != null) {
			drawLanes(canvas, info.lanes, info.turnLanes, info.busLanes, info.lanesImminent, info.lanesDistance, card, distanceRight + 2 * padding, distanceCenter, scale)
		}
	}

	private fun getTurnDrawable(size: Int, info: NavigationInfo): TurnDrawable {
		val drawable = turnDrawable?.takeIf { it.bounds.width() == size } ?: TurnDrawable(app, false).also {
			it.setBounds(0, 0, size, size)
			it.updateColors(true)
			exitTextPaint.textSize = size * EXIT_TEXT_RATIO
			it.updateTextPaint(exitTextPaint, true)
			turnDrawable = it
		}
		drawable.setTurnType(info.turnType)
		drawable.setTurnImminent(info.turnImminent, info.deviatedFromRoute)
		return drawable
	}

	private fun drawStreetName(canvas: Canvas, street: CurrentStreetName, left: Float, right: Float, centerY: Float, scale: Float) {
		val gap = STREET_GAP * scale
		val height = STREET_ICON_SIZE * scale
		var x = left
		if (street.turnType == null && street.showMarker) {
			app.uiUtilities.getIcon(R.drawable.ic_action_start_navigation, R.color.color_myloc_distance)?.let {
				it.setBounds(x.toInt(), (centerY - height / 2).toInt(), (x + height).toInt(), (centerY + height / 2).toInt())
				it.draw(canvas)
				x += height + gap
			}
		}
		if (!street.exitRef.isNullOrEmpty()) {
			setText(STREET_TEXT_SIZE * scale, R.color.text_color_primary_dark)
			val badge = RectF(x, centerY - height / 2, x + textPaint.measureText(street.exitRef) + 2 * gap, centerY + height / 2)
			backgroundPaint.color = app.getColor(R.color.nav_arrow_circle_color_dark)
			canvas.drawRoundRect(badge, gap, gap, backgroundPaint)
			drawText(canvas, street.exitRef, badge.left + gap, centerY)
			x = badge.right + gap
		}
		for (bitmap in getShieldBitmaps(street.shields)) {
			val width = height * bitmap.width / bitmap.height
			if (x + width > right) {
				break
			}
			canvas.drawBitmap(bitmap, null, RectF(x, centerY - height / 2, x + width, centerY + height / 2), bitmapPaint)
			x += width + gap
		}
		if (!street.text.isNullOrEmpty() && x < right) {
			setText(STREET_TEXT_SIZE * scale, R.color.text_color_primary_dark)
			drawText(canvas, TextUtils.ellipsize(street.text, textPaint, right - x, TextUtils.TruncateAt.END).toString(), x, centerY)
		}
	}

	private fun getShieldBitmaps(shields: List<RoadShield>): List<Bitmap> {
		if (shields != this.shields) {
			this.shields = shields
			shieldBitmaps = shields.distinctBy { it.value }.take(StreetNameWidget.MAX_SHIELDS_QUANTITY)
				.mapNotNull { StreetNameWidget.createShieldBitmap(app, it, true) }
		}
		return shieldBitmaps
	}

	private fun drawLanes(canvas: Canvas, lanes: IntArray, turnLanes: String?, busLanes: BooleanArray?, imminent: Boolean, distance: Int, card: RectF, left: Float, centerY: Float, scale: Float) {
		val drawable = getLanesDrawable(lanes, turnLanes, busLanes, imminent, scale)
		val width = drawable.intrinsicWidth.toFloat()
		val height = drawable.intrinsicHeight.toFloat()
		if (width <= 0 || height <= 0) {
			return
		}
		val padding = PADDING * scale
		setText(LANES_TEXT_SIZE * scale, R.color.text_color_primary_dark)
		val text = if (distance > 0) {
			OsmAndFormatter.getFormattedDistance(distance.toFloat(), app, OsmAndFormatterParams.USE_LOWER_BOUNDS)
		} else ""
		val textWidth = if (text.isEmpty()) 0f else textPaint.measureText(text) + padding
		val fit = min(1f, (card.right - padding - left - textWidth) / width)
		if (fit < MIN_LANES_FIT) {
			val rowFit = min(1f, (card.width() - 2 * padding - textWidth) / width)
			val row = RectF(0f, 0f, textWidth + width * rowFit + 2 * padding, height * rowFit + padding)
			row.offsetTo(card.centerX() - row.width() / 2, card.bottom + MARGIN * scale / 2)
			drawBackground(canvas, row, scale)
			drawText(canvas, text, row.left + padding, row.centerY())
			drawLanes(canvas, drawable, row.left + padding + textWidth, row.centerY() - height * rowFit / 2, rowFit)
		} else {
			drawText(canvas, text, card.right - padding - width * fit - textWidth, centerY)
			drawLanes(canvas, drawable, card.right - padding - width * fit, centerY - height * fit / 2, fit)
		}
	}

	private fun getLanesDrawable(lanes: IntArray, turnLanes: String?, busLanes: BooleanArray?, imminent: Boolean, scale: Float): LanesDrawable {
		val drawable = lanesDrawable?.takeIf { lanesScale == scale } ?: LanesDrawable(app, scale, LANE_SIZE * scale,
			LANE_SIZE * LANE_DELTA_RATIO * scale, LANE_MARGIN * scale, LANE_SIZE * scale).also {
			it.isNightMode = true
			lanesDrawable = it
			lanesScale = scale
		}
		drawable.imminent = imminent
		if (!lanes.contentEquals(drawable.lanes) || turnLanes != drawable.turnLanes || !busLanes.contentEquals(drawable.busLanes)) {
			drawable.lanes = lanes
			drawable.turnLanes = turnLanes
			drawable.busLanes = busLanes
			drawable.updateBounds()
		}
		return drawable
	}

	private fun drawLanes(canvas: Canvas, drawable: LanesDrawable, x: Float, y: Float, fit: Float) {
		canvas.withSave {
			translate(x, y)
			scale(fit, fit)
			drawable.draw(this)
		}
	}

	private fun drawArrivalCard(canvas: Canvas, area: Rect, scale: Float, info: NavigationInfo) {
		val values = listOf(
			OsmAndFormatter.getFormattedDuration(info.leftTime.toLong(), app),
			OsmAndFormatter.getFormattedDistance(info.leftDistance.toFloat(), app),
			OsmAndFormatter.getFormattedTimeShort(info.leftTime.toLong(), true)
		)
		val padding = PADDING * scale
		setText(BOTTOM_TEXT_SIZE * scale, R.color.text_color_primary_dark)
		val textWidth = values.sumOf { textPaint.measureText(it).toDouble() }.toFloat()
		val separatorWidth = textPaint.measureText(SEPARATOR)
		val width = textWidth + separatorWidth * (values.size - 1) + 2 * padding
		val bottom = area.bottom.toFloat()
		val card = RectF(area.exactCenterX() - width / 2, bottom - BOTTOM_HEIGHT * scale, area.exactCenterX() + width / 2, bottom)
		drawBackground(canvas, card, scale)
		var x = card.left + padding
		values.forEachIndexed { index, value ->
			if (index > 0) {
				setText(BOTTOM_TEXT_SIZE * scale, R.color.text_color_secondary_dark)
				drawText(canvas, SEPARATOR, x, card.centerY())
				x += separatorWidth
			}
			setText(BOTTOM_TEXT_SIZE * scale, R.color.text_color_primary_dark)
			drawText(canvas, value, x, card.centerY())
			x += textPaint.measureText(value)
		}
	}

	private fun drawBackground(canvas: Canvas, rect: RectF, scale: Float) {
		backgroundPaint.color = ColorUtilities.getColorWithAlpha(app.getColor(R.color.list_background_color_dark), BACKGROUND_ALPHA)
		canvas.drawRoundRect(rect, CORNER_RADIUS * scale, CORNER_RADIUS * scale, backgroundPaint)
	}

	private fun setText(size: Float, @ColorRes colorId: Int) {
		textPaint.textSize = size
		textPaint.color = app.getColor(colorId)
	}

	private fun drawText(canvas: Canvas, text: String, x: Float, centerY: Float) {
		canvas.drawText(text, x, centerY - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
	}

	companion object {
		private const val MIN_WIDTH = 380f
		private const val MIN_HEIGHT = 240f
		private const val MAX_CARD_WIDTH = 420f
		private const val CARD_HEIGHT = 72f
		private const val BOTTOM_HEIGHT = 30f
		private const val MARGIN = 8f
		private const val PADDING = 8f
		private const val CORNER_RADIUS = 12f
		private const val BACKGROUND_ALPHA = 0.5f
		private const val DISTANCE_TEXT_SIZE = 28f
		private const val STREET_TEXT_SIZE = 19f
		private const val STREET_ICON_SIZE = 24f
		private const val STREET_GAP = 5f
		private const val BOTTOM_TEXT_SIZE = 17f
		private const val EXIT_TEXT_RATIO = 0.3f
		private const val LANES_TEXT_SIZE = 16f
		private const val MIN_LANES_DISTANCE_GAP = 50
		private const val LANE_SIZE = 34f
		private const val LANE_MARGIN = 2f
		private const val LANE_DELTA_RATIO = 0.6f
		private const val MIN_LANES_FIT = 0.7f
		private const val SEPARATOR = "  •  "
	}
}
