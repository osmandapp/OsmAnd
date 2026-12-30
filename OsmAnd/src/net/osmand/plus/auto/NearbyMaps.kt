package net.osmand.plus.auto

import net.osmand.data.LatLon
import net.osmand.map.WorldRegion
import net.osmand.util.MapUtils
import java.io.IOException

/**
 * The regions around a location: the region and the country it is in, the closest other region and the
 * closest other countries. In the big federations a state is taken for a country.
 */
class NearbyMaps(
	val region: WorldRegion?,
	val country: WorldRegion?,
	val nearbyRegion: WorldRegion?,
	val nearbyCountries: List<WorldRegion>
) {
	companion object {
		private val RADIUSES_KM = intArrayOf(15, 40, 80, 150, 250)
		private const val DIRECTIONS = 12
		private const val MAX_COUNTRIES = 3

		val EMPTY = NearbyMaps(null, null, null, emptyList())

		@Throws(IOException::class)
		fun find(downloads: CarMapDownloads, location: LatLon): NearbyMaps {
			val region = downloads.getSmallestRegionAt(location)
			val country = region?.let { downloads.getCountry(it) }
			var nearbyRegion: WorldRegion? = null
			val countries = LinkedHashSet<WorldRegion>()
			for (radius in RADIUSES_KM) {
				for (direction in 0 until DIRECTIONS) {
					val point = MapUtils.rhumbDestinationPoint(location, radius * 1000.0, direction * 360.0 / DIRECTIONS)
					val other = downloads.getSmallestRegionAt(point) ?: continue
					val otherCountry = downloads.getCountry(other)
					if (otherCountry == country) {
						if (nearbyRegion == null && other != region) {
							nearbyRegion = other
						}
					} else if (otherCountry != null && countries.size < MAX_COUNTRIES) {
						countries.add(otherCountry)
					}
				}
				if (nearbyRegion != null && countries.size == MAX_COUNTRIES) {
					break
				}
			}
			return NearbyMaps(region, country, nearbyRegion, countries.toList())
		}
	}
}
