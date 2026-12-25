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

class PoiAddressLookup(private val app: OsmandApplication) {

	fun lookup(entity: Entity, includeHouseNumber: Boolean, onResult: (List<StreetCandidate>) -> Unit) {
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
		private const val NEARBY_STREET_RADIUS_METERS = 25.0
		private const val MAX_DISTANCE_GAP_METERS = 10.0
		private const val MAX_STREET_DISTANCE_METERS = 50.0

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
			val radius = (nearest + MAX_DISTANCE_GAP_METERS).coerceIn(NEARBY_STREET_RADIUS_METERS, MAX_STREET_DISTANCE_METERS)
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
			val address = addresses.firstOrNull { it.building != null } ?: return null
			val building = address.building
			if (address.street?.name != name || address.buildingInterpolation != null
				|| building.isInterpolation || building.latLon2 != null) {
				return null
			}
			return building.name.takeUnless { it.isNullOrBlank() }
		}
	}
}
