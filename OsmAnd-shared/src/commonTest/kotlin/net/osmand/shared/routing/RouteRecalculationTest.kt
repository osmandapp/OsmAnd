package net.osmand.shared.routing

import net.osmand.shared.binary.BinaryMapIndexReader
import net.osmand.shared.util.KMapUtils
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

	@Test
	fun recalculateRoute100FromEarlierPointOnJoinRoadDoesNotDuplicateSegment() {
		runRecalculationTest("100.") { planner, config, entry, readers, initial ->
			val joinSeg = assertNotNull(findJoinSegment(initial.detailed, config.recalculateDistance))
			assertTrue(joinSeg.getStartPointIndex() > joinSeg.getEndPointIndex())
			val earlierIndex = joinSeg.getStartPointIndex() + 1
			assertTrue(earlierIndex < joinSeg.getObject().getPointsLength())

			val recalcCtx = planner.buildRoutingContext(config, readers, RouteCalculationMode.NORMAL)
			recalcCtx.leftSideNavigation = false
			recalcCtx.previouslyCalculatedRoute = initial.detailed
			val recalculated = planner.searchRoute(recalcCtx, joinSeg.getPoint(earlierIndex), entry.endPoint, entry.transitPoints)
			assertTrue(recalculated.isCorrect(), recalculated.getError())
			assertContinuous(recalculated.detailed, entry.testName)
		}
	}

	@Test
	fun recalculateRoute87ForwardMergeOnJoinRoadDoesNotDuplicateSegment() {
		runRecalculationTest("87.") { planner, config, entry, readers, initial ->
			assertTrue(initial.detailed.size > ROUTE_87_JOIN_INDEX)
			val remaining = initial.detailed.subList(ROUTE_87_JOIN_INDEX, initial.detailed.size)
			val start = initial.detailed[ROUTE_87_JOIN_INDEX].getStartPoint()

			val recalcCtx = planner.buildRoutingContext(config, readers, RouteCalculationMode.NORMAL)
			recalcCtx.leftSideNavigation = false
			recalcCtx.previouslyCalculatedRoute = remaining
			val recalculated = planner.searchRoute(recalcCtx, start, entry.endPoint, entry.transitPoints)
			assertTrue(recalculated.isCorrect(), recalculated.getError())
			assertContinuous(recalculated.detailed, entry.testName)
		}
	}

	private fun runRecalculationTest(
		prefix: String,
		check: (RoutePlannerFrontEnd, RoutingConfiguration, RoutingTestFixtures.Entry, List<BinaryMapIndexReader>, RouteCalcResult) -> Unit
	) {
		val entry = RoutingTestFixtures.entries("test_routing.json").first { it.testName.startsWith(prefix) }
		val params = LinkedHashMap(entry.params)
		val readers = mutableListOf<BinaryMapIndexReader>()
		try {
			readers.add(BinaryMapIndexReader(RoutingTestFixtures.resource("routing/${params.getValue("map")}")))
			readers.add(BinaryMapIndexReader(RoutingTestFixtures.resource("routing/Routing_test_archive.obf")))
			val config = RoutingTestFixtures.defaultBuilder()
				.build(params.getValue("vehicle"), RoutingTestFixtures.memoryLimits(), params)
			val planner = RoutePlannerFrontEnd()
			val initialCtx = planner.buildRoutingContext(config, readers, RouteCalculationMode.NORMAL)
			initialCtx.leftSideNavigation = false
			val initial = planner.searchRoute(initialCtx, entry.startPoint, entry.endPoint, entry.transitPoints)
			assertTrue(initial.isCorrect(), initial.getError())
			check(planner, config, entry, readers, initial)
		} finally {
			readers.forEach { it.close() }
		}
	}

	private fun findJoinSegment(segments: List<RouteSegmentResult>, recalculateDistance: Float): RouteSegmentResult? {
		var threshold = 0f
		for (seg in segments) {
			threshold += seg.getDistance()
			if (threshold > recalculateDistance) {
				return seg
			}
		}
		return null
	}

	private fun assertContinuous(segments: List<RouteSegmentResult>, testName: String) {
		assertTrue(segments.isNotEmpty(), "Route is empty for $testName")
		var prev: RouteSegmentResult? = null
		for (i in segments.indices) {
			val curr = segments[i]
			if (prev != null) {
				val gap = KMapUtils.getDistance(prev.getEndPoint(), curr.getStartPoint())
				assertTrue(
					gap <= MAX_CONTINUITY_GAP_METERS,
					"Discontinuity of $gap m between segment ${i - 1} (${formatEdge(prev)}) and $i " +
						"(${formatEdge(curr)}) in $testName"
				)
			}
			prev = curr
		}
	}

	private fun formatEdge(seg: RouteSegmentResult): String =
		"${seg.getObject().getId()}:${seg.getStartPointIndex()}->${seg.getEndPointIndex()}"

	private companion object {
		const val MAX_CONTINUITY_GAP_METERS = 0.01
		const val ROUTE_87_JOIN_INDEX = 51
	}
}
