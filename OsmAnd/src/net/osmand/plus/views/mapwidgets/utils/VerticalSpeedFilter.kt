package net.osmand.plus.views.mapwidgets.utils

class VerticalSpeedFilter {

	private var altitude = 0.0
	private var speed = 0.0
	private var p00 = 0.0
	private var p01 = 0.0
	private var p11 = 0.0

	private var startTimeNanos = 0L
	private var lastTimeNanos = 0L

	val verticalSpeed: Double?
		get() = speed.takeIf { lastTimeNanos - startTimeNanos >= WARM_UP_NANOS }

	fun addAltitude(measuredAltitude: Double, timeNanos: Long) {
		val elapsedNanos = timeNanos - lastTimeNanos
		if (startTimeNanos == 0L || elapsedNanos < 0 || elapsedNanos > MAX_GAP_NANOS) {
			start(measuredAltitude, timeNanos)
			return
		}
		lastTimeNanos = timeNanos
		predict(elapsedNanos / 1e9)
		correct(measuredAltitude)
	}

	fun reset() {
		startTimeNanos = 0L
		lastTimeNanos = 0L
	}

	private fun start(measuredAltitude: Double, timeNanos: Long) {
		altitude = measuredAltitude
		speed = 0.0
		p00 = ALTITUDE_VARIANCE
		p01 = 0.0
		p11 = INITIAL_SPEED_VARIANCE
		startTimeNanos = timeNanos
		lastTimeNanos = timeNanos
	}

	private fun predict(dt: Double) {
		altitude += speed * dt
		p00 += dt * (2 * p01 + dt * p11) + ACCELERATION_NOISE * dt * dt * dt / 3
		p01 += dt * p11 + ACCELERATION_NOISE * dt * dt / 2
		p11 += ACCELERATION_NOISE * dt
	}

	private fun correct(measuredAltitude: Double) {
		val innovation = measuredAltitude - altitude
		val variance = p00 + ALTITUDE_VARIANCE
		val altitudeGain = p00 / variance
		val speedGain = p01 / variance
		altitude += altitudeGain * innovation
		speed += speedGain * innovation
		p11 -= speedGain * p01
		p01 -= altitudeGain * p01
		p00 -= altitudeGain * p00
	}

	companion object {
		private const val ALTITUDE_VARIANCE = 0.04
		private const val INITIAL_SPEED_VARIANCE = 4.0
		private const val ACCELERATION_NOISE = 0.025
		private const val WARM_UP_NANOS = 1_500_000_000L
		private const val MAX_GAP_NANOS = 3_000_000_000L
	}
}
