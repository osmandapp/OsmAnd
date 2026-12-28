package net.osmand.shared.astronomy

import io.github.cosinekitty.astronomy.Aberration
import io.github.cosinekitty.astronomy.Body
import io.github.cosinekitty.astronomy.Direction
import io.github.cosinekitty.astronomy.EquatorEpoch
import io.github.cosinekitty.astronomy.KM_PER_AU
import io.github.cosinekitty.astronomy.MILLISECONDS_PER_DAY
import io.github.cosinekitty.astronomy.MINUTES_PER_DAY
import io.github.cosinekitty.astronomy.Observer
import io.github.cosinekitty.astronomy.Refraction
import io.github.cosinekitty.astronomy.Time
import io.github.cosinekitty.astronomy.equator
import io.github.cosinekitty.astronomy.horizon
import io.github.cosinekitty.astronomy.radiansToDegrees
import io.github.cosinekitty.astronomy.searchAltitude
import io.github.cosinekitty.astronomy.searchHourAngle
import io.github.cosinekitty.astronomy.searchRiseSet
import kotlin.math.asin

class SunEventsCalculator(latitude: Double, longitude: Double) {

	private val observer = Observer(latitude.coerceIn(-90.0, 90.0), longitude, 0.0)

	fun getNextDawn(twilight: SunTwilight, after: Long): Long? =
		searchEvent(twilight, Direction.Rise, toTime(after), NEXT_EVENT_DAYS_LIMIT)?.toMillisecondsSince1970()

	fun getNextDusk(twilight: SunTwilight, after: Long): Long? =
		searchEvent(twilight, Direction.Set, toTime(after), NEXT_EVENT_DAYS_LIMIT)?.toMillisecondsSince1970()

	fun isSunAbove(twilight: SunTwilight, time: Long): Boolean {
		val astroTime = toTime(time)
		val sun = equator(Body.Sun, astroTime, observer, EquatorEpoch.OfDate, Aberration.Corrected)
		val altitude = horizon(astroTime, observer, sun.ra, sun.dec, Refraction.None).altitude
		val sunRadius = if (twilight == SunTwilight.SUNRISE_SUNSET) {
			asin(SUN_RADIUS_KM / KM_PER_AU / sun.dist).radiansToDegrees()
		} else {
			0.0
		}
		return altitude + sunRadius >= twilight.altitude
	}

	fun getDailyEvents(dayStart: Long, dayEnd: Long): DailySunEvents = DailySunEvents(
		dayStart,
		dayEnd,
		getSolarNoons(dayStart, dayEnd),
		SunTwilight.entries.associateWith { getCrossings(it, dayStart, dayEnd) }
	)

	private fun getCrossings(twilight: SunTwilight, dayStart: Long, dayEnd: Long): SunCrossings {
		val dawns = getEvents(twilight, Direction.Rise, dayStart, dayEnd)
		val dusks = getEvents(twilight, Direction.Set, dayStart, dayEnd)
		return SunCrossings(dawns, dusks, getLightIntervals(twilight, dawns, dusks, dayStart, dayEnd))
	}

	private fun getEvents(twilight: SunTwilight, direction: Direction, dayStart: Long, dayEnd: Long): List<Long> {
		val events = mutableListOf<Long>()
		var start = toTime(dayStart)
		val end = toTime(dayEnd)
		val searchEnd = end.addDays(DAY_BOUNDARY_MILLIS / MILLISECONDS_PER_DAY)
		while (start < end) {
			val event = searchEvent(twilight, direction, start, searchEnd.ut - start.ut) ?: break
			val millis = event.toMillisecondsSince1970()
			if (millis >= dayEnd - DAY_BOUNDARY_MILLIS) {
				if (isSunAbove(twilight, dayEnd) == (direction == Direction.Rise)) {
					events.add(minOf(millis, dayEnd - 1))
				}
				break
			}
			events.add(millis)
			start = event.addDays(1 / MINUTES_PER_DAY)
		}
		return events
	}

	private fun getLightIntervals(
		twilight: SunTwilight,
		dawns: List<Long>,
		dusks: List<Long>,
		dayStart: Long,
		dayEnd: Long
	): List<LongRange> {
		val firstEvent = (dawns + dusks).minOrNull()
		val startsWithLight = if (firstEvent != null) firstEvent in dusks else isSunAbove(twilight, dayStart)
		val starts = if (startsWithLight) listOf(dayStart) + dawns else dawns
		return starts.map { start -> start..(dusks.firstOrNull { it >= start } ?: dayEnd) }
	}

	private fun getSolarNoons(dayStart: Long, dayEnd: Long): List<Long> {
		val noons = mutableListOf<Long>()
		var start = toTime(dayStart)
		while (true) {
			val noon = searchHourAngle(Body.Sun, observer, 0.0, start).time
			val millis = noon.toMillisecondsSince1970()
			if (millis >= dayEnd) {
				return noons
			}
			noons.add(millis)
			start = noon.addDays(0.5)
		}
	}

	private fun searchEvent(twilight: SunTwilight, direction: Direction, start: Time, daysLimit: Double): Time? =
		if (twilight == SunTwilight.SUNRISE_SUNSET) {
			searchRiseSet(Body.Sun, observer, direction, start, daysLimit)
		} else {
			searchAltitude(Body.Sun, observer, direction, start, daysLimit, twilight.altitude)
		}

	private fun toTime(millis: Long): Time = Time.fromMillisecondsSince1970(millis)

	private companion object {
		const val NEXT_EVENT_DAYS_LIMIT = 7.0
		const val DAY_BOUNDARY_MILLIS = 1000L
		const val SUN_RADIUS_KM = 695700.0
	}
}
