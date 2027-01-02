package net.osmand.plus.plugins.accessibility.walk

import net.osmand.PlatformUtil
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.data.TransportRoute
import net.osmand.data.TransportStop
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.util.MapUtils
import java.io.IOException

/**
 * Metro entrances and bus or tram stops near the user, told as a blind walker needs them, offline:
 * "Metro Pernety, exit 2, Rue Raymond Losserand, 2 o'clock, 15 m" and
 * "Bus stop Pernety, 3 o'clock, 10 m: line 59 towards Place d'Italie, line N63 towards Gare Montparnasse. Shelter."
 *
 * Entrances come from the points of interest, which keep their number (OSM ref) and name, usually the street one
 * comes out on; the station name, which the entrance does not carry, is taken from the nearest metro or train stop.
 * Bus stops come from the transport index, where each stop on one side of the street lists the lines serving it in
 * that direction only; the shelter and bench come from the platform point of interest next to it. Reads map files:
 * use it from the [WalkAssist] thread only.
 */
class TransitStops(private val app: OsmandApplication, private val wording: JunctionWording) {

	/** An entrance or a stop found; its sentence is completed with its position, which depends on the heading. */
	class Found(
		/** Identifies it, so that it is told once while the user stays near it. */
		val key: String,
		val lat: Double,
		val lon: Double,
		val distance: Double,
		val isEntrance: Boolean,
		/** Before the position: "Metro Pernety, exit 2, Rue Raymond Losserand". */
		val name: String,
		/** After the position, null if none: "line 59 towards Place d'Italie. Shelter." */
		val details: String?,
		/** Map name of a stop, to leave its point of interest out of other lists; null for an entrance. */
		val stopName: String?
	)

	/** Entrances and surface stops within [radius] metres, nearest first. */
	fun find(lat: Double, lon: Double, radius: Double): List<Found> {
		val stops = searchStops(lat, lon, maxOf(STATION_RADIUS, radius.toInt()))
		val pois = app.resourceManager.amenitySearcher.searchAmenities(BinaryMapIndexReader.ACCEPT_ALL_POI_TYPE_FILTER,
			MapUtils.calculateLatLonBbox(lat, lon, (radius + PLATFORM_RADIUS).toInt()), false, null, null)
		val result = mutableListOf<Found>()
		for (a in pois) {
			val l = a.location ?: continue
			if (a.subType != SUBWAY_ENTRANCE) {
				continue
			}
			val d = MapUtils.getDistance(lat, lon, l.latitude, l.longitude)
			if (d <= radius) {
				result.add(Found("entrance${a.id}", l.latitude, l.longitude, d, true, entranceName(a, stops), null, null))
			}
		}
		for (s in stops) {
			val l = s.location
			val d = MapUtils.getDistance(lat, lon, l.latitude, l.longitude)
			val lines = if (d <= radius) surfaceLines(s) else null
			if (lines != null) {
				result.add(Found("stop${s.id}", l.latitude, l.longitude, d, false, stopName(s),
					lines + platformFeatures(s, pois), s.name))
			}
		}
		return result.sortedBy { it.distance }
	}

	/** The full sentence, with the clock position relative to [heading] when known. */
	fun describe(f: Found, fromLat: Double, fromLon: Double, heading: Float?): String {
		var where = OsmAndFormatter.getFormattedDistance(f.distance.toFloat(), app)
		if (heading != null) {
			where = comma(wording.clockTowards(fromLat, fromLon, f.lat, f.lon, heading.toDouble()), where)
		}
		val head = comma(f.name, where)
		return if (f.details != null) app.getString(R.string.transit_with_details, head, f.details)
		else app.getString(R.string.transit_sentence, head)
	}

	private fun searchStops(lat: Double, lon: Double, radius: Int): List<TransportStop> {
		val box = MapUtils.calculateLatLonBbox(lat, lon, radius)
		return try {
			app.resourceManager.searchTransportSync(box.top, box.left, box.bottom, box.right, null)
		} catch (e: IOException) {
			LOG.error("Transport stops search failed", e)
			emptyList()
		}
	}

	/** "Metro Pernety, exit 2, Rue Raymond Losserand", each part left out when the map lacks it. */
	private fun entranceName(entrance: Amenity, stops: List<TransportStop>): String {
		val station = nearestStation(entrance.location, stops)
		var text = if (station != null) app.getString(R.string.transit_metro_station, localName(station))
		else app.getString(R.string.transit_metro_entrance)
		val ref = entrance.getAdditionalInfo("ref")
		if (!ref.isNullOrEmpty()) {
			text = comma(text, app.getString(R.string.transit_exit_ref, ref))
		}
		val name = entrance.getName(lang(), transliterate())
		if (!name.isNullOrEmpty()) {
			text = comma(text, name)
		}
		return text
	}

	/** The nearest metro or train stop within [STATION_RADIUS] of an entrance. */
	private fun nearestStation(l: LatLon, stops: List<TransportStop>): TransportStop? {
		return stops.filter { s -> s.routes?.any { it.type in STATION_TYPES } == true }
			.map { it to MapUtils.getDistance(l, it.location) }
			.filter { it.second <= STATION_RADIUS }
			.minByOrNull { it.second }?.first
	}

	/** "Bus stop Pernety", "Tram stop..." or "Stop..." when it serves both. */
	private fun stopName(stop: TransportStop): String {
		val types = stop.routes.orEmpty().map { it.type }
		val tram = "tram" in types
		val bus = types.any { it != "tram" && it in SURFACE_TYPES }
		val id = when {
			bus && tram -> R.string.transit_stop
			tram -> R.string.transit_tram_stop
			else -> R.string.transit_bus_stop
		}
		return app.getString(id, localName(stop))
	}

	/**
	 * "line 59 towards Place d'Italie; line N63 towards Gare Montparnasse", in the order of the line numbers, or null
	 * when no bus or tram serves this stop. The variants of a line going the same way to several ends are told
	 * together: "line 13 towards A or B".
	 */
	private fun surfaceLines(stop: TransportStop): String? {
		// Plain numbers first, in their order (58, 59, 88), then the others such as night lines (N63, N66)
		val routes = stop.routes.orEmpty().filter { it.type in SURFACE_TYPES && !it.ref.isNullOrEmpty() }
			.sortedWith(compareBy<TransportRoute>({ it.ref.toIntOrNull() == null }, { it.ref.toIntOrNull() ?: 0 }, { it.ref }))
		if (routes.isEmpty()) {
			return null
		}
		val towards = LinkedHashMap<String, LinkedHashSet<String>>()
		for (r in routes) {
			val ends = towards.getOrPut(r.ref) { LinkedHashSet() }
			destination(r)?.let { ends.add(it) }
		}
		return towards.entries.joinToString(app.getString(R.string.intersection_branch_separator)) { (ref, ends) ->
			if (ends.isEmpty()) app.getString(R.string.transit_line, ref)
			else app.getString(R.string.transit_line_towards, ref, ends.joinToString(app.getString(R.string.transit_or)))
		}
	}

	/**
	 * Where the line goes: the end given in its OSM name ("Bus 59 : Gare de Clamart → Place d'Italie"), the one shown on
	 * the bus; otherwise the name of its last stop.
	 */
	private fun destination(route: TransportRoute): String? {
		val name = route.name
		if (name != null) {
			for (arrow in ARROWS) {
				val end = name.substringAfterLast(arrow, "").trim()
				if (end.isNotEmpty()) {
					return end
				}
			}
		}
		return route.forwardStops.lastOrNull()?.name
	}

	/** ". Shelter, bench" from the platform next to the stop, or "" when it has neither or is not drawn. */
	private fun platformFeatures(stop: TransportStop, pois: List<Amenity>): String {
		val platform = pois.filter { it.subType == PLATFORM && it.location != null && it.name == stop.name }
			.map { it to MapUtils.getDistance(it.location, stop.location) }
			.filter { it.second <= PLATFORM_RADIUS }
			.minByOrNull { it.second }?.first ?: return ""
		// The map keeps yes/no tags as one key per value: "shelter_yes", "bench_no"
		val features = listOfNotNull(
			if (platform.getAdditionalInfo("shelter_yes") != null) app.getString(R.string.transit_shelter) else null,
			if (platform.getAdditionalInfo("bench_yes") != null) app.getString(R.string.transit_bench) else null)
		if (features.isEmpty()) {
			return ""
		}
		val list = features.reduce { first, second -> comma(first, second) }
		return ". " + list.replaceFirstChar { it.uppercase() }
	}

	private fun localName(stop: TransportStop): String {
		val local = stop.getName(lang())
		return if (!local.isNullOrEmpty()) local else stop.name ?: ""
	}

	private fun comma(a: String, b: String) = app.getString(R.string.ltr_or_rtl_combine_via_comma, a, b)

	private fun lang(): String = app.settings.MAP_PREFERRED_LOCALE.get()

	private fun transliterate(): Boolean = app.settings.MAP_TRANSLITERATE_NAMES.get()

	companion object {
		private val LOG = PlatformUtil.getLog(TransitStops::class.java)

		/** Points of interest of entrances, and of bus and tram stops, left out of the places told with them. */
		const val SUBWAY_ENTRANCE = "subway_entrance"
		val STOP_POI_TYPES = setOf("public_transport_platform", "public_transport_stop_position", "bus_stop", "tram_stop")

		private const val PLATFORM = "public_transport_platform"
		/** Metres: the station of an entrance is the nearest metro or train stop within this distance. */
		private const val STATION_RADIUS = 300
		/** Metres: the platform (shelter, bench) of a bus stop is the nearest one with its name within this distance. */
		private const val PLATFORM_RADIUS = 30.0
		/** Route types told as bus or tram stops; metro and train stops are underground or in stations. */
		private val SURFACE_TYPES = setOf("bus", "trolleybus", "share_taxi", "tram")
		private val STATION_TYPES = setOf("subway", "train", "light_rail", "monorail", "funicular")
		private val ARROWS = listOf("→", "=>", "->")
	}
}
