package net.osmand.shared.gpx.primitives

import net.osmand.shared.gpx.enums.GpxLineStyleType

data class PointCircle(
	val radius: Double,
	val lineStyle: GpxLineStyleType = GpxLineStyleType.SOLID,
	val filled: Boolean = false
) {
	fun isVisible(): Boolean = radius > 0

	fun isDashed(): Boolean = lineStyle == GpxLineStyleType.DASHED

	companion object {
		val NONE = PointCircle(0.0)

		fun create(radius: Double?, lineStyle: String?, filled: Boolean): PointCircle =
			if (radius != null && radius > 0) {
				PointCircle(radius, GpxLineStyleType.getLineStyleType(lineStyle), filled)
			} else {
				NONE
			}
	}
}
