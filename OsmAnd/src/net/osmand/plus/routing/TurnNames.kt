package net.osmand.plus.routing

import net.osmand.router.RouteSegmentResult

class TurnNames(
	private val segments: List<RouteSegmentResult>,
	private val index: Int
) {

	fun getStreetName(lang: String, transliterate: Boolean): String? =
		segments[index].getStreetName(lang, transliterate, segments, index)

	fun getDestinationName(lang: String, transliterate: Boolean): String? =
		segments[index].getDestinationName(lang, transliterate, segments, index, false)
}
