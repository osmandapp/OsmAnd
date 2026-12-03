package net.osmand.plus.mapcontextmenu.controllers

import androidx.test.ext.junit.runners.AndroidJUnit4
import net.osmand.data.City
import net.osmand.data.City.CityType
import net.osmand.data.LatLon
import net.osmand.plus.search.MapObjectViewHolder
import net.osmand.plus.views.layers.POIMapLayer.SearchResultAmenity
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import net.osmand.test.common.AndroidTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The context menu and "What's here" name a settlement or area marker of search "Show on map"
 * as the result list names it (#25488: an Area result was called "City").
 */
@RunWith(AndroidJUnit4::class)
class SearchResultMarkerTypeTest : AndroidTest() {

	@Test
	fun markerTypeMatchesResultListForEveryCityType() {
		val mismatches = CityType.values().mapNotNull { type ->
			val city = City(type).apply {
				name = "Test"
				location = LatLon(50.25, 28.66)
			}
			val result = SearchResult().apply {
				objectType = getObjectType(type)
				`object` = city
				localeName = city.name
			}
			val listType = MapObjectViewHolder.getTypeName(app, city)
			val markerType = AmenityMenuController.getTypeStr(app, SearchResultAmenity(result))
			if (listType != markerType) "$type: list \"$listType\", marker \"$markerType\"" else null
		}
		assertEquals(emptyList<String>(), mismatches)
	}

	// as SpatialTextSearchAPI sets the type of a found City
	private fun getObjectType(type: CityType): ObjectType = when (type) {
		CityType.CITY, CityType.TOWN -> ObjectType.CITY
		CityType.POSTCODE -> ObjectType.POSTCODE
		CityType.BOUNDARY -> ObjectType.BOUNDARY
		else -> ObjectType.VILLAGE
	}
}
