package net.osmand.plus.plugins.accessibility.walk

import net.osmand.binary.BinaryMapIndexReader
import net.osmand.binary.RouteDataObject
import net.osmand.data.QuadRect
import net.osmand.plus.OsmandApplication
import net.osmand.plus.resources.ResourceManager.BinaryMapReaderResourceType
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.router.RoutePlannerFrontEnd
import net.osmand.router.RoutingConfiguration.RoutingMemoryLimits
import net.osmand.router.RoutingContext
import net.osmand.router.junction.RoadNetwork
import net.osmand.shared.routing.GeneralRouterProfile
import net.osmand.util.MapUtils

/**
 * The roads of the offline maps a pedestrian may use, with their names in the language chosen for the map, for the
 * junction finders. Reads map files: use it from the
 * [WalkAssist] thread only.
 *
 * @param surroundings areas read to keep the unnamed service roads worth telling
 */
class PedestrianRoads(
	private val app: OsmandApplication,
	private val surroundings: MapAreas
) : RoadNetwork.Source {

	/** A routing context of the walking profile, so that only the roads a pedestrian may use are loaded. */
	override fun createContext(bbox: QuadRect): RoutingContext? {
		val left = MapUtils.get31TileNumberX(bbox.left)
		val right = MapUtils.get31TileNumberX(bbox.right)
		val top = MapUtils.get31TileNumberY(bbox.top)
		val bottom = MapUtils.get31TileNumberY(bbox.bottom)
		val readers = app.resourceManager.fileReaders.mapNotNull { resource ->
			val shallow = if (resource.isClosed) null else resource.shallowReader
			if (shallow != null && shallow.containsRouteData(left, top, right, bottom, ROUTE_DATA_ZOOM)) {
				resource.getReader(BinaryMapReaderResourceType.WALK_ASSIST)
			} else {
				null
			}
		}
		if (readers.isEmpty()) {
			return null
		}
		val config = app.getRoutingConfigForMode(ApplicationMode.PEDESTRIAN)
			.build(GeneralRouterProfile.PEDESTRIAN.name.lowercase(), RoutingMemoryLimits(MEMORY_LIMIT_MB, MEMORY_LIMIT_MB))
		config.routeCalculationTime = System.currentTimeMillis()
		return RoutePlannerFrontEnd().buildRoutingContext(config, null, readers.toTypedArray<BinaryMapIndexReader>())
	}

	/** An unnamed service road is kept when it leads to a car park or runs inside grounds like a park or a school. */
	override fun keepServiceRoad(road: RouteDataObject): Boolean {
		val n = road.pointsLength
		return intArrayOf(0, n / 2, n - 1).any { i ->
			val lat = MapUtils.get31LatitudeY(road.getPoint31YTile(i))
			val lon = MapUtils.get31LongitudeX(road.getPoint31XTile(i))
			surroundings.at(lat, lon).any { it.kind.value == PARKING || it.kind.value in GROUNDS }
		}
	}

	override fun getName(road: RouteDataObject): String? =
		road.getName(app.settings.MAP_PREFERRED_LOCALE.get(), app.settings.MAP_TRANSLITERATE_NAMES.get())

	override fun getRef(road: RouteDataObject): String? =
		road.getRef(app.settings.MAP_PREFERRED_LOCALE.get(), app.settings.MAP_TRANSLITERATE_NAMES.get(), false)

	companion object {
		const val PARKING = "parking"

		/** Enclosed grounds: an unnamed way inside is one of their alleys. */
		val GROUNDS = setOf("park", "garden", "sports_centre", "cemetery", "grave_yard", "university", "college",
			"school", "hospital", "zoo", "theme_park")

		/** Zoom at which the maps are asked whether they have roads in an area. */
		private const val ROUTE_DATA_ZOOM = 15
		/** Megabytes: a window of one kilometre of roads needs much less than a route calculation. */
		private const val MEMORY_LIMIT_MB = 30
	}
}
