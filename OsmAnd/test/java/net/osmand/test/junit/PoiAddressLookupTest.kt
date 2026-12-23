package net.osmand.test.junit

import net.osmand.binary.BinaryMapRouteReaderAdapter.RouteRegion
import net.osmand.binary.GeocodingUtilities.GeocodingResult
import net.osmand.binary.RouteDataObject
import net.osmand.data.Building
import net.osmand.data.LatLon
import net.osmand.data.Street
import net.osmand.plus.plugins.osmedit.helpers.PoiAddressLookup.Companion.findStreetCandidates
import net.osmand.plus.plugins.osmedit.helpers.StreetCandidate
import net.osmand.router.BinaryRoutePlanner.RouteSegmentPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PoiAddressLookupTest {

	@Test
	fun onlyNamedRoadsWithinReachAreOffered() {
		val roads = listOf(road(null, 1.0), road(" ", 2.0), road("Far", 171.5))
		assertTrue(findStreetCandidates(roads) { error("Unexpected address lookup") }.isEmpty())
	}

	@Test
	fun nearbyStreetsAndNearTiesIncludeTheBoundary() {
		val roads = listOf(road("A", 24.93), road("B", 25.07), road("C", 34.93), road("D", 34.94))
		assertEquals(listOf("A", "B", "C"), findStreetCandidates(roads).map { it.name })
		val close = listOf(road("A", 1.0), road("B", 25.0), road("C", 25.01))
		assertEquals(listOf("A", "B"), findStreetCandidates(close).map { it.name })
		val distant = listOf(road("A", 45.0), road("B", 50.0), road("C", 50.01))
		assertEquals(listOf("A", "B"), findStreetCandidates(distant).map { it.name })
	}

	@Test
	fun eachStreetUsesItsOwnAddressLookupAcrossSegments() {
		val first = road("A", 5.0)
		val second = road("A", 12.0)
		val other = road("B", 15.0)
		val groups = mutableListOf<List<GeocodingResult>>()
		val roads = listOf(first, second, other, road("C", 40.0))
		val candidates = findStreetCandidates(roads) { segments ->
			groups.add(segments)
			if (segments.first() == first) listOf(address("A", "133-137")) else listOf(address("B", "43a"))
		}
		assertEquals(listOf(listOf(first, second), listOf(other)), groups)
		assertEquals(listOf(StreetCandidate("A", 5.0, "133-137"), StreetCandidate("B", 15.0, "43a")), candidates)
		assertEquals(candidates.map { it.copy(houseNumber = null) }, findStreetCandidates(roads))
	}

	@Test
	fun uncertainNearestNumberDoesNotFallBackToAnotherBuilding() {
		val name = "Westbourne Grove Mews"
		val roads = listOf(road(name, 3.0))
		val uncertain = listOf(
			address("Westbourne Grove", "173"),
			address(name, "10").apply { buildingInterpolation = "14" },
			address(name, "43f").apply { building.latLon2 = LatLon(1.0, 2.0) },
			address(name, " ")
		)
		for (nearest in uncertain) {
			val result = findStreetCandidates(roads) { listOf(nearest, address(name, "99")) }
			assertNull(result.single().houseNumber)
		}
	}

	private fun road(name: String?, distance: Double): GeocodingResult {
		val region = RouteRegion().apply {
			initRouteEncodingRule(1, "name", "")
			initRouteEncodingRule(2, "ref", "")
		}
		val road = RouteDataObject(region, intArrayOf(if (name == null) 2 else 1), arrayOf(name ?: "A1"))
		road.pointsX = intArrayOf(0, 1)
		road.pointsY = intArrayOf(0, 1)
		return GeocodingResult().apply {
			streetName = name ?: "A1"
			searchPoint = LatLon(0.0, 0.0)
			point = RouteSegmentPoint(road, 0, distance * distance)
		}
	}

	private fun address(name: String, number: String) = GeocodingResult().apply {
		street = Street(null).apply { setName(name) }
		building = Building().apply { setName(number) }
	}
}
