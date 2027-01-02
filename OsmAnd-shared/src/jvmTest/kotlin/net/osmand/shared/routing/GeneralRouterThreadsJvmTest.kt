package net.osmand.shared.routing

import net.osmand.shared.routing.GeneralRouter.RouteDataObjectAttribute
import net.osmand.shared.util.collections.KBitSet
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The routers built from one parent share its rules and its table of tag values, and have to read the
 * same values in several threads as in one. The java original has the same test, `GeneralRouterThreadsTest`.
 */
class GeneralRouterThreadsJvmTest {

	@Test
	fun testTagValuesOfOneThread() = checkTagValues(1)

	@Test
	fun testTagValuesOfSeveralThreads() = repeat(10) { checkTagValues(THREADS) }

	/** the routers meet the same new tag values at the same time, as routes over one map do */
	private fun checkTagValues(threads: Int) {
		val parent = GeneralRouter(GeneralRouterProfile.CAR, emptyMap())
		parent.getObjContext(RouteDataObjectAttribute.ROAD_SPEED).registerNewRule("\$maxweight", null)
		val idsByThread = inThreads(threads) {
			val router = parent.build(HashMap())
			IntArray(VALUES) { i ->
				val id = router.registerTagValueAttribute("maxweight", i.toString())
				assertEquals(i.toFloat(), speed(router, id), "maxweight=$i")
				id
			}
		}
		val router = parent.build(HashMap())
		for (i in 0 until VALUES) {
			for (ids in idsByThread) {
				assertEquals(i, ids[i], "id of maxweight=$i")
			}
			assertEquals(i.toFloat(), speed(router, i), "maxweight=$i")
		}
	}

	@Test
	fun testSharedRulesInSeveralThreads() {
		val parent = GeneralRouter(GeneralRouterProfile.CAR, emptyMap())
		val context = parent.getObjContext(RouteDataObjectAttribute.ROAD_SPEED)
		val both = context.registerNewRule("1", null)
		both.registerAndTagValueCondition("highway", "primary", false)
		both.registerAndTagValueCondition("toll", "yes", false)
		context.registerNewRule("\$maxweight", null).registerMaxExpression("\$maxweight", "2", null)
		val primary = parent.registerTagValueAttribute("highway", "primary")
		val toll = parent.registerTagValueAttribute("toll", "yes")
		val three = parent.registerTagValueAttribute("maxweight", "3")
		val four = parent.registerTagValueAttribute("maxweight", "4")
		inThreads(THREADS) {
			val router = parent.build(HashMap())
			repeat(200_000) {
				assertEquals(1f, speed(router, primary, toll))
				assertEquals(3f, speed(router, primary, three))
				assertEquals(4f, speed(router, toll, four))
			}
		}
	}

	private fun speed(router: GeneralRouter, vararg ids: Int): Float {
		val types = KBitSet()
		ids.forEach { types.set(it) }
		return router.getObjContext(RouteDataObjectAttribute.ROAD_SPEED).evaluateFloat(types, -1f)
	}

	private fun <T> inThreads(threads: Int, task: () -> T): List<T> {
		val pool = Executors.newFixedThreadPool(threads)
		try {
			val start = CyclicBarrier(threads)
			return List(threads) {
				pool.submit(Callable {
					start.await()
					task()
				})
			}.map { it.get() }
		} finally {
			pool.shutdownNow()
		}
	}

	companion object {
		private const val THREADS = 8
		private const val VALUES = 3000
	}
}
