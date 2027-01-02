package net.osmand.plus.settings.bottomsheets

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.card.MaterialCardView
import net.osmand.plus.R
import net.osmand.plus.base.BaseMaterialBottomSheetWithHeader
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.enums.AutoCenterMode
import net.osmand.plus.settings.fragments.BaseSettingsFragment
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.widgets.ui.SegmentedList
import net.osmand.plus.widgets.ui.SliderListItem

class AutoCenterMapBottomSheet : BaseMaterialBottomSheetWithHeader() {

	private lateinit var targetAppMode: ApplicationMode
	private lateinit var selectedMode: AutoCenterMode
	private var delay = DEFAULT_DELAY

	private val rows = LinkedHashMap<AutoCenterMode, View>()

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		targetAppMode = ApplicationMode.valueOfStringKey(arguments?.getString(ARG_APP_MODE_KEY), currentAppMode)
			?: currentAppMode
		val savedMode = savedInstanceState?.getString(SELECTED_MODE_KEY)
		if (savedMode != null) {
			selectedMode = AutoCenterMode.valueOf(savedMode)
			delay = savedInstanceState.getInt(DELAY_KEY, DEFAULT_DELAY)
		} else {
			selectedMode = AutoCenterMode.of(osmandSettings, targetAppMode)
			delay = osmandSettings.AUTO_FOLLOW_ROUTE.getModeValue(targetAppMode).takeIf { it > 0 } ?: DEFAULT_DELAY
		}
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putString(SELECTED_MODE_KEY, selectedMode.name)
		outState.putInt(DELAY_KEY, delay)
	}

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	): View {
		super.onCreateView(inflater, container, savedInstanceState)
		val surfaceColorId = if (nightMode) R.color.surface_dark else R.color.surface_light
		mainView.findViewById<MaterialCardView>(R.id.bottomSheetCard)
			.setCardBackgroundColor(ColorUtilities.getColor(requireContext(), surfaceColorId))
		mainView.findViewById<TextView>(R.id.title).setText(R.string.choose_auto_follow_route)
		mainView.findViewById<View>(R.id.closeBtn).isVisible = false
		inflater.inflate(R.layout.auto_center_map_bottom_sheet_content, mainView.findViewById(R.id.itemsContainer), true)
		setupModes(inflater)
		setupDelay()
		mainView.findViewById<View>(R.id.cancel_button).setOnClickListener { dismiss() }
		mainView.findViewById<View>(R.id.apply_button).setOnClickListener {
			apply()
			dismiss()
		}
		updateContent()
		return mainView
	}

	override fun initialBottomSheetState(): Int = BottomSheetBehavior.STATE_EXPANDED

	override fun shouldSkipCollapsed(): Boolean = true

	private fun setupModes(inflater: LayoutInflater) {
		rows.clear()
		val group = mainView.findViewById<LinearLayout>(R.id.modes_group)
		for (mode in AutoCenterMode.entries) {
			val row = inflater.inflate(R.layout.item_ui_radio_row, group, false)
			row.findViewById<TextView>(R.id.title).setText(mode.titleId)
			row.findViewById<View>(R.id.row_card).setOnClickListener {
				selectedMode = mode
				updateContent()
			}
			group.addView(row)
			rows[mode] = row
		}
		SegmentedList.apply(group)
	}

	private fun setupDelay() {
		val group = mainView.findViewById<LinearLayout>(R.id.delay_group)
		val slider = SliderListItem(group.findViewById(R.id.delay_row))
		slider.setTitle(R.string.auto_center_map_delay)
		slider.setTickVisible(true)
		slider.setStops(DELAYS, delay, { AutoCenterMode.formatDelay(osmandApp, it) }, { delay = it })
		SegmentedList.apply(group)
	}

	private fun updateContent() {
		for ((mode, row) in rows) {
			row.findViewById<RadioButton>(R.id.radio_button).isChecked = mode == selectedMode
		}
		mainView.findViewById<View>(R.id.delay_group).isVisible = selectedMode != AutoCenterMode.OFF
	}

	private fun apply() {
		val delayPref = osmandSettings.AUTO_FOLLOW_ROUTE
		val alwaysPref = osmandSettings.AUTO_FOLLOW_ALWAYS
		val newDelay = if (selectedMode == AutoCenterMode.OFF) 0 else delay
		val always = selectedMode == AutoCenterMode.ALWAYS
		if (newDelay == delayPref.getModeValue(targetAppMode) && always == alwaysPref.getModeValue(targetAppMode)) {
			return
		}
		delayPref.setModeValue(targetAppMode, newDelay)
		alwaysPref.setModeValue(targetAppMode, always)
		@Suppress("DEPRECATION")
		(targetFragment as? BaseSettingsFragment)?.let {
			it.updateSetting(delayPref.id)
			it.showApplyToAllProfilesSnackBar(mapOf(delayPref.id to newDelay, alwaysPref.id to always))
		}
	}

	companion object {
		val TAG: String = AutoCenterMapBottomSheet::class.java.simpleName

		private const val ARG_APP_MODE_KEY = "app_mode_key"
		private const val SELECTED_MODE_KEY = "selected_mode_key"
		private const val DELAY_KEY = "delay_key"
		private const val DEFAULT_DELAY = 15
		private val DELAYS = listOf(5, 10, 15, 20, 25, 30, 45, 60, 90)

		@JvmStatic
		fun showInstance(manager: FragmentManager, appMode: ApplicationMode, target: Fragment) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = AutoCenterMapBottomSheet()
				fragment.arguments = Bundle().apply { putString(ARG_APP_MODE_KEY, appMode.stringKey) }
				@Suppress("DEPRECATION")
				fragment.setTargetFragment(target, 0)
				fragment.show(manager, TAG)
			}
		}
	}
}
