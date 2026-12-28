package net.osmand.plus.settings.fragments.profileappearance

import android.content.Context
import androidx.annotation.StringRes
import net.osmand.plus.R
import kotlin.math.abs
import kotlin.math.roundToInt

data class IconScale @JvmOverloads constructor(
	val ownScale: Float?,
	val inheritedScale: Float,
	@StringRes val inheritedTitleId: Int = R.string.icon_size_as_text
) {

	val scale: Float
		get() = ownScale ?: inheritedScale

	val step: Int
		get() = STEPS.indices.minByOrNull { abs(STEPS[it] - scale) } ?: 0

	fun withStep(step: Int): IconScale = copy(ownScale = STEPS[step])

	fun format(context: Context): String {
		val percent = "${(scale * 100).roundToInt()}%"
		return if (ownScale != null) percent else context.getString(inheritedTitleId, percent)
	}

	companion object {
		private val STEPS = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f)
		val LAST_STEP = STEPS.lastIndex
	}
}
