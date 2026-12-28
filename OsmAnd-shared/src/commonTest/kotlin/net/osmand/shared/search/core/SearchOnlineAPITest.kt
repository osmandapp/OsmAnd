package net.osmand.shared.search.core

import net.osmand.shared.binary.ObfConstants
import net.osmand.shared.data.KLatLon
import net.osmand.shared.osm.MapPoiTypes
import net.osmand.shared.osm.edit.EntityType
import net.osmand.shared.routing.RoutingTestFixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SearchOnlineAPITest {

	// a trimmed Nominatim jsonv2 answer: a named place with a known poi type and a nameless house
	private val answer = """
		[
		  {"place_id":1,"osm_type":"way","osm_id":5013364,"lat":"48.8582599","lon":"2.2945006",
		   "category":"man_made","type":"tower","name":"Eiffel Tower",
		   "display_name":"Eiffel Tower, 5, Avenue Anatole France, Paris, France",
		   "extratags":{"height":"330","fee":"yes"}},
		  {"place_id":2,"osm_type":"node","osm_id":42,"lat":"50.45","lon":"30.52",
		   "category":"place","type":"house","name":"",
		   "display_name":"10, Khreshchatyk Street, Kyiv, Ukraine"},
		  {"place_id":3,"osm_type":"node","osm_id":43,"lat":"bad","lon":"30.52","name":"broken"}
		]
	""".trimIndent()

	private fun poiTypes(): MapPoiTypes {
		val types = MapPoiTypes(RoutingTestFixtures.resource("poi_types.xml"))
		types.init()
		return types
	}

	@Test
	fun parsesPlacesInNominatimOrder() {
		val types = poiTypes()
		val amenities = SearchOnlineAPI.parseResults(answer, types)
		assertEquals(2, amenities.size, "the place without coordinates is skipped")

		val tower = amenities[0]
		assertEquals("Eiffel Tower", tower.getName())
		assertEquals(48.8582599, tower.getLocation()!!.latitude)
		assertEquals(ObfConstants.createMapObjectIdFromCleanOsmId(5013364, EntityType.WAY), tower.getId())
		assertEquals("tower", tower.getSubType())
		assertEquals(types.getPoiTypeByKey("tower")!!.getCategory(), tower.getType())
		assertEquals("330", tower.getAdditionalInfo("height"))
		assertEquals("Eiffel Tower, 5, Avenue Anatole France, Paris, France", tower.getAdditionalInfo("address"))

		val house = amenities[1]
		assertEquals("10, Khreshchatyk Street, Kyiv, Ukraine", house.getName(), "a nameless place takes its address")
		assertEquals(types.getOtherPoiCategory(), house.getType())
	}

	@Test
	fun urlEncodesQueryAndBiasesToLocation() {
		val url = SearchOnlineAPI.buildUrl("Хрещатик 10", "uk", KLatLon(50.45, 30.52))
		assertTrue(url.startsWith(SearchOnlineAPI.NOMINATIM_API + "?format=jsonv2"), url)
		assertTrue(url.contains("&q=%D0%A5%D1%80%D0%B5%D1%89%D0%B0%D1%82%D0%B8%D0%BA%2010"), url)
		assertTrue(url.contains("&accept-language=uk"), url)
		assertTrue(url.contains("&viewbox="), url)
		assertTrue(!url.contains("bounded"), "results are biased to the area, not limited to it: $url")
	}
}
