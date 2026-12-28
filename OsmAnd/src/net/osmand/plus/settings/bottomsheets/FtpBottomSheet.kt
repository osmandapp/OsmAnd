package net.osmand.plus.settings.bottomsheets

import android.annotation.SuppressLint
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.view.View
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.base.bottomsheetmenu.BaseBottomSheetItem
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.fragments.ApplyQueryType
import net.osmand.plus.settings.fragments.OnConfirmPreferenceChange
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.widgets.chips.ChipItem
import net.osmand.plus.widgets.tools.SimpleTextWatcher
import kotlin.math.roundToInt

class FtpBottomSheet : BaseTextFieldBottomSheet() {

	@SuppressLint("ClickableViewAccessibility")
	override fun createBottomSheetItem(app: OsmandApplication, mainView: View): BaseBottomSheetItem {
		title.setText(R.string.functional_threshold_power)
		AndroidUiHelper.updateVisibility(ivImage, false)
		tvDescription.setText(R.string.functional_threshold_power_descr)
		tvMetric.setText(R.string.power_watts_unit)

		currentValue = app.settings.FUNCTIONAL_THRESHOLD_POWER.getModeValue(appMode).toFloat()
		etText.setText(formatInputValue(currentValue))
		etText.filters = arrayOf(InputFilter.LengthFilter(MAX_FTP_DIGITS))
		etText.setOnTouchListener { _, event ->
			etText.onTouchEvent(event)
			etText.setSelection(etText.text.length)
			true
		}
		etText.addTextChangedListener(object : SimpleTextWatcher() {
			override fun afterTextChanged(s: Editable) {
				currentValue = (s.toString().toFloatOrNull() ?: 0f).coerceAtLeast(0f)
				updateChips()
			}
		})
		chipsView.setItems(createChips())
		chipsView.setSelected(chipsView.findChipByTag(currentValue))
		return BaseBottomSheetItem.Builder().setCustomView(mainView).create()
	}

	private fun createChips(): List<ChipItem> {
		val none = createChip(getString(R.string.shared_string_none), 0f)
		val values = (100..400 step 25).map { createChip(it.toString(), it.toFloat()) }
		return listOf(none) + values
	}

	private fun createChip(text: String, value: Float) = ChipItem(text).apply {
		title = text
		contentDescription = text
		tag = value
	}

	override fun onRightBottomButtonClick() {
		val ftp = currentValue.roundToInt()
		val preference = app.settings.FUNCTIONAL_THRESHOLD_POWER
		val target = targetFragment
		if (target is OnConfirmPreferenceChange) {
			target.onConfirmPreferenceChange(preference.id, ftp, ApplyQueryType.SNACK_BAR)
		} else {
			preference.setModeValue(appMode, ftp)
		}
		dismiss()
	}

	override fun formatInputValue(input: Float): String = if (input == 0f) "" else input.roundToInt().toString()

	companion object {
		private val TAG = FtpBottomSheet::class.java.simpleName
		private const val MAX_FTP_DIGITS = 3

		@JvmStatic
		fun showInstance(manager: FragmentManager, target: Fragment?, usedOnMap: Boolean, appMode: ApplicationMode) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = FtpBottomSheet()
				fragment.arguments = Bundle()
				fragment.setUsedOnMap(usedOnMap)
				fragment.setAppMode(appMode)
				fragment.setTargetFragment(target, 0)
				fragment.show(manager, TAG)
			}
		}
	}
}
