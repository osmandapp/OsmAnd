package net.osmand.shared.api

import okio.IOException

/**
 * Groups of online features whose traffic is counted and which can be switched off one by one.
 * A request that names no group is put into one by its URL, see [ofUrl].
 */
enum class DataUsageGroup(val id: String) {
	MAP_DOWNLOADS("map_downloads"),
	LIVE_UPDATES("live_updates"),
	ONLINE_MAPS("online_maps"),
	WEATHER("weather"),
	IMAGES("images"),
	WIKIPEDIA_TRAVEL("wikipedia_travel"),
	CLOUD("cloud"),
	ROUTING_SEARCH("routing_search"),
	OSM_CONTRIBUTIONS("osm_contributions"),
	LIVE_TRACKING("live_tracking"),
	OTHER("other");

	companion object {
		fun ofUrl(url: String?): DataUsageGroup {
			if (url == null) {
				return OTHER
			}
			val u = url.lowercase()
			return when {
				u.contains("/weather/") -> WEATHER
				u.contains("/userdata/") -> CLOUD
				u.contains("check_live") || u.contains("aosmc") || u.contains("osmlive") -> LIVE_UPDATES
				u.contains("/get_indexes") || u.contains("/download?") || u.contains("/download.php")
						|| u.contains("download.osmand.net") -> MAP_DOWNLOADS
				u.contains("wikimedia.org") || u.contains("/search/get-wiki") || u.contains("get-photos")
						|| u.contains("wiki_place")
						|| u.contains("mapillary") || u.contains("panoramax") -> IMAGES
				u.contains("wikipedia.org") || u.contains("wikivoyage") || u.contains("wikidata.org")
						|| u.contains("/travel?") -> WIKIPEDIA_TRAVEL
				u.contains("openstreetmap.org") -> OSM_CONTRIBUTIONS
				u.contains("nominatim") || u.contains("/routing/") -> ROUTING_SEARCH
				else -> OTHER
			}
		}

		fun ofId(id: String): DataUsageGroup? = entries.firstOrNull { it.id == id }
	}
}

/**
 * Receives every counted transfer and decides whether a group may go online.
 * Installed by the app into [NetworkAPI.trafficMeter]; without it nothing is counted or blocked.
 */
interface NetworkTrafficMeter {
	fun isAllowed(group: DataUsageGroup): Boolean

	fun onTraffic(group: DataUsageGroup, receivedBytes: Long, sentBytes: Long)
}

class DataUsageBlockedException(val group: DataUsageGroup) :
	IOException("Online access for '${group.id}' is turned off in Data usage settings")
