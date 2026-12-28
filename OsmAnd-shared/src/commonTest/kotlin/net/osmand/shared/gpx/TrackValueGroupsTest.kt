package net.osmand.shared.gpx

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class TrackValueGroupsTest {

	private val xs = FloatArray(101) { it * 10f } // 0..1000 m every 10 m

	@Test
	fun rangesHaveRoundSteps() {
		val ys = DoubleArray(xs.size) { 95.0 + it * 0.2 } // 95..115
		val groups = assertNotNull(TrackValueGroups.ranges(xs, ys, "bpm", 0f))
		assertEquals(listOf("95–100 bpm", "100–105 bpm", "105–110 bpm", "110–115 bpm"), groups.groups.map { it.label })
		assertEquals(1000.0, groups.groups.sumOf { it.length }, 1e-6)
	}

	@Test
	fun slopeUsesFourPercentSteps() {
		val ys = DoubleArray(xs.size) { if (it < 50) 2.0 else 6.0 }
		val groups = assertNotNull(TrackValueGroups.slope(xs, ys, 0f))
		assertEquals("0…4%", groups.groupAt(100f).label)
		assertEquals("4…8%", groups.groupAt(900f).label)
		assertEquals(2, groups.runs().size)
	}

	@Test
	fun shortRunJoinsTheRunBeforeIt() {
		// a value crossing an edge for one point (5 m, less than 1% of 1000 m) must not make a stripe
		val xs = FloatArray(201) { it * 5f }
		val ys = DoubleArray(xs.size) { if (it == 80) 6.0 else 2.0 }
		val groups = assertNotNull(TrackValueGroups.slope(xs, ys, 0f))
		assertEquals(1, groups.runs().size)
	}

	@Test
	fun paletteHasHardStepsAtEdges() {
		val ys = DoubleArray(xs.size) { 95.0 + it * 0.2 }
		val groups = assertNotNull(TrackValueGroups.ranges(xs, ys, "", 0f))
		val palette = groups.toColorPalette()
		assertEquals(groups.groups[0].color, palette.getColorByValue(99.9))
		assertEquals(groups.groups[1].color, palette.getColorByValue(100.0))
	}

	@Test
	fun powerZonesUseFtp() {
		val ys = DoubleArray(xs.size) { if (it < 25) 100.0 else if (it < 50) 200.0 else 400.0 }
		val groups = assertNotNull(TrackValueGroups.powerZones(xs, ys, 250, IntArray(7) { it }, "W", 0f))
		assertEquals("1: < 138 W", groups.groupAt(100f).label)
		assertEquals("3: 188–225 W", groups.groupAt(300f).label)
		assertEquals("7: > 375 W", groups.groupAt(900f).label)
		assertEquals(500.0, groups.groups[6].length, 1e-6)
		assertEquals(6, groups.groups[6].color)
	}

	@Test
	fun flatValuesHaveNoGroups() {
		assertEquals(null, TrackValueGroups.ranges(xs, DoubleArray(xs.size) { 100.0 }, "", 0f))
	}
}
