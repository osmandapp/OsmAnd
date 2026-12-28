package net.osmand.shared.power

import net.osmand.shared.gpx.PointAttributes
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PowerAccumulatorTest {

	@Test
	fun steadyPowerGivesTheSameAverageAndNormalizedPower() {
		val power = accumulate(List(121) { 200.0 })
		assertEquals(200.0, power.average!!, 1e-6)
		assertEquals(200.0, power.normalized!!, 1e-6)
		assertEquals(200.0, power.recent!!, 1e-6)
	}

	@Test
	fun intervalsMatchDirectCalculation() {
		val watts = List(1801) { if (it / 120 % 2 == 0) 120.0 else 300.0 + it % 7 }
		val power = accumulate(watts)
		val closed = watts.dropLast(1)
		val expected = closed.windowed(30).map { it.average().pow(4) }.average().pow(0.25)
		assertEquals(closed.average(), power.average!!, 1e-6)
		assertEquals(expected, power.normalized!!, 1e-6)
		assertEquals(306.0, power.max!!, 1e-6)
	}

	@Test
	fun normalizedPowerNeedsThirtySeconds() {
		assertNull(accumulate(List(30) { 200.0 }).normalized)
	}

	@Test
	fun severalValuesPerSecondCountAsOneSecond() {
		val power = PowerAccumulator()
		for (i in 0..40) {
			power.add(i * 250L, if (i % 4 < 2) 100.0 else 300.0)
		}
		assertEquals(200.0, power.average!!, 1e-6)
	}

	@Test
	fun longGapIsNotCounted() {
		val power = PowerAccumulator()
		for (i in 0L..9L) power.add(i * 1000, 100.0)
		for (i in 600L..610L) power.add(i * 1000, 300.0)
		assertEquals(200.0, power.average!!, 1e-6)
	}

	@Test
	fun averageOfLastSecondsUsesOnlyThatInterval() {
		val power = accumulate(List(101) { it.toDouble() })
		assertEquals(98.0, power.getAverage(3)!!, 1e-6)
		assertEquals(94.5, power.getAverage(10)!!, 1e-6)
		assertEquals(49.5, power.getAverage(3600)!!, 1e-6)
	}

	@Test
	fun averageOfLastSecondsSkipsValuesBeforeGap() {
		val power = PowerAccumulator()
		for (i in 0L..9L) power.add(i * 1000, 100.0)
		for (i in 600L..603L) power.add(i * 1000, 300.0)
		assertEquals(300.0, power.getAverage(30)!!, 1e-6)
	}

	@Test
	fun trackSummaryMatchesKnownRide() {
		val points = List(3601) { i ->
			PointAttributes(0f, if (i == 0) 0f else 1f, i == 0, i == 3600).apply { bikePower = 250f }
		}
		val summary = TrackPowerSummary(points)
		assertEquals(250.0, summary.normalized!!, 1e-6)
		assertEquals(1.0, summary.getIntensity(250)!!, 1e-6)
		assertEquals(100.0, summary.getTrainingStress(250)!!, 1e-6)
	}

	@Test
	fun zoneBounds() {
		assertEquals(1, PowerZone.of(137.0, 250).number)
		assertEquals(2, PowerZone.of(138.0, 250).number)
		assertEquals(3, PowerZone.of(210.0, 250).number)
		assertEquals(4, PowerZone.of(262.0, 250).number)
		assertEquals(5, PowerZone.of(300.0, 250).number)
		assertEquals(6, PowerZone.of(375.0, 250).number)
		assertEquals(7, PowerZone.of(376.0, 250).number)
	}

	private fun accumulate(watts: List<Double>): PowerAccumulator {
		val power = PowerAccumulator()
		watts.forEachIndexed { i, value -> power.add(i * 1000L, value) }
		return power
	}
}
