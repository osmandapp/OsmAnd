package net.osmand.plus.views.layers

import androidx.annotation.ColorInt
import net.osmand.Location

data class PositionIconPreview(
	val iconName: String,
	@ColorInt val color: Int,
	val scale: Float,
	val navigation: Boolean,
	val location: Location
)
