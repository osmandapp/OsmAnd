package net.osmand.shared.search.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import net.osmand.shared.binary.ObfConstants
import net.osmand.shared.data.Amenity
import net.osmand.shared.data.KLatLon
import net.osmand.shared.extensions.currentTimeMillis
import net.osmand.shared.osm.MapPoiTypes
import net.osmand.shared.osm.edit.EntityType
import net.osmand.shared.search.SearchUICore.SearchResultMatcher
import net.osmand.shared.search.core.SearchCoreFactory.PREFERRED_POI_ZOOM
import net.osmand.shared.util.LoggerFactory
import net.osmand.shared.util.PlatformUtil
import kotlin.concurrent.Volatile
import kotlin.math.cos

/**
 * Online address and place search with Nominatim, for places the downloaded maps do not cover.
 * Runs only when the search types are set to [ObjectType.ONLINE_SEARCH].
 *
 * Based on `QuickSearchHelper.SearchOnlineApi` and `NominatimPoiFilter` of the Android app.
 */
class SearchOnlineAPI(
	private val poiTypes: MapPoiTypes,
	private val internetConnectionAvailable: () -> Boolean
) : SearchCoreFactory.SearchBaseAPI(ObjectType.ONLINE_SEARCH) {

	companion object {
		private val LOG = LoggerFactory.getLogger("SearchOnlineAPI")

		const val NOMINATIM_API = "https://nominatim.openstreetmap.org/search"
		const val SEARCH_ONLINE_API_PRIORITY = 500
		const val SEARCH_ONLINE_AMENITY_PRIORITY = 500.0
		private const val LIMIT = 50
		private const val MIN_QUERY_LENGTH = 3
		// Nominatim usage policy: an absolute maximum of 1 request per second
		private const val MIN_REQUEST_INTERVAL_MS = 1100L
		private const val WAIT_STEP_MS = 100L
		// the area the results are biased to (not bounded by), half size in meters
		private const val VIEWBOX_HALF_SIZE_M = 50_000.0
		private const val METERS_PER_DEGREE = 111_320.0
		private const val USER_AGENT = "OsmAnd (shared search)"

		@Volatile
		private var lastRequestTime = 0L

		private val json = Json { ignoreUnknownKeys = true }

		fun buildUrl(query: String, lang: String?, location: KLatLon?): String {
			val sb = StringBuilder(NOMINATIM_API)
			sb.append("?format=jsonv2&addressdetails=1&extratags=1&limit=").append(LIMIT)
			sb.append("&q=").append(encode(query))
			if (!lang.isNullOrEmpty()) {
				sb.append("&accept-language=").append(encode(lang))
			}
			if (location != null) {
				val dLat = VIEWBOX_HALF_SIZE_M / METERS_PER_DEGREE
				val cosLat = cos(location.latitude * kotlin.math.PI / 180).coerceAtLeast(0.01)
				val dLon = dLat / cosLat
				val left = (location.longitude - dLon).coerceIn(-180.0, 180.0)
				val right = (location.longitude + dLon).coerceIn(-180.0, 180.0)
				val top = (location.latitude + dLat).coerceIn(-85.0, 85.0)
				val bottom = (location.latitude - dLat).coerceIn(-85.0, 85.0)
				sb.append("&viewbox=").append("$left,$top,$right,$bottom")
			}
			return sb.toString()
		}

		/** The places of a Nominatim `jsonv2` answer as amenities, in the order Nominatim ranks them. */
		fun parseResults(response: String, poiTypes: MapPoiTypes): List<Amenity> {
			val places = json.parseToJsonElement(response) as? JsonArray ?: return emptyList()
			val result = ArrayList<Amenity>()
			for (element in places) {
				val place = element as? JsonObject ?: continue
				val amenity = parsePlace(place, poiTypes)
				if (amenity != null) {
					result.add(amenity)
				}
			}
			return result
		}

		private fun parsePlace(place: JsonObject, poiTypes: MapPoiTypes): Amenity? {
			val lat = place.string("lat")?.toDoubleOrNull() ?: return null
			val lon = place.string("lon")?.toDoubleOrNull() ?: return null
			val displayName = place.string("display_name")
			val name = place.string("name")?.takeIf { it.isNotEmpty() } ?: displayName ?: return null
			val amenity = Amenity()
			amenity.setLocation(lat, lon)
			amenity.setName(name)
			val osmId = place.string("osm_id")?.toLongOrNull()
			val osmType = when (place.string("osm_type")) {
				"node" -> EntityType.NODE
				"way" -> EntityType.WAY
				"relation" -> EntityType.RELATION
				else -> null
			}
			if (osmId != null && osmType != null) {
				amenity.setId(ObfConstants.createMapObjectIdFromCleanOsmId(osmId, osmType))
			}
			val subType = place.string("type")
			val poiType = subType?.let { poiTypes.getPoiTypeByKey(it) }
			amenity.setSubType(poiType?.getKeyName() ?: subType)
			amenity.setType(poiType?.getCategory() ?: poiTypes.getOtherPoiCategory())
			val info = LinkedHashMap<String, String>()
			(place["extratags"] as? JsonObject)?.forEach { (key, value) ->
				val v = (value as? JsonPrimitive)?.contentOrNull
				if (!v.isNullOrEmpty()) {
					info[key] = v
				}
			}
			if (displayName != null && displayName != name) {
				info["address"] = displayName
			}
			if (info.isNotEmpty()) {
				amenity.setAdditionalInfo(info)
			}
			return amenity
		}

		private fun JsonObject.string(key: String): String? =
			(this[key] as? JsonPrimitive)?.contentOrNull

		private fun encode(s: String): String {
			val sb = StringBuilder()
			for (b in s.encodeToByteArray()) {
				val c = b.toInt() and 0xFF
				if (c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code || c in '0'.code..'9'.code
					|| c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code) {
					sb.append(c.toChar())
				} else {
					sb.append('%').append(HEX[c shr 4]).append(HEX[c and 0x0F])
				}
			}
			return sb.toString()
		}

		private const val HEX = "0123456789ABCDEF"
	}

	@Volatile
	var lastError: String? = null
		private set

	override fun search(phrase: SearchPhrase, resultMatcher: SearchResultMatcher): Boolean {
		lastError = null
		val query = phrase.getFullSearchPhrase().trim()
		if (query.length < MIN_QUERY_LENGTH) {
			return true
		}
		if (!internetConnectionAvailable()) {
			lastError = "no_internet"
			return true
		}
		// typing starts a new search and cancels this one: wait out the interval, the last query is sent
		if (!waitForRequestSlot(resultMatcher)) {
			return false
		}
		val settings = phrase.getSettings()
		val url = buildUrl(query, settings?.getLang(), settings?.getOriginalLocation())
		val response = PlatformUtil.getNetworkAPI().sendGetRequest(url, userAgent = USER_AGENT)
		if (resultMatcher.isCancelled()) {
			return false
		}
		val body = response.response
		if (body == null) {
			lastError = response.error
			LOG.error("Online search failed: ${response.error}")
			return true
		}
		val amenities = try {
			parseResults(body, poiTypes)
		} catch (e: Exception) {
			lastError = e.message
			LOG.error("Online search: cannot parse the answer", e)
			return true
		}
		for (amenity in amenities) {
			if (resultMatcher.isCancelled()) {
				return false
			}
			val sr = SearchResult(phrase)
			sr.localeName = amenity.getName()
			sr.`object` = amenity
			sr.priority = SEARCH_ONLINE_AMENITY_PRIORITY
			sr.objectType = ObjectType.POI
			sr.location = amenity.getLocation()
			sr.preferredZoom = PREFERRED_POI_ZOOM
			resultMatcher.publish(sr)
		}
		return true
	}

	private fun waitForRequestSlot(resultMatcher: SearchResultMatcher): Boolean {
		runBlocking {
			while (currentTimeMillis() - lastRequestTime < MIN_REQUEST_INTERVAL_MS) {
				if (resultMatcher.isCancelled()) {
					return@runBlocking
				}
				delay(WAIT_STEP_MS)
			}
		}
		if (resultMatcher.isCancelled()) {
			return false
		}
		lastRequestTime = currentTimeMillis()
		return true
	}

	override fun getSearchPriority(p: SearchPhrase): Int {
		return if (p.hasCustomSearchType(ObjectType.ONLINE_SEARCH)) SEARCH_ONLINE_API_PRIORITY else -1
	}

	override fun isSearchMoreAvailable(phrase: SearchPhrase): Boolean = false
}
