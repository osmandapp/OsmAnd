package net.osmand.shared.routing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class LaneSeparatorsTest {

	private fun solid(lanes: String, turnLanes: String, changeLanes: String): List<Boolean> {
		val values = TurnType.lanesFromString(lanes)
		val separators = assertNotNull(LaneSeparators.create(values, turnLanes, changeLanes))
		return (0 until values!!.size - 1).map { separators.isSolid(it) }
	}

	@Test
	fun exitLaneBehindSolidLine() {
		assertEquals(listOf(false, true),
			solid("C|C|+TSLR", "through|through|slight_right", "yes|not_right|not_left"))
	}

	@Test
	fun oneSidedLineFollowsHighlightedLanes() {
		assertEquals(listOf(false), solid("C|+TR", "through|right", "yes|not_left"))
		assertEquals(listOf(true), solid("+C|TR", "through|right", "yes|not_left"))
		assertEquals(listOf(false), solid("+C|+C", "through|through", "yes|not_left"))
	}

	@Test
	fun lanesWithoutMatchingDataHaveNoSeparators() {
		val lanes = TurnType.lanesFromString("C|+TR")
		assertNull(LaneSeparators.create(lanes, "through|right", null))
		assertNull(LaneSeparators.create(lanes, null, "no|no"))
		assertNull(LaneSeparators.create(lanes, "through|right", "no|no|no"))
		assertNull(LaneSeparators.create(lanes, "through|through|right", "no|no"))
		assertNull(LaneSeparators.create(null, "through|right", "no|no"))
	}
}
