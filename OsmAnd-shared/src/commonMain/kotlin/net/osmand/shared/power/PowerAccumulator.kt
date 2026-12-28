package net.osmand.shared.power

import kotlin.math.pow

class PowerAccumulator(private val maxGapSeconds: Long = 5) {

	private val history = ArrayDeque<Pair<Long, Double>>()
	private val window = ArrayDeque<Double>()
	private var windowSum = 0.0

	private var second = NO_SECOND
	private var secondSum = 0.0
	private var secondCount = 0

	private var totalSum = 0.0
	var totalSeconds = 0L
		private set
	private var fourthPowerSum = 0.0
	private var fullWindows = 0L

	var max: Double? = null
		private set

	val average: Double?
		get() = if (totalSeconds > 0) totalSum / totalSeconds else null

	val normalized: Double?
		get() = if (fullWindows > 0) (fourthPowerSum / fullWindows).pow(0.25) else null

	val recent: Double?
		get() = if (window.isEmpty()) null else window.takeLast(RECENT_SECONDS).average()

	fun getAverage(lastSeconds: Int): Double? {
		val newest = history.lastOrNull()?.first ?: return null
		var sum = 0.0
		var count = 0
		var i = history.size - 1
		while (i >= 0 && history[i].first > newest - lastSeconds) {
			sum += history[i--].second
			count++
		}
		return sum / count
	}

	fun add(timeMs: Long, watts: Double) {
		val newSecond = timeMs / 1000
		if (second != NO_SECOND && newSecond != second) {
			closeSecond(newSecond)
		}
		second = newSecond
		secondSum += watts
		secondCount++
		max = maxOf(max ?: watts, watts)
	}

	private fun closeSecond(newSecond: Long) {
		val watts = secondSum / secondCount
		secondSum = 0.0
		secondCount = 0
		val elapsed = newSecond - second
		if (elapsed in 1..maxGapSeconds) {
			repeat(elapsed.toInt()) { addSecond(second + it, watts) }
		} else {
			addSecond(second, watts)
			window.clear()
			windowSum = 0.0
		}
	}

	private fun addSecond(time: Long, watts: Double) {
		history.addLast(time to watts)
		while (history.first().first <= time - HISTORY_SECONDS) {
			history.removeFirst()
		}
		totalSum += watts
		totalSeconds++
		window.addLast(watts)
		windowSum += watts
		if (window.size > WINDOW_SECONDS) {
			windowSum -= window.removeFirst()
		}
		if (window.size == WINDOW_SECONDS) {
			fourthPowerSum += (windowSum / WINDOW_SECONDS).coerceAtLeast(0.0).pow(4)
			fullWindows++
		}
	}

	companion object {
		const val HISTORY_SECONDS = 3600

		private const val NO_SECOND = -1L
		private const val WINDOW_SECONDS = 30
		private const val RECENT_SECONDS = 3
	}
}
