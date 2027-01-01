package net.osmand.shared.astronomy

enum class SkyPhase {
	NIGHT,
	ASTRONOMICAL_TWILIGHT,
	NAUTICAL_TWILIGHT,
	CIVIL_TWILIGHT,
	DAY
}

data class SkySegment(val start: Long, val end: Long, val phase: SkyPhase)
