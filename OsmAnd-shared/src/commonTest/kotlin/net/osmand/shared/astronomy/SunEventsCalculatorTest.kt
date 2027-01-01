package net.osmand.shared.astronomy

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SunEventsCalculatorTest {

	private class Place(latitude: Double, longitude: Double, timeZoneId: String) {
		val timeZone = TimeZone.of(timeZoneId)
		val calculator = SunEventsCalculator(latitude, longitude)

		fun events(date: String): DailySunEvents {
			val day = LocalDate.parse(date)
			return calculator.getDailyEvents(startOfDay(day), startOfDay(day + DatePeriod(days = 1)))
		}

		fun millis(dateTime: String): Long = LocalDateTime.parse(dateTime).toInstant(timeZone).toEpochMilliseconds()

		fun dateTime(millis: Long): LocalDateTime = Instant.fromEpochMilliseconds(millis).toLocalDateTime(timeZone)

		private fun startOfDay(day: LocalDate): Long = day.atStartOfDayIn(timeZone).toEpochMilliseconds()
	}

	private val kyiv = Place(50.4501, 30.5234, "Europe/Kiev")
	private val tromso = Place(69.6492, 18.9553, "Europe/Oslo")
	private val tromsoGrazing = Place(69.673823, 18.9553, "Europe/Oslo")
	private val newYork = Place(40.7128, -74.0060, "America/New_York")
	private val sydney = Place(-33.8688, 151.2093, "Australia/Sydney")
	private val lulea = Place(65.5848, 22.1547, "Europe/Stockholm")
	private val santiago = Place(-33.4489, -70.6693, "America/Santiago")
	private val equatorInNewYorkTime = Place(0.0, 15.0, "America/New_York")
	private val pacificInNewYorkTime = Place(0.0, -165.0, "America/New_York")
	private val solarMidnightInNewYorkTime = Place(0.0, 111.0, "America/New_York")
	private val sunriseAtMidnight = Place(0.0, 85.79, "UTC")
	private val sunsetAtMidnight = Place(0.0, -92.54, "UTC")
	private val sunriseBetweenDays = Place(0.0, 86.014162, "UTC")

	@Test
	fun testKyivTimesMatchReference() {
		val events = kyiv.events("2026-10-09")

		assertEquals(listOf("05:21"), times(kyiv, events.getDawns(SunTwilight.ASTRONOMICAL)))
		assertEquals(listOf("06:00"), times(kyiv, events.getDawns(SunTwilight.NAUTICAL)))
		assertEquals(listOf("06:37"), times(kyiv, events.getDawns(SunTwilight.CIVIL)))
		assertEquals(listOf("07:10"), times(kyiv, events.getDawns(SunTwilight.SUNRISE_SUNSET)))
		assertEquals(listOf("12:45"), times(kyiv, events.solarNoons))
		assertEquals(listOf("18:19"), times(kyiv, events.getDusks(SunTwilight.SUNRISE_SUNSET)))
		assertEquals(listOf("18:51"), times(kyiv, events.getDusks(SunTwilight.CIVIL)))
		assertEquals(listOf("19:29"), times(kyiv, events.getDusks(SunTwilight.NAUTICAL)))
		assertEquals(listOf("20:07"), times(kyiv, events.getDusks(SunTwilight.ASTRONOMICAL)))
		assertMinutesNear(11 * 60 + 9, events.dayLength, 1)
		assertEquals(
			listOf(
				SkyPhase.NIGHT, SkyPhase.ASTRONOMICAL_TWILIGHT, SkyPhase.NAUTICAL_TWILIGHT, SkyPhase.CIVIL_TWILIGHT,
				SkyPhase.DAY,
				SkyPhase.CIVIL_TWILIGHT, SkyPhase.NAUTICAL_TWILIGHT, SkyPhase.ASTRONOMICAL_TWILIGHT, SkyPhase.NIGHT
			),
			events.skySegments.map { it.phase }
		)
	}

	@Test
	fun testSouthernSummer() {
		val events = sydney.events("2026-12-21")

		assertTimesNear(sydney, listOf("2026-12-21T03:56"), events.getDawns(SunTwilight.ASTRONOMICAL))
		assertTimesNear(sydney, listOf("2026-12-21T05:41"), events.getDawns(SunTwilight.SUNRISE_SUNSET))
		assertTimesNear(sydney, listOf("2026-12-21T20:05"), events.getDusks(SunTwilight.SUNRISE_SUNSET))
		assertTimesNear(sydney, listOf("2026-12-21T21:50"), events.getDusks(SunTwilight.ASTRONOMICAL))
	}

	@Test
	fun testShortSummerNightHasNoAstronomicalTwilight() {
		val events = kyiv.events("2026-06-21")

		assertTrue(events.getDawns(SunTwilight.ASTRONOMICAL).isEmpty())
		assertTrue(events.getDusks(SunTwilight.ASTRONOMICAL).isEmpty())
		assertTimesNear(kyiv, listOf("2026-06-21T02:53"), events.getDawns(SunTwilight.NAUTICAL))
		assertTimesNear(kyiv, listOf("2026-06-21T23:07"), events.getDusks(SunTwilight.NAUTICAL))
		assertFalse(events.skySegments.any { it.phase == SkyPhase.NIGHT })
	}

	@Test
	fun testPolarNightHasTwilightWithoutSunrise() {
		val events = tromso.events("2026-12-21")

		assertTrue(events.getDawns(SunTwilight.SUNRISE_SUNSET).isEmpty())
		assertTrue(events.getDusks(SunTwilight.SUNRISE_SUNSET).isEmpty())
		assertTimesNear(tromso, listOf("2026-12-21T09:31"), events.getDawns(SunTwilight.CIVIL))
		assertTimesNear(tromso, listOf("2026-12-21T13:54"), events.getDusks(SunTwilight.CIVIL))
		assertTimesNear(tromso, listOf("2026-12-21T11:42"), events.solarNoons)
		assertEquals(0L, events.dayLength)
		assertFalse(events.skySegments.any { it.phase == SkyPhase.DAY })
		assertFalse(tromso.calculator.isSunAbove(SunTwilight.SUNRISE_SUNSET, events.solarNoons.first()))
		assertNull(tromso.calculator.getNextDawn(SunTwilight.SUNRISE_SUNSET, events.dayStart))
		assertNull(tromso.calculator.getNextDusk(SunTwilight.SUNRISE_SUNSET, events.dayStart))
		assertEquals(
			events.getDawns(SunTwilight.CIVIL).first() / MINUTE,
			assertNotNull(tromso.calculator.getNextDawn(SunTwilight.CIVIL, events.dayStart)) / MINUTE
		)
	}

	@Test
	fun testPolarDayLastsWholeDay() {
		val events = tromso.events("2026-06-21")

		for (twilight in SunTwilight.entries) {
			assertTrue(events.getDawns(twilight).isEmpty())
			assertTrue(events.getDusks(twilight).isEmpty())
			assertTrue(tromso.calculator.isSunAbove(twilight, events.dayStart))
		}
		assertEquals(24 * 60 * MINUTE, events.dayLength)
		assertEquals(listOf(SkySegment(events.dayStart, events.dayEnd, SkyPhase.DAY)), events.skySegments)
	}

	@Test
	fun testShortPolarDayIsFound() {
		val events = tromso.events("2026-11-27")

		assertTimesNear(tromso, listOf("2026-11-27T11:20"), events.getDawns(SunTwilight.SUNRISE_SUNSET))
		assertTimesNear(tromso, listOf("2026-11-27T11:43"), events.getDusks(SunTwilight.SUNRISE_SUNSET))
		assertMinutesNear(23, events.dayLength, 2)
		assertEquals(0L, tromsoGrazing.events("2026-11-27").dayLength)
	}

	@Test
	fun testFirstSunriseAfterPolarNight() {
		val next = tromso.calculator.getNextDawn(SunTwilight.SUNRISE_SUNSET, tromso.millis("2027-01-12T12:00"))

		assertTimesNear(tromso, listOf("2027-01-15T11:34"), listOfNotNull(next))
	}

	@Test
	fun testDaylightSavingDays() {
		val newYorkDay = newYork.events("2026-03-08")
		val luleaDay = lulea.events("2026-03-29")
		val santiagoDay = santiago.events("2026-09-06")

		assertEquals(23 * 60 * MINUTE, newYorkDay.dayEnd - newYorkDay.dayStart)
		assertTimesNear(newYork, listOf("2026-03-08T07:19"), newYorkDay.getDawns(SunTwilight.SUNRISE_SUNSET))
		assertTimesNear(newYork, listOf("2026-03-08T18:56"), newYorkDay.getDusks(SunTwilight.SUNRISE_SUNSET))
		assertTimesNear(lulea, listOf("2026-03-29T01:32"), luleaDay.getDawns(SunTwilight.ASTRONOMICAL))
		assertTimesNear(lulea, listOf("2026-03-29T04:00"), luleaDay.getDawns(SunTwilight.NAUTICAL))
		assertEquals(1, santiago.dateTime(santiagoDay.dayStart).hour)
		assertTimesNear(santiago, listOf("2026-09-06T07:53"), santiagoDay.getDawns(SunTwilight.SUNRISE_SUNSET))
		assertTimesNear(santiago, listOf("2026-09-06T19:28"), santiagoDay.getDusks(SunTwilight.SUNRISE_SUNSET))
	}

	@Test
	fun testLongDayKeepsRepeatedEvents() {
		val twoSunrises = equatorInNewYorkTime.events("2026-11-01")
		val twoSunsets = pacificInNewYorkTime.events("2026-11-01")
		val twoNoons = solarMidnightInNewYorkTime.events("2026-11-01")

		assertEquals(25 * 60 * MINUTE, twoSunrises.dayEnd - twoSunrises.dayStart)
		assertTimesNear(
			equatorInNewYorkTime,
			listOf("2026-11-01T00:40", "2026-11-01T23:40"),
			twoSunrises.getDawns(SunTwilight.SUNRISE_SUNSET)
		)
		assertMinutesNear(12 * 60 + 27, twoSunrises.dayLength, 2)
		assertTimesNear(
			pacificInNewYorkTime,
			listOf("2026-11-01T00:47", "2026-11-01T23:47"),
			twoSunsets.getDusks(SunTwilight.SUNRISE_SUNSET)
		)
		assertEquals(1, twoSunsets.getDawns(SunTwilight.SUNRISE_SUNSET).size)
		assertEquals(2, twoNoons.solarNoons.size)
	}

	@Test
	fun testNextSunsetIsNearestOnDayWithTwoSunsets() {
		assertNextSunset("2026-11-01T00:47", "2026-11-01T00:10")
		assertNextSunset("2026-11-01T23:47", "2026-11-01T12:00")
		assertNextSunset("2026-11-02T23:47", "2026-11-01T23:55")
	}

	@Test
	fun testEventsNearMidnightStayInTheirDay() {
		val sunrise = sunriseAtMidnight.events("2026-10-09")
		val sunset = sunsetAtMidnight.events("2026-10-09")

		assertTimesNear(sunriseAtMidnight, listOf("2026-10-09T00:00"), sunrise.getDawns(SunTwilight.SUNRISE_SUNSET))
		assertEquals(1, sunrise.getDusks(SunTwilight.SUNRISE_SUNSET).size)
		assertTimesNear(sunsetAtMidnight, listOf("2026-10-09T00:00"), sunset.getDusks(SunTwilight.SUNRISE_SUNSET))
		assertEquals(1, sunset.getDawns(SunTwilight.SUNRISE_SUNSET).size)
	}

	@Test
	fun testSunriseBetweenDaysIsNotLost() {
		val dawns = listOf("2026-10-08", "2026-10-09").flatMap {
			sunriseBetweenDays.events(it).getDawns(SunTwilight.SUNRISE_SUNSET)
		}

		assertTimesNear(sunriseBetweenDays, listOf("2026-10-08T00:00", "2026-10-09T00:00", "2026-10-10T00:00"), dawns)
	}

	@Test
	fun testEventAtDayBoundaryBelongsToOneDay() {
		for (place in listOf(kyiv, sydney, equatorInNewYorkTime)) {
			val after = place.millis("2026-10-09T00:00")
			for (twilight in SunTwilight.entries) {
				val dawn = assertNotNull(place.calculator.getNextDawn(twilight, after))
				val dusk = assertNotNull(place.calculator.getNextDusk(twilight, after))
				for (shift in -240L..240L step 12) {
					assertBelongsToOneDay(place, dawn, dawn + shift) { it.getDawns(twilight) }
					assertBelongsToOneDay(place, dusk, dusk + shift) { it.getDusks(twilight) }
				}
			}
		}
	}

	@Test
	fun testSunIsAboveBetweenDawnAndDusk() {
		val events = kyiv.events("2026-10-09")

		for (twilight in SunTwilight.entries) {
			val dawn = events.getDawns(twilight).single()
			val dusk = events.getDusks(twilight).single()
			assertFalse(kyiv.calculator.isSunAbove(twilight, dawn - SECOND))
			assertTrue(kyiv.calculator.isSunAbove(twilight, dawn + SECOND))
			assertTrue(kyiv.calculator.isSunAbove(twilight, dusk - SECOND))
			assertFalse(kyiv.calculator.isSunAbove(twilight, dusk + SECOND))
		}
	}

	@Test
	fun testWholeYearIsConsistent() {
		for (place in listOf(kyiv, tromso, newYork, sydney, lulea, santiago, equatorInNewYorkTime)) {
			var day = LocalDate(2026, 1, 1)
			while (day.year == 2026) {
				assertDayIsConsistent(place.events(day.toString()), day.toString())
				day += DatePeriod(days = 5)
			}
		}
	}

	private fun assertDayIsConsistent(events: DailySunEvents, day: String) {
		for (twilight in SunTwilight.entries) {
			val dawns = events.getDawns(twilight)
			val crossings = (dawns + events.getDusks(twilight)).sorted()
			assertTrue(crossings.all { it >= events.dayStart && it < events.dayEnd }, "$day $twilight")
			for ((first, second) in crossings.zipWithNext()) {
				assertTrue((first in dawns) != (second in dawns), "$day $twilight")
			}
		}
		val segments = events.skySegments
		assertEquals(events.dayStart, segments.first().start, day)
		assertEquals(events.dayEnd, segments.last().end, day)
		for ((first, second) in segments.zipWithNext()) {
			assertEquals(first.end, second.start, day)
			assertEquals(1, abs(first.phase.ordinal - second.phase.ordinal), day)
		}
		assertEquals(segments.filter { it.phase == SkyPhase.DAY }.sumOf { it.end - it.start }, events.dayLength, day)
	}

	private fun assertBelongsToOneDay(place: Place, event: Long, boundary: Long, eventsOf: (DailySunEvents) -> List<Long>) {
		val days = listOf(
			place.calculator.getDailyEvents(boundary - DAY, boundary),
			place.calculator.getDailyEvents(boundary, boundary + DAY)
		)
		for (day in days) {
			assertTrue(eventsOf(day).all { it >= day.dayStart && it < day.dayEnd })
		}
		assertEquals(1, days.flatMap(eventsOf).count { abs(it - event) < SECOND }, "event $event, boundary $boundary")
	}

	private fun assertNextSunset(expected: String, after: String) {
		val place = pacificInNewYorkTime
		val next = place.calculator.getNextDusk(SunTwilight.SUNRISE_SUNSET, place.millis(after))
		assertTimesNear(place, listOf(expected), listOfNotNull(next))
	}

	private fun assertTimesNear(place: Place, expected: List<String>, actual: List<Long>) {
		val description = "expected $expected, actual ${actual.map { place.dateTime(it) }}"
		assertEquals(expected.size, actual.size, description)
		for ((expectedTime, actualTime) in expected.zip(actual)) {
			assertTrue(abs(place.millis(expectedTime) - actualTime) <= 2 * MINUTE, description)
		}
	}

	private fun assertMinutesNear(expected: Int, actual: Long, tolerance: Int) {
		assertTrue(abs(expected * MINUTE - actual) <= tolerance * MINUTE, "expected $expected min, actual ${actual / MINUTE}")
	}

	private fun times(place: Place, events: List<Long>): List<String> = events.map {
		val time = place.dateTime(it).time
		"${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}"
	}

	companion object {
		private const val SECOND = 1000L
		private const val MINUTE = 60 * SECOND
		private const val DAY = 24 * 60 * MINUTE
	}
}
