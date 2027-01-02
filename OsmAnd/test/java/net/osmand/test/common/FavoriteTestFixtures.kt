package net.osmand.test.common

import net.osmand.data.FavouritePoint
import net.osmand.plus.myplaces.favorites.FavouritesHelper
import net.osmand.plus.myplaces.favorites.add.AddFavoriteOptions

fun addTestFavorite(
	helper: FavouritesHelper,
	name: String,
	category: String,
	latitude: Double = 50.0
): FavouritePoint {
	val point = FavouritePoint(latitude, 30.0, name, category)
	point.altitude = 10.0
	helper.addFavourite(point, AddFavoriteOptions().setSortAndSave(false).setLookupAddress(false))
	return point
}
