package net.osmand.plus.auto

import android.text.SpannableString
import android.text.Spanned
import androidx.car.app.model.CarIcon
import androidx.car.app.model.DistanceSpan
import androidx.car.app.model.Row
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.data.SpecialPointType
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.views.PointImageUtils
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils

class HomeWorkPoints(private val app: OsmandApplication) {

	fun getPoints(): List<FavouritePoint> {
		return listOf(SpecialPointType.HOME, SpecialPointType.WORK)
			.mapNotNull { app.favoritesHelper.getSpecialPoint(it) }
	}

	fun getDestination(): FavouritePoint? {
		val location = app.locationProvider.lastKnownLocation
		val points = getPoints()
		val destination = points.firstOrNull { point ->
			location == null || MapUtils.getDistance(
				point.latitude, point.longitude, location.latitude, location.longitude) >= NEARBY_DISTANCE_M
		} ?: points.firstOrNull()
		if (app.favoritesHelper.isFavoritesLoaded) {
			val typeName = destination?.specialPointType?.getName().orEmpty()
			if (app.settings.AA_LAST_DESTINATION_TYPE.get() != typeName) {
				app.settings.AA_LAST_DESTINATION_TYPE.set(typeName)
			}
		}
		return destination
	}

	fun getExpectedType(): SpecialPointType? {
		return if (app.favoritesHelper.isFavoritesLoaded) null
		else SpecialPointType.getByName(app.settings.AA_LAST_DESTINATION_TYPE.get())
	}

	fun createExpectedRow(type: SpecialPointType, onClick: () -> Unit): Row {
		val point = FavouritePoint(0.0, 0.0, type.getName(), type.category)
		point.specialPointType = type
		return Row.Builder()
			.setTitle(type.getHumanString(app))
			.setImage(createIcon(point))
			.setBrowsable(true)
			.setOnClickListener { onClick() }
			.build()
	}

	fun createRow(point: FavouritePoint, onClick: () -> Unit): Row {
		val location = app.mapViewTrackingUtilities.defaultLocation
		val distance = MapUtils.getDistance(
			point.latitude, point.longitude, location.latitude, location.longitude)
		val title = SpannableString("${point.getDisplayName(app)} •  ")
		title.setSpan(
			DistanceSpan.create(TripUtils.getDistance(app, distance)),
			title.length - 1, title.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
		return Row.Builder()
			.setTitle(title)
			.setImage(createIcon(point))
			.setOnClickListener { onClick() }
			.build()
	}

	private fun createIcon(point: FavouritePoint): CarIcon {
		val color = app.favoritesHelper.getColorWithCategory(
			point, ContextCompat.getColor(app, R.color.color_favorite))
		val drawable = PointImageUtils.getFromPoint(app, color, false, point)
		return CarIcon.Builder(
			IconCompat.createWithBitmap(AndroidUtils.drawableToBitmap(drawable))).build()
	}

	fun createSearchResult(point: FavouritePoint): SearchResult {
		val result = SearchResult()
		result.location = LatLon(point.latitude, point.longitude)
		result.objectType = ObjectType.FAVORITE
		result.`object` = point
		result.localeName = point.address
		return result
	}

	companion object {
		private const val NEARBY_DISTANCE_M = 500
	}
}
