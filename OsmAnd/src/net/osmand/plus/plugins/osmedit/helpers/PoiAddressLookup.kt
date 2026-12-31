package net.osmand.plus.plugins.osmedit.helpers

import net.osmand.Location
import net.osmand.binary.GeocodingUtilities.GeocodingResult
import net.osmand.data.LatLon
import net.osmand.osm.edit.Entity
import net.osmand.plus.GeocodingLookupService.RoadsLookup
import net.osmand.plus.OsmandApplication

data class StreetCandidate(
	val name: String,
	val distanceMeters: Double,
	val houseNumber: String? = null
)

fun interface AddressLookup {
	fun lookup(entity: Entity, includeHouseNumber: Boolean, onResult: (List<StreetCandidate>) -> Unit)
}

class PoiAddressLookup(private val app: OsmandApplication) : AddressLookup {

	override fun lookup(entity: Entity, includeHouseNumber: Boolean, onResult: (List<StreetCandidate>) -> Unit) {
		val service = app.geocodingLookupService
		if (service == null) {
			app.runInUIThread { onResult(emptyList()) }
			return
		}
		val point = entity.latLon ?: LatLon(entity.latitude, entity.longitude)
		val location = Location("", point.latitude, point.longitude)
		service.findRoads(location, RoadsLookup.ADDRESS, false, null) { roads ->
			// Address readers belong to this lookup and must be used on the same worker.
			val candidates = findStreetCandidates(roads.orEmpty(), if (includeHouseNumber) service::findAddresses else null)
			app.runInUIThread { onResult(candidates) }
		}
	}

	companion object {
		private const val MIN_STREET_SEARCH_RADIUS_METERS = 25.0
		private const val MAX_EXTRA_STREET_DISTANCE_METERS = 10.0
		private const val MAX_STREET_DISTANCE_METERS = 150.0
		internal const val MAX_AUTO_FILL_DISTANCE_METERS = 50.0

		internal fun findStreetCandidates(
			roads: List<GeocodingResult>,
			findAddresses: ((List<GeocodingResult>) -> List<GeocodingResult>)? = null
		): List<StreetCandidate> {
			val streets = linkedMapOf<String, MutableList<GeocodingResult>>()
			for (road in roads.sortedBy { it.distance }) {
				// streetName can fall back to a route reference. Only use the original name tag.
				val name = road.point?.road?.name
				if (name.isNullOrBlank() || road.distance < 0) continue
				streets.getOrPut(name) { mutableListOf() }.add(road)
			}
			val nearest = streets.values.firstOrNull()?.first()?.distance ?: return emptyList()
			val radius = (nearest + MAX_EXTRA_STREET_DISTANCE_METERS)
				.coerceIn(MIN_STREET_SEARCH_RADIUS_METERS, MAX_STREET_DISTANCE_METERS)
			return streets.mapNotNull { (name, segments) ->
				val distance = segments.first().distance
				if (distance > radius) return@mapNotNull null
				// The geocoder prunes buildings relative to the closest one in each request.
				val number = findAddresses?.invoke(segments)?.let { getHouseNumber(name, it) }
				StreetCandidate(name, distance, number)
			}
		}

		private fun getHouseNumber(name: String, addresses: List<GeocodingResult>): String? {
			// If the closest building is uncertain, don't substitute a more distant one.
			val nearest = addresses.firstOrNull { it.building != null } ?: return null
			if (getRecordedNumber(name, nearest) == null) return null
			// Buildings can share one point on the map, and nothing tells which number is meant.
			return addresses.filter { it.building?.location == nearest.building.location }
				.mapNotNull { getRecordedNumber(name, it) }
				.distinct()
				.singleOrNull()
		}

		private fun getRecordedNumber(name: String, address: GeocodingResult): String? {
			val building = address.building ?: return null
			if (!isSameStreet(name, address.street?.name) || address.buildingInterpolation != null
				|| building.isInterpolation || building.latLon2 != null) {
				return null
			}
			return building.name.takeUnless { it.isNullOrBlank() }
		}

		// The address index appends the district to the road name, e.g. "Main Street (Old Town)".
		private fun isSameStreet(roadName: String, indexedName: String?): Boolean =
			indexedName == roadName ||
				indexedName != null && indexedName.startsWith("$roadName (") && indexedName.endsWith(")")
	}
}
