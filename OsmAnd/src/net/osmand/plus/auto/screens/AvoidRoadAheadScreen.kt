package net.osmand.plus.auto.screens

import androidx.car.app.CarContext
import androidx.car.app.model.Action
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.core.graphics.drawable.IconCompat
import net.osmand.binary.RouteDataObject
import net.osmand.data.LatLon
import net.osmand.plus.R
import net.osmand.plus.avoidroads.AvoidRoadInfo
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.utils.OsmAndFormatterParams
import net.osmand.router.RouteStretchesAhead
import net.osmand.util.MapUtils
import kotlin.math.max
import kotlin.math.roundToInt

class AvoidRoadAheadScreen(carContext: CarContext) : BaseAndroidAutoScreen(carContext) {

	private val avoidRoadsHelper = app.avoidSpecificRoads
	private lateinit var stretches: List<RouteStretchesAhead.Stretch>

	init {
		lifecycle.addObserver(this)
	}

	override fun onFirstGetTemplate() {
		super.onFirstGetTemplate()
		stretches = calculateStretches()
	}

	override fun getTemplate(): Template {
		val listBuilder = ItemList.Builder()
		val blocked = avoidRoadsHelper.impassableRoads.sortedBy { getDistanceTo(it) }.take(MAX_UNBLOCK_ROWS)
		for (stretch in stretches.take(contentLimit - blocked.size)) {
			listBuilder.addItem(
				Row.Builder()
					.setTitle(getBlockedRoadName(stretch))
					.addText(formatInterval(stretch.start, stretch.end))
					.setOnClickListener {
						avoidRoadsHelper.addImpassableRoad(null, getMiddlePoint(stretch), false, false, null)
						screenManager.popToRoot()
					}
					.build()
			)
		}
		val icon = CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_action_remove_dark)).build()
		for (road in blocked) {
			listBuilder.addItem(
				Row.Builder()
					.setTitle(app.getString(R.string.avoid_road_ahead_unblock, road.getName(app)))
					.addText(formatDistance(getDistanceTo(road)))
					.setImage(icon)
					.setOnClickListener {
						avoidRoadsHelper.removeImpassableRoad(road)
						app.routingHelper.onSettingsChanged(true)
						screenManager.popToRoot()
					}
					.build()
			)
		}
		listBuilder.setNoItemsMessage(app.getString(R.string.avoid_road_ahead_no_junctions))

		val header = Header.Builder()
			.setTitle(app.getString(R.string.avoid_road_ahead))
			.setStartHeaderAction(Action.BACK)
			.build()
		val listTemplate = ListTemplate.Builder()
			.setHeader(header)
			.setSingleList(listBuilder.build())
			.build()
		if (carContext.carAppApiLevel < MAP_WITH_CONTENT_API_LEVEL) {
			return listTemplate
		}
		return MapWithContentTemplate.Builder().setContentTemplate(listTemplate).build()
	}

	private fun calculateStretches(): List<RouteStretchesAhead.Stretch> {
		val routingHelper = app.routingHelper
		val route = routingHelper.route
		val index = max(0, route.currentRoute - 1)
		val location = routingHelper.lastProjection ?: routingHelper.lastFixedLocation
		if (location == null || index >= route.immutableAllSegments.size) {
			return emptyList()
		}
		val segments = route.getOriginalRoute(index, true) ?: return emptyList()
		val speed = routingHelper.lastFixedLocation?.speed ?: 0f
		val ahead = RouteStretchesAhead(segments)
		ahead.calculate(
			MapUtils.get31TileNumberX(location.longitude), MapUtils.get31TileNumberY(location.latitude),
			max(MIN_DISTANCE_TO_JUNCTION, speed * SECONDS_TO_REACT)
		)
		return ahead.stretches
	}

	private fun getBlockedRoadName(stretch: RouteStretchesAhead.Stretch): String {
		return stretch.parts
			.groupBy { getRoadName(it.road) }
			.maxByOrNull { (_, parts) -> parts.sumOf { it.distance } }!!.key
	}

	private fun getRoadName(road: RouteDataObject): String {
		val locale = app.settings.MAP_PREFERRED_LOCALE.get()
		val transliterate = app.settings.MAP_TRANSLITERATE_NAMES.get()
		return sequenceOf(
			road.getName(locale, transliterate),
			road.getRef(locale, transliterate, true),
			road.getDestinationName(locale, transliterate, true)
		).firstOrNull { !it.isNullOrEmpty() } ?: app.getString(R.string.shared_string_road)
	}

	private fun getMiddlePoint(stretch: RouteStretchesAhead.Stretch): LatLon {
		val part = stretch.middlePart
		return LatLon(MapUtils.get31LatitudeY(part.middleY31), MapUtils.get31LongitudeX(part.middleX31))
	}

	private fun getDistanceTo(road: AvoidRoadInfo): Double {
		return MapUtils.getDistance(app.mapViewTrackingUtilities.defaultLocation, road.latLon)
	}

	private fun formatInterval(start: Double, end: Double): String {
		val roundStart = round(start)
		val roundEnd = max(round(end), roundStart + ROUND_NEAR)
		val from = formatDistance(roundStart)
		val to = formatDistance(roundEnd)
		val unit = to.substringAfterLast(' ', "")
		val fromValue = if (unit.isNotEmpty() && from.endsWith(" $unit")) from.removeSuffix(" $unit") else from
		return app.getString(R.string.ltr_or_rtl_combine_via_dash, fromValue, to)
	}

	private fun round(distance: Double): Double {
		val step = if (distance < 1000) ROUND_NEAR else ROUND_FAR
		return (distance / step).roundToInt() * step
	}

	private fun formatDistance(distance: Double): String {
		return OsmAndFormatter.getFormattedDistance(round(distance).toFloat(), app, OsmAndFormatterParams.NO_TRAILING_ZEROS)
	}

	companion object {
		private const val MAP_WITH_CONTENT_API_LEVEL = 7
		private const val MAX_UNBLOCK_ROWS = 2
		private const val MIN_DISTANCE_TO_JUNCTION = 50.0
		private const val SECONDS_TO_REACT = 5.0
		private const val ROUND_NEAR = 50.0
		private const val ROUND_FAR = 100.0
	}
}
