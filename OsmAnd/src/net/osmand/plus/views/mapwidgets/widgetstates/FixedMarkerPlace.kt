package net.osmand.plus.views.mapwidgets.widgetstates

import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.util.Algorithms
import net.osmand.util.MapUtils
import org.json.JSONException
import org.json.JSONObject

data class FixedMarkerPlace(
	val latitude: Double,
	val longitude: Double,
	val name: String,
	val favoriteKey: String? = null
) {

	constructor(app: OsmandApplication, point: FavouritePoint) :
			this(point.latitude, point.longitude, point.getDisplayName(app), point.key)

	val latLon: LatLon
		get() = LatLon(latitude, longitude)

	fun findFavorite(app: OsmandApplication): FavouritePoint? {
		if (favoriteKey == null) {
			return null
		}
		val points = app.favoritesHelper.favouritePoints
		return points.firstOrNull { it.key == favoriteKey }
			?: points.firstOrNull { MapUtils.areLatLonEqual(latitude, longitude, it.latitude, it.longitude) }
	}

	fun toJson(): String {
		val json = JSONObject()
		json.put(LATITUDE, latitude)
		json.put(LONGITUDE, longitude)
		json.put(NAME, name)
		json.putOpt(FAVORITE, favoriteKey)
		return json.toString()
	}

	companion object {
		private const val LATITUDE = "lat"
		private const val LONGITUDE = "lon"
		private const val NAME = "name"
		private const val FAVORITE = "favorite"

		fun fromJson(value: String?): FixedMarkerPlace? {
			if (Algorithms.isEmpty(value)) {
				return null
			}
			return try {
				val json = JSONObject(value!!)
				FixedMarkerPlace(
					json.getDouble(LATITUDE),
					json.getDouble(LONGITUDE),
					json.optString(NAME),
					if (json.has(FAVORITE)) json.getString(FAVORITE) else null
				)
			} catch (e: JSONException) {
				null
			}
		}
	}
}
