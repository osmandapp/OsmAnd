package net.osmand.plus.routepreparationmenu

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import net.osmand.plus.R
import net.osmand.plus.base.BaseMaterialBottomSheetWithHeader
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.fragments.BaseSettingsFragment
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.widgets.ui.GroupHeaderView
import net.osmand.plus.widgets.ui.SegmentedList

class PreferredTerrainBottomSheet : BaseMaterialBottomSheetWithHeader() {

	private lateinit var terrainSettings: PreferredTerrainSettings
	private lateinit var saved: PreferredTerrain
	private lateinit var selected: PreferredTerrain
	private val rows = LinkedHashMap<PreferredTerrain, View>()
	private lateinit var applyButton: MaterialButton
	private val effortRows = LinkedHashMap<Int, TextView>()

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		appMode = ApplicationMode.valueOfStringKey(arguments?.getString(APP_MODE_KEY), appMode) ?: appMode
		terrainSettings = PreferredTerrainSettings(app, appMode)
		saved = terrainSettings.getSelected()
		selected = savedInstanceState?.getString(SELECTED_KEY)?.let(PreferredTerrain::valueOf) ?: saved
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putString(SELECTED_KEY, selected.name)
	}

	override fun initialBottomSheetState(): Int = BottomSheetBehavior.STATE_EXPANDED

	override fun shouldSkipCollapsed(): Boolean = true

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		super.onCreateView(inflater, container, savedInstanceState)
		rows.clear()
		effortRows.clear()
		mainView.findViewById<MaterialCardView>(R.id.bottomSheetCard).setCardBackgroundColor(
			ColorUtilities.getColor(requireContext(), if (nightMode) R.color.surface_dark else R.color.surface_light))
		mainView.findViewById<TextView>(R.id.title).setText(R.string.preferred_terrain)
		inflater.inflate(R.layout.preferred_terrain_bottom_sheet_content, mainView.findViewById(R.id.itemsContainer), true)

		val terrainGroup = mainView.findViewById<LinearLayout>(R.id.terrain_group)
		PreferredTerrain.entries.forEach { addRow(inflater, terrainGroup, it) }
		SegmentedList.apply(terrainGroup)

		val detailsGroup = mainView.findViewById<LinearLayout>(R.id.details_group)
		addEffort(inflater, detailsGroup)
		SegmentedList.apply(detailsGroup)

		applyButton = mainView.findViewById(R.id.apply_button)
		applyButton.setOnClickListener { applyTerrain() }
		updateContent()
		return mainView
	}

	private fun addRow(inflater: LayoutInflater, group: ViewGroup, terrain: PreferredTerrain) {
		val row = inflater.inflate(R.layout.item_preferred_terrain, group, false)
		row.findViewById<TextView>(R.id.title).setText(terrain.titleId)
		row.findViewById<TextView>(R.id.description).setText(terrain.descriptionId)
		row.findViewById<View>(R.id.row_card).setOnClickListener {
			selected = terrain
			updateContent()
		}
		rows[terrain] = row
		group.addView(row)
	}

	private fun addEffort(inflater: LayoutInflater, group: ViewGroup) {
		mainView.findViewById<GroupHeaderView>(R.id.details_header).setTitle(R.string.preferred_terrain_effort)
		INCLINES.forEach { incline ->
			val row = inflater.inflate(R.layout.item_preferred_terrain_effort, group, false)
			row.findViewById<TextView>(R.id.title).text = getString(R.string.preferred_terrain_uphill,
				OsmAndFormatter.getFormattedDistance(CLIMB_DISTANCE.toFloat(), app), "$incline%")
			effortRows[incline] = row.findViewById(R.id.description)
			group.addView(row)
		}
	}

	private fun updateContent() {
		rows.forEach { (terrain, row) ->
			row.findViewById<CompoundButton>(R.id.compound_button).isChecked = terrain == selected
		}
		effortRows.forEach { (incline, textView) ->
			val flatDistance = terrainSettings.getEqualFlatDistance(selected, CLIMB_DISTANCE, incline)
			textView.text = getString(R.string.preferred_terrain_flat_distance,
				OsmAndFormatter.getFormattedDistance(flatDistance.toFloat(), app))
		}
		applyButton.isEnabled = selected != saved
	}

	private fun applyTerrain() {
		terrainSettings.save(selected)
		(targetFragment as? BaseSettingsFragment)?.updateAllSettings()
		(targetFragment as? RouteOptionsBottomSheet)?.updateMenuItems()
		dismiss()
	}

	companion object {
		private val TAG = PreferredTerrainBottomSheet::class.java.simpleName
		private const val APP_MODE_KEY = "app_mode_key"
		private const val SELECTED_KEY = "selected_terrain"
		private const val CLIMB_DISTANCE = 100.0
		private val INCLINES = listOf(3, 7, 13, 25)

		@JvmStatic
		fun showInstance(manager: FragmentManager, appMode: ApplicationMode, target: Fragment?) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG, true)) {
				val fragment = PreferredTerrainBottomSheet()
				fragment.arguments = Bundle().apply { putString(APP_MODE_KEY, appMode.stringKey) }
				fragment.setTargetFragment(target, 0)
				fragment.show(manager, TAG)
			}
		}
	}
}
