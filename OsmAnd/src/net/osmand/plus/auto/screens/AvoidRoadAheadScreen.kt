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
import net.osmand.plus.R
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.utils.OsmAndFormatterParams
import net.osmand.router.RouteStretchesAhead
import net.osmand.util.MapUtils
import kotlin.math.max
import kotlin.math.roundToInt

class AvoidRoadAheadScreen(carContext: CarContext) : BaseAndroidAutoScreen(carContext) {

	private val blocker = app.avoidSpecificRoads.roadAheadBlocker
	private lateinit var ahead: RouteStretchesAhead

	init {
		lifecycle.addObserver(this)
	}

	override fun onFirstGetTemplate() {
		super.onFirstGetTemplate()
		ahead = blocker.calculateStretches()
	}

	override fun getTemplate(): Template {
		val listBuilder = ItemList.Builder()
		val blocked = blocker.blockedStretches.takeLast(MAX_UNBLOCK_ROWS)
		for (stretch in ahead.stretches.take(contentLimit - blocked.size)) {
			listBuilder.addItem(
				Row.Builder()
					.setTitle(getBlockedRoadName(stretch))
					.addText(formatInterval(stretch.start, stretch.end))
					.setOnClickListener {
						blocker.block(stretch)
						screenManager.popToRoot()
					}
					.build()
			)
		}
		val icon = CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_action_remove_dark)).build()
		for (stretch in blocked) {
			listBuilder.addItem(
				Row.Builder()
					.setTitle(app.getString(R.string.avoid_road_ahead_unblock, getBlockedRoadName(stretch)))
					.addText(formatDistance(getDistanceTo(stretch)))
					.setImage(icon)
					.setOnClickListener {
						blocker.unblock(stretch)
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

	private fun getDistanceTo(stretch: RouteStretchesAhead.Stretch): Double {
		val location = app.mapViewTrackingUtilities.defaultLocation
		return stretch.parts.minOf {
			MapUtils.getDistance(
				location, MapUtils.get31LatitudeY(it.middleY31), MapUtils.get31LongitudeX(it.middleX31)
			)
		}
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
		private const val ROUND_NEAR = 50.0
		private const val ROUND_FAR = 100.0
	}
}
