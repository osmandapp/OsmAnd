package net.osmand.plus.settings.fragments.profileappearance

import android.content.Context
import androidx.annotation.StringRes
import net.osmand.plus.R
import kotlin.math.abs
import kotlin.math.roundToInt

data class IconScale @JvmOverloads constructor(
	val ownScale: Float?,
	val inheritedScale: Float,
	@StringRes val inheritedTitleId: Int = R.string.icon_size_as_map_icons,
	val steps: List<Float> = POSITION_ICON_STEPS
) {

	val scale: Float
		get() = ownScale ?: inheritedScale

	val step: Int
		get() = steps.indices.minByOrNull { abs(steps[it] - scale) } ?: 0

	val lastStep: Int
		get() = steps.lastIndex

	fun withStep(step: Int): IconScale = copy(ownScale = steps[step])

	fun format(context: Context): String {
		val percent = "${(scale * 100).roundToInt()}%"
		return if (ownScale != null) percent else context.getString(inheritedTitleId, percent)
	}

	companion object {
		private val POSITION_ICON_STEPS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f)
		private val MAP_STEPS = listOf(0.33f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f)

		fun forMap(scale: Float) = IconScale(scale, scale, steps = MAP_STEPS)
	}
}
