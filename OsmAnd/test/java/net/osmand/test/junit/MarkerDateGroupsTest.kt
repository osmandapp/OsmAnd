package net.osmand.test.junit

import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.plus.mapmarkers.MapMarker
import net.osmand.plus.mapmarkers.MarkerDateGroups
import net.osmand.plus.mapmarkers.MarkerDateGroups.Group
import net.osmand.plus.mapmarkers.MarkerDateGroups.Period.LAST_SEVEN_DAYS
import net.osmand.plus.mapmarkers.MarkerDateGroups.Period.MONTH
import net.osmand.plus.mapmarkers.MarkerDateGroups.Period.THIS_YEAR
import net.osmand.plus.mapmarkers.MarkerDateGroups.Period.TODAY
import net.osmand.plus.mapmarkers.MarkerDateGroups.Period.YEAR
import net.osmand.plus.mapmarkers.MarkerDateGroups.Period.YESTERDAY
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.Calendar.AUGUST
import java.util.Calendar.DECEMBER
import java.util.Calendar.JANUARY
import java.util.Calendar.JULY
import java.util.Calendar.NOVEMBER
import java.util.Calendar.OCTOBER
import java.util.Calendar.SEPTEMBER
import java.util.TimeZone

/** Date headers of the plain markers on Map markers → Groups (OsmAnd-Issues#3454). */
class MarkerDateGroupsTest {

	private val timeZone = TimeZone.getTimeZone("Europe/Kyiv")

	@Test
	fun markersInListOrderGetEachHeaderOnce() {
		val now = time(2026, NOVEMBER, 30, 22, 56)
		// List tab order (sorted by distance), as loaded from itinerary.gpx after a restart
		val markers = listOf(
			marker("nov", time(2026, NOVEMBER, 10)),
			marker("week", time(2026, NOVEMBER, 27)),
			marker("oct", time(2026, OCTOBER, 2)),
			marker("2025", time(2025, JULY, 1)),
			marker("today", time(2026, NOVEMBER, 30)),
			marker("jul", time(2026, JULY, 14)),
			marker("aug", time(2026, AUGUST, 20)),
			marker("yesterday", time(2026, NOVEMBER, 29)),
			marker("sep", time(2026, SEPTEMBER, 5)),
			marker("oct2", time(2026, OCTOBER, 20)),
		)

		val groups = MarkerDateGroups(now, timeZone).split(markers)

		assertEquals(
			listOf(
				Group(TODAY),
				Group(YESTERDAY),
				Group(LAST_SEVEN_DAYS),
				Group(MONTH, 2026, NOVEMBER),
				Group(MONTH, 2026, OCTOBER),
				Group(MONTH, 2026, SEPTEMBER),
				Group(MONTH, 2026, AUGUST),
				Group(THIS_YEAR),
				Group(YEAR, 2025),
			),
			groups
		)
		assertEquals(listOf("oct2", "oct"), names(groups[4]))
		assertEquals(markers.size, groups.sumOf { it.markers.size })
	}

	@Test
	fun currentMonthOlderThanSevenDaysIsNotThisYear() {
		val now = time(2026, NOVEMBER, 30)
		val groups = MarkerDateGroups(now, timeZone).split(listOf(marker("a", time(2026, NOVEMBER, 3))))
		assertEquals(listOf(Group(MONTH, 2026, NOVEMBER)), groups)
	}

	@Test
	fun januaryShowsPreviousYearMonthsThenTheYear() {
		val now = time(2027, JANUARY, 15)
		val markers = listOf(
			marker("sep", time(2026, SEPTEMBER, 30)),
			marker("jan", time(2027, JANUARY, 2)),
			marker("oct", time(2026, OCTOBER, 1)),
			marker("dec", time(2026, DECEMBER, 20)),
			marker("nov", time(2026, NOVEMBER, 5)),
		)

		val groups = MarkerDateGroups(now, timeZone).split(markers)

		assertEquals(
			listOf(
				Group(MONTH, 2027, JANUARY),
				Group(MONTH, 2026, DECEMBER),
				Group(MONTH, 2026, NOVEMBER),
				Group(MONTH, 2026, OCTOBER),
				Group(YEAR, 2026),
			),
			groups
		)
	}

	@Test
	fun futureDateIsTodayAndZeroDateIsOneGroup() {
		val now = time(2026, NOVEMBER, 30)
		val markers = listOf(
			marker("zero1", 0),
			marker("future", time(2027, JANUARY, 1)),
			marker("zero2", 0),
		)

		val groups = MarkerDateGroups(now, timeZone).split(markers)

		assertEquals(listOf(Group(TODAY), Group(YEAR, 1970)), groups)
		assertEquals(listOf("zero1", "zero2"), names(groups[1]))
	}

	@Test
	fun dayBoundariesAroundMidnight() {
		val now = time(2026, NOVEMBER, 30, 0, 5)
		val cases = listOf(
			time(2026, NOVEMBER, 30, 0, 0) to Group(TODAY),
			time(2026, NOVEMBER, 29, 23, 59) to Group(YESTERDAY),
			time(2026, NOVEMBER, 29, 0, 0) to Group(YESTERDAY),
			time(2026, NOVEMBER, 28, 23, 59) to Group(LAST_SEVEN_DAYS),
			time(2026, NOVEMBER, 23, 0, 0) to Group(LAST_SEVEN_DAYS),
			time(2026, NOVEMBER, 22, 23, 59) to Group(MONTH, 2026, NOVEMBER),
		)
		val dateGroups = MarkerDateGroups(now, timeZone)
		for ((time, expected) in cases) {
			assertEquals(listOf(expected), dateGroups.split(listOf(marker("m", time))))
		}
	}

	@Test
	fun todayWhenDstRepeatsMidnight() {
		// Havana, 2026-11-01: the clocks go back from 01:00 (UTC-4) to 00:00 (UTC-5); now 18:00
		val utc = TimeZone.getTimeZone("UTC")
		val dateGroups = MarkerDateGroups(time(2026, NOVEMBER, 1, 23, 0, utc), TimeZone.getTimeZone("America/Havana"))
		// 00:30, before the clocks go back
		val markers = listOf(marker("m", time(2026, NOVEMBER, 1, 4, 30, utc)))
		assertEquals(listOf(Group(TODAY)), dateGroups.split(markers))
	}

	private fun names(group: Group) = group.markers.map { it.onlyName }

	private fun marker(name: String, creationDate: Long): MapMarker {
		val description = PointDescription(PointDescription.POINT_TYPE_MAP_MARKER, name)
		return MapMarker(LatLon(0.0, 0.0), description, 0).apply { this.creationDate = creationDate }
	}

	private fun time(year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0, zone: TimeZone = timeZone): Long {
		val calendar = Calendar.getInstance(zone)
		calendar.clear()
		calendar.set(year, month, day, hour, minute)
		return calendar.timeInMillis
	}
}
