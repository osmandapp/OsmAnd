package net.osmand.shared.routing

import kotlin.jvm.JvmStatic

class LaneSeparators private constructor(
	private val lanes: IntArray,
	private val changes: List<String>
) {

	fun isSolid(index: Int): Boolean {
		val toRight = changes[index] in CHANGE_RIGHT
		val toLeft = changes[index + 1] in CHANGE_LEFT
		val leftActive = isActive(index)
		val rightActive = isActive(index + 1)
		return when {
			leftActive == rightActive -> !toRight && !toLeft
			rightActive -> !toRight
			else -> !toLeft
		}
	}

	private fun isActive(lane: Int): Boolean = lanes[lane] and 1 == 1

	companion object {
		private val CHANGE_RIGHT = setOf("", "yes", "not_left", "only_right")
		private val CHANGE_LEFT = setOf("", "yes", "not_right", "only_left")

		@JvmStatic
		fun create(lanes: IntArray?, turnLanes: String?, changeLanes: String?): LaneSeparators? {
			if (lanes == null || turnLanes == null || changeLanes == null) {
				return null
			}
			val changes = changeLanes.split("|").map { it.trim() }
			val matches = changes.size == lanes.size && turnLanes.split("|").size == lanes.size
			return if (matches && lanes.size > 1) LaneSeparators(lanes, changes) else null
		}
	}
}
