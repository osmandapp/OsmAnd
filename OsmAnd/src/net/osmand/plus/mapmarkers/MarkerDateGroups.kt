package net.osmand.plus.mapmarkers

import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Date groups of the plain map markers on the Groups tab: Today, Yesterday, Last 7 days,
 * the current and three previous months, This year, then one group per older year.
 */
class MarkerDateGroups(now: Long, private val timeZone: TimeZone) {

	enum class Period { TODAY, YESTERDAY, LAST_SEVEN_DAYS, MONTH, THIS_YEAR, YEAR }

	data class Group(val period: Period, val year: Int = 0, val month: Int = 0) {
		val markers: MutableList<MapMarker> = ArrayList()
	}

	private val calendar = Calendar.getInstance(timeZone)
	private val today = localDay(now)
	private val currentYear: Int
	private val currentMonth: Int

	init {
		calendar.timeInMillis = now
		currentYear = calendar.get(Calendar.YEAR)
		currentMonth = monthNumber(currentYear, calendar.get(Calendar.MONTH))
	}

	/** Groups newest first; the markers keep their list order within the same creation time. */
	fun split(markers: List<MapMarker>): List<Group> {
		val groups = ArrayList<Group>()
		for (marker in markers.sortedByDescending { it.creationDate }) {
			val group = groupOf(marker.creationDate)
			val last = groups.lastOrNull()
			if (last == group) {
				last.markers.add(marker)
			} else {
				group.markers.add(marker)
				groups.add(group)
			}
		}
		return groups
	}

	private fun groupOf(time: Long): Group {
		val daysAgo = today - localDay(time)
		if (daysAgo <= 0) {
			return Group(Period.TODAY)
		}
		if (daysAgo == 1L) {
			return Group(Period.YESTERDAY)
		}
		if (daysAgo <= 7) {
			return Group(Period.LAST_SEVEN_DAYS)
		}
		calendar.timeInMillis = time
		val year = calendar.get(Calendar.YEAR)
		val month = calendar.get(Calendar.MONTH)
		if (currentMonth - monthNumber(year, month) in 0..3) {
			return Group(Period.MONTH, year, month)
		}
		return if (year == currentYear) Group(Period.THIS_YEAR) else Group(Period.YEAR, year)
	}

	private fun monthNumber(year: Int, month: Int) = year * 12 + month

	/** Local date as days since the epoch; a midnight that DST skips or repeats does not move it. */
	private fun localDay(time: Long) = (time + timeZone.getOffset(time)).floorDiv(TimeUnit.DAYS.toMillis(1))
}
