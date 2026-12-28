package net.osmand.shared.astronomy

enum class SunTwilight(internal val altitude: Double) {
	SUNRISE_SUNSET(-34.0 / 60.0),
	CIVIL(-6.0),
	NAUTICAL(-12.0),
	ASTRONOMICAL(-18.0)
}
