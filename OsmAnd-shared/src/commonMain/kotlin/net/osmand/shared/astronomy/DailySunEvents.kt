package net.osmand.shared.astronomy

class DailySunEvents internal constructor(
	val dayStart: Long,
	val dayEnd: Long,
	val solarNoons: List<Long>,
	private val crossings: Map<SunTwilight, SunCrossings>
) {
	val dayLength: Long = getLightIntervals(SunTwilight.SUNRISE_SUNSET).sumOf { it.last - it.first }

	val skySegments: List<SkySegment> = createSkySegments()

	fun getDawns(twilight: SunTwilight): List<Long> = crossings.getValue(twilight).dawns

	fun getDusks(twilight: SunTwilight): List<Long> = crossings.getValue(twilight).dusks

	private fun getLightIntervals(twilight: SunTwilight): List<LongRange> =
		crossings.getValue(twilight).lightIntervals

	private fun createSkySegments(): List<SkySegment> {
		val intervals = SunTwilight.entries.map { getLightIntervals(it) }
		val boundaries = (intervals.flatten().flatMap { listOf(it.first, it.last) } + listOf(dayStart, dayEnd))
			.distinct()
			.sorted()
		val segments = mutableListOf<SkySegment>()
		for ((start, end) in boundaries.zipWithNext()) {
			val middle = start + (end - start) / 2
			val phase = SkyPhase.entries[intervals.count { ranges -> ranges.any { middle in it } }]
			val last = segments.lastOrNull()
			if (last?.phase == phase) {
				segments[segments.lastIndex] = last.copy(end = end)
			} else {
				segments.add(SkySegment(start, end, phase))
			}
		}
		return segments
	}
}

internal class SunCrossings(
	val dawns: List<Long>,
	val dusks: List<Long>,
	val lightIntervals: List<LongRange>
)
