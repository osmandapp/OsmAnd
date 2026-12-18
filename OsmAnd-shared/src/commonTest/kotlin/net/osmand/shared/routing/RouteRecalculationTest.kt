package net.osmand.shared.routing

import net.osmand.shared.binary.BinaryMapIndexReader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RouteRecalculationTest {
	@Test
	fun recalculateRoute81AtLastPointOfRoad() {
		val entry = RoutingTestFixtures.entries("test_routing.json").first { it.testName.startsWith("81.") }
		val params = LinkedHashMap(entry.params)
		val readers = mutableListOf<BinaryMapIndexReader>()
		try {
			readers.add(BinaryMapIndexReader(RoutingTestFixtures.resource("routing/${params.getValue("map")}")))
			readers.add(BinaryMapIndexReader(RoutingTestFixtures.resource("routing/Routing_test_archive.obf")))
			val config = RoutingTestFixtures.defaultBuilder()
				.build(params.getValue("vehicle"), RoutingTestFixtures.memoryLimits(), params)
			val planner = RoutePlannerFrontEnd()
			val context = planner.buildRoutingContext(config, readers, RouteCalculationMode.NORMAL)
			val route = planner.searchRoute(context, entry.startPoint, entry.endPoint, entry.transitPoints)
			assertTrue(route.isCorrect(), route.getError())

			val recalculation = planner.buildRoutingContext(config, readers, RouteCalculationMode.NORMAL)
			recalculation.previouslyCalculatedRoute = route.detailed
			val point = assertNotNull(planner.getRecalculationEnd(recalculation))
			val road = point.getRoad()
			val last = road.getPointsLength() - 1
			assertEquals(last, point.segStart.toInt())
			assertEquals(last - 1, point.segEnd.toInt())
			assertEquals(road.getPoint31XTile(last, last - 1), point.preciseX)
			assertEquals(road.getPoint31YTile(last, last - 1), point.preciseY)
		} finally {
			readers.forEach { it.close() }
		}
	}
}
