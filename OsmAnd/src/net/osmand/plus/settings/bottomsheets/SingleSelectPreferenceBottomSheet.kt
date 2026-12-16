package net.osmand.plus.settings.bottomsheets

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatRadioButton
import androidx.core.widget.CompoundButtonCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.preference.DialogPreference
import net.osmand.plus.R
import net.osmand.plus.base.AppModeDependentComponent.APP_MODE_KEY
import net.osmand.plus.base.BaseMaterialBottomSheetWithHeader
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.bottomsheets.BasePreferenceBottomSheet.PREFERENCE_ID
import net.osmand.plus.settings.fragments.OnPreferenceChanged
import net.osmand.plus.settings.preferences.ListPreferenceEx
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.widgets.ui.ScreenDescriptionView

/**
 * One choice of a [ListPreferenceEx]: a tap on an option saves it and closes the sheet.
 */
class SingleSelectPreferenceBottomSheet : BaseMaterialBottomSheetWithHeader() {

	private var usedOnMap = false
	private var profileDependent = false

	override fun onCreate(savedInstanceState: Bundle?) {
		usedOnMap = requireArguments().getBoolean(ARG_USED_ON_MAP)
		profileDependent = requireArguments().getBoolean(ARG_PROFILE_DEPENDENT)
		super.onCreate(savedInstanceState)
	}

	override fun isUsedOnMap(): Boolean = usedOnMap

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	): View {
		super.onCreateView(inflater, container, savedInstanceState)
		val preference = findListPreference() ?: return mainView
		val entries = preference.entries ?: return mainView
		val values = preference.entryValues ?: return mainView

		mainView.findViewById<TextView>(R.id.title).text = preference.dialogTitle
		val itemsContainer = mainView.findViewById<LinearLayout>(R.id.itemsContainer)
		val description = preference.description
		if (!description.isNullOrEmpty()) {
			// the dialog inflater carries the Material 3 theme the ui components need
			itemsContainer.addView(ScreenDescriptionView(inflater.context).apply { setText(description) })
		}
		val selectedIndex = preference.findIndexOfValue(preference.value)
		entries.forEachIndexed { index, entry ->
			itemsContainer.addView(createRow(itemsContainer, entry, index == selectedIndex) {
				if (index != selectedIndex) {
					applyValue(preference, values[index])
				}
				dismiss()
			})
		}
		return mainView
	}

	private fun findListPreference(): ListPreferenceEx? {
		val key = requireArguments().getString(PREFERENCE_ID) ?: return null
		@Suppress("DEPRECATION")
		val target = targetFragment as? DialogPreference.TargetFragment
		return target?.findPreference(key) as? ListPreferenceEx
	}

	private fun applyValue(preference: ListPreferenceEx, value: Any) {
		if (preference.callChangeListener(value)) {
			preference.value = value
		}
		@Suppress("DEPRECATION")
		(targetFragment as? OnPreferenceChanged)?.onPreferenceChanged(preference.key)
	}

	private fun createRow(parent: ViewGroup, title: String, selected: Boolean, onClick: () -> Unit): View {
		val row = inflate(R.layout.coordinate_format_selector_item, parent, false)
		row.findViewById<TextView>(R.id.title).text = title
		AndroidUiHelper.updateVisibility(row.findViewById(R.id.description), false)
		val radioButton = row.findViewById<AppCompatRadioButton>(R.id.compound_button)
		radioButton.isChecked = selected
		val context = requireContext()
		val checkedColor = if (profileDependent) {
			currentAppMode.getProfileColor(nightMode)
		} else {
			ColorUtilities.getActiveColor(context, nightMode)
		}
		CompoundButtonCompat.setButtonTintList(radioButton, AndroidUtils.createCheckedColorIntStateList(
			ColorUtilities.getDefaultIconColor(context, nightMode), checkedColor))
		row.setOnClickListener { onClick() }
		return row
	}

	companion object {
		@JvmField
		val TAG: String = SingleSelectPreferenceBottomSheet::class.java.simpleName

		const val SELECTED_ENTRY_INDEX_KEY = "selected_entry_index_key"

		private const val ARG_USED_ON_MAP = "used_on_map"
		private const val ARG_PROFILE_DEPENDENT = "profile_dependent"

		@JvmStatic
		fun showInstance(
			fragmentManager: FragmentManager, key: String, target: Fragment?, usedOnMap: Boolean,
			appMode: ApplicationMode?, profileDependent: Boolean
		): Boolean {
			if (!AndroidUtils.isFragmentCanBeAdded(fragmentManager, TAG)) {
				return false
			}
			val fragment = SingleSelectPreferenceBottomSheet()
			fragment.arguments = Bundle().apply {
				putString(PREFERENCE_ID, key)
				putString(APP_MODE_KEY, appMode?.stringKey)
				putBoolean(ARG_USED_ON_MAP, usedOnMap)
				putBoolean(ARG_PROFILE_DEPENDENT, profileDependent)
			}
			@Suppress("DEPRECATION")
			fragment.setTargetFragment(target, 0)
			fragment.show(fragmentManager, TAG)
			return true
		}
	}
}
