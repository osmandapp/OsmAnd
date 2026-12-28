package net.osmand.shared.power

import net.osmand.shared.gpx.PointAttributes

class TrackPowerSummary(points: List<PointAttributes>) {

	private val power = PowerAccumulator(MAX_GAP_SECONDS)

	val average: Double?
		get() = power.average

	val max: Double?
		get() = power.max

	val normalized: Double?
		get() = power.normalized

	init {
		var timeMs = 0.0
		for (point in points) {
			timeMs += point.timeDiff * 1000.0
			if (!point.bikePower.isNaN()) {
				power.add(timeMs.toLong(), point.bikePower.toDouble())
			}
		}
	}

	fun getIntensity(ftp: Int): Double? = normalized?.let { it / ftp }

	fun getTrainingStress(ftp: Int): Double? =
		getIntensity(ftp)?.let { power.totalSeconds / 3600.0 * it * it * 100 }

	private companion object {
		const val MAX_GAP_SECONDS = 30L
	}
}
