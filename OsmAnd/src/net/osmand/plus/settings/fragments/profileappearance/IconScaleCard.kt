package net.osmand.plus.settings.fragments.profileappearance

import android.view.View
import androidx.annotation.StringRes
import com.google.android.material.slider.LabelFormatter
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.card.base.multistate.CardState
import net.osmand.plus.quickaction.SliderButtonsCard
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.utils.UiUtilities
import kotlin.math.roundToInt

class IconScaleCard(
	activity: MapActivity,
	private var iconScale: IconScale,
	@StringRes private var titleId: Int = R.string.shared_string_size,
	private val onScaleChanged: (IconScale) -> Unit
) : SliderButtonsCard(activity, false) {

	override fun setupHeader(view: View) {
		super.setupHeader(view)
		title.setText(titleId)
	}

	override fun setupSlider(view: View) {
		super.setupSlider(view)
		UiUtilities.setupSlider(slider, nightMode, ColorUtilities.getActiveColor(app, nightMode), true)
		slider.valueFrom = 0f
		slider.valueTo = iconScale.lastStep.toFloat()
		slider.stepSize = 1f
		slider.labelBehavior = LabelFormatter.LABEL_GONE
	}

	override fun setupButtons(view: View) {
		super.setupButtons(view)
		showScale()
	}

	fun setIconScale(iconScale: IconScale) {
		this.iconScale = iconScale
		showScale()
	}

	fun setTitle(@StringRes titleId: Int) {
		this.titleId = titleId
		title.setText(titleId)
	}

	private fun showScale() {
		val step = iconScale.step.toFloat()
		slider.value = step
		super.onValueSelected(step)
		valueTv.text = iconScale.format(app)
	}

	override fun onValueSelected(value: Float) {
		iconScale = iconScale.withStep(value.roundToInt())
		showScale()
		onScaleChanged(iconScale)
	}

	override fun isOriginalValue(): Boolean = iconScale.ownScale == null

	override fun getFormattedValue(value: Float): String = iconScale.withStep(value.roundToInt()).format(app)

	override fun getCardStates(): List<CardState> = emptyList()

	override fun setSelectedState(cardState: CardState) = Unit
}
