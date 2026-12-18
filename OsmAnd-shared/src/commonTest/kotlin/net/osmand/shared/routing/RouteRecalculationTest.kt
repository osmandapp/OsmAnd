package net.osmand.shared.routing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class RouteRecalculationTest {
	@Test
	fun reverseTwoPointRoadStartsAtTheLastPoint() {
		val road = RouteDataObject(RouteRegion()).apply {
			pointsX = intArrayOf(100, 120)
			pointsY = intArrayOf(500, 460)
		}
		val planner = RoutePlannerFrontEnd()
		val config = RoutingConfiguration().apply { recalculateDistance = 100f }
		val context = planner.buildRoutingContext(config, emptyList(), RouteCalculationMode.NORMAL)
		context.previouslyCalculatedRoute = listOf(RouteSegmentResult(road, 1, 0).apply { setDistance(101f) })

		val point = assertNotNull(planner.getRecalculationEnd(context))
		assertEquals(1, point.segStart.toInt())
		assertEquals(0, point.segEnd.toInt())
		assertEquals(110, point.preciseX)
		assertEquals(480, point.preciseY)
	}
}
