package net.osmand.plus.plugins.accessibility.walk

import net.osmand.binary.BinaryMapIndexReader
import net.osmand.data.Amenity
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.router.junction.FreeWalkJunctions
import net.osmand.util.MapUtils

/**
 * What is around a user without route or track: the nearest junction, the nearest metro entrance and bus stop, and
 * the nearest places. Reads map files: use it from the [WalkAssist] thread only.
 */
class Surroundings(
	private val app: OsmandApplication,
	private val junctions: FreeWalkJunctions,
	private val wording: JunctionWording,
	private val transitStops: TransitStops
) {

	/** The sentences, empty when nothing is found; [heading] in degrees gives the clock positions. */
	fun describe(lat: Double, lon: Double, heading: Float?): String {
		val parts = mutableListOf<String>()
		if (heading != null) {
			junctions.findNearest(lat, lon, heading.toDouble(), NEAREST_JUNCTION_MAX_DISTANCE)?.let {
				parts.add(wording.describeNearest(it, lat, lon, heading.toDouble()))
			}
		}
		// The nearest metro entrance and bus stop, with their exit number or lines, which the list of places lacks
		val transit = transitStops.find(lat, lon, PLACES_RADIUS)
		val told = listOfNotNull(transit.firstOrNull { it.isEntrance }, transit.firstOrNull { !it.isEntrance })
		told.mapTo(parts) { transitStops.describe(it, lat, lon, heading) }
		describePlaces(lat, lon, heading, told.mapNotNull { it.stopName }.toSet())?.let { parts.add(it) }
		return parts.joinToString(" ")
	}

	/** The nearest points of interest: "Around: bakery, 2 o'clock, 15 m; bus stop, Mairie, 10 o'clock, 30 m." */
	private fun describePlaces(lat: Double, lon: Double, heading: Float?, stopNames: Set<String>): String? {
		val found = app.resourceManager.amenitySearcher.searchAmenities(BinaryMapIndexReader.ACCEPT_ALL_POI_TYPE_FILTER,
			MapUtils.calculateLatLonBbox(lat, lon, PLACES_RADIUS.toInt()), false, null, null)
		val near = found.filter { isPlace(it, stopNames) }
			.map { it to MapUtils.getDistance(lat, lon, it.location.latitude, it.location.longitude) }
			.filter { it.second <= PLACES_RADIUS }
			.sortedBy { it.second }
			.take(PLACES_MAX)
		if (near.isEmpty()) {
			return null
		}
		val lang = app.settings.MAP_PREFERRED_LOCALE.get()
		val transliterate = app.settings.MAP_TRANSLITERATE_NAMES.get()
		val list = near.joinToString(app.getString(R.string.intersection_branch_separator)) { (a, distance) ->
			var what = app.poiTypes.getAnyPoiTypeByKey(a.subType)?.translation ?: a.subType
			val name = a.getName(lang, transliterate)
			if (!name.isNullOrEmpty() && !name.equals(what, ignoreCase = true)) {
				what = comma(what, name)
			}
			var where = OsmAndFormatter.getFormattedDistance(distance.toFloat(), app)
			if (heading != null) {
				val l = a.location
				where = comma(wording.clockTowards(lat, lon, l.latitude, l.longitude, heading.toDouble()), where)
			}
			comma(what, where)
		}
		return app.getString(R.string.places_around, list)
	}

	/** Wikipedia articles, route points and towns are not places one walks by; stops are told with their lines. */
	private fun isPlace(a: Amenity, stopNames: Set<String>): Boolean {
		val type = a.type ?: return false
		return a.location != null && !type.isWiki && !a.isRoutePoint && type.keyName != "administrative"
				&& a.subType != TransitStops.SUBWAY_ENTRANCE
				&& !(a.subType in TransitStops.STOP_POI_TYPES && a.name in stopNames)
	}

	private fun comma(a: String, b: String) = app.getString(R.string.ltr_or_rtl_combine_via_comma, a, b)

	private companion object {
		/** Metres: farthest junction given as the nearest one around the user. */
		const val NEAREST_JUNCTION_MAX_DISTANCE = 150.0
		/** Metres: places are searched within this distance. */
		const val PLACES_RADIUS = 50.0
		/** Number of nearest places given, so that the sentence stays short. */
		const val PLACES_MAX = 5
	}
}
