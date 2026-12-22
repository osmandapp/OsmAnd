package net.osmand.plus.settings.fragments

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import com.google.android.material.button.MaterialButtonToggleGroup
import net.osmand.aidlapi.OsmAndCustomizationConstants.DRAWER_SETTINGS_ID
import net.osmand.plus.R
import net.osmand.plus.base.AppModeDependentComponent
import net.osmand.plus.base.BaseMaterialFragment
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.settings.bottomsheets.RadiusRulerSunBottomSheet
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.utils.InsetTarget
import net.osmand.plus.utils.InsetTargetsCollection
import net.osmand.plus.views.layers.RadiusRulerControlLayer.RadiusRulerMode
import net.osmand.plus.widgets.ui.MainSwitchView
import net.osmand.plus.widgets.ui.SegmentedList
import net.osmand.plus.widgets.ui.SettingRow

/** Configure screen - Other - Radius ruler: the ruler on the map without its widget, and what it shows. */
class RadiusRulerFragment : BaseMaterialFragment() {

	private lateinit var root: View

	override fun getStatusBarColorId(): Int =
		if (nightMode) R.color.surface_dark else R.color.surface_light

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		root = inflater.inflate(R.layout.fragment_radius_ruler, container, false)
		setupToolbar(root, R.string.map_widget_ruler_control)
		addToolbarAction(root, R.string.shared_string_help, R.drawable.ic_action_help_online) {
			activity?.let { AndroidUtils.openUrl(it, R.string.docs_widget_radius_ruler, nightMode) }
		}
		setupMainSwitch()
		setupToggle(R.id.circles_toggle, osmandSettings.RADIUS_RULER_MODE, mapOf(
			R.id.circles_hide to RadiusRulerMode.EMPTY,
			R.id.circles_dark to RadiusRulerMode.FIRST,
			R.id.circles_light to RadiusRulerMode.SECOND)) { updateRows() }
		setupRow(R.id.compass_row, osmandSettings.SHOW_COMPASS_ON_RADIUS_RULER, R.string.map_widget_compass,
			R.string.radius_ruler_compass_descr, R.drawable.ic_action_compass_widget)
		setupRow(R.id.sight_row, osmandSettings.SHOW_SIGHT_ON_RADIUS_RULER, R.string.radius_ruler_sight,
			R.string.radius_ruler_sight_descr, R.drawable.ic_action_direction_arrow)
		setupSunRow()
		updateRows()
		return root
	}

	private fun setupSunRow() {
		val row = SettingRow(root.findViewById(R.id.sun_row))
		row.setIcon(R.drawable.ic_action_sun, ColorUtilities.getDefaultIconColor(osmandApp, nightMode))
		row.setTitle(R.string.map_widget_sun_position)
		row.setSubtitle(getString(osmandSettings.RADIUS_RULER_SUN_MODE.getModeValue(appMode).titleId))
		row.setOnClickListener { RadiusRulerSunBottomSheet.showInstance(childFragmentManager, appMode) }
		childFragmentManager.setFragmentResultListener(RadiusRulerSunBottomSheet.RESULT_KEY, viewLifecycleOwner) { _, _ ->
			row.setSubtitle(getString(osmandSettings.RADIUS_RULER_SUN_MODE.getModeValue(appMode).titleId))
		}
	}

	private fun setupMainSwitch() {
		val preference = osmandSettings.SHOW_RADIUS_RULER
		// the widget shows the ruler without this switch, its options have to stay reachable
		val widgetOn = osmandApp.osmandMap.mapLayers.radiusRulerControlLayer.isRulerWidgetOn
		val content = root.findViewById<View>(R.id.enabled_content)
		val mainSwitch = root.findViewById<MainSwitchView>(R.id.main_switch)
		mainSwitch.setChecked(preference.getModeValue(appMode), false)
		content.isVisible = widgetOn || mainSwitch.isChecked()
		mainSwitch.setOnCheckedChangeListener { checked ->
			content.isVisible = widgetOn || checked
			applyValue(preference, checked)
		}
	}

	private fun <T> setupToggle(groupId: Int, preference: OsmandPreference<T>, values: Map<Int, T>, onChanged: () -> Unit) {
		val group = root.findViewById<MaterialButtonToggleGroup>(groupId)
		val current = preference.getModeValue(appMode)
		values.entries.firstOrNull { it.value == current }?.let { group.check(it.key) }
		group.addOnButtonCheckedListener { _, checkedId, isChecked ->
			val value = values[checkedId]
			if (isChecked && value != null) {
				applyValue(preference, value)
				onChanged()
			}
		}
	}

	private fun setupRow(rowId: Int, preference: OsmandPreference<Boolean>, titleId: Int, descrId: Int?, iconId: Int) {
		val row = SettingRow(root.findViewById(rowId))
		row.setIcon(iconId, ColorUtilities.getDefaultIconColor(osmandApp, nightMode))
		row.setTitle(titleId)
		row.setSubtitle(descrId?.let { getString(it) })
		row.setChecked(preference.getModeValue(appMode))
		row.setOnClickListener {
			val checked = !preference.getModeValue(appMode)
			row.setChecked(checked)
			applyValue(preference, checked)
			updateRows()
		}
	}

	/** The compass and the sight direction are on the circles. The sight follows the compass until it is changed. */
	private fun updateRows() {
		val circlesShown = osmandSettings.RADIUS_RULER_MODE.getModeValue(appMode) != RadiusRulerMode.EMPTY
		root.findViewById<View>(R.id.compass_row).isVisible = circlesShown
		val sightRow = root.findViewById<View>(R.id.sight_row)
		sightRow.isVisible = circlesShown
		SettingRow(sightRow).setChecked(osmandSettings.SHOW_SIGHT_ON_RADIUS_RULER.getModeValue(appMode))
		SegmentedList.apply(root.findViewById<LinearLayout>(R.id.directions_group))
	}

	private fun <T> applyValue(preference: OsmandPreference<T>, value: T) {
		preference.setModeValue(appMode, value)
		osmandApp.osmandMap.mapView.refreshMap()
	}

	override fun getInsetTargets(): InsetTargetsCollection {
		val collection = InsetTargetsCollection()
		collection.add(InsetTarget.createRootInset())
		collection.add(InsetTarget.createHorizontalLandscape(R.id.toolbar))
		collection.add(InsetTarget.createScrollable(R.id.scroll_view))
		return collection
	}

	companion object {

		@JvmStatic
		fun showInstance(activity: FragmentActivity, appMode: ApplicationMode) {
			val manager = activity.supportFragmentManager
			val tag = RadiusRulerFragment::class.java.name
			if (AndroidUtils.isFragmentCanBeAdded(manager, tag)) {
				val fragment = RadiusRulerFragment()
				fragment.arguments = Bundle().apply {
					putString(AppModeDependentComponent.APP_MODE_KEY, appMode.stringKey)
				}
				manager.beginTransaction()
					.replace(R.id.fragmentContainer, fragment, tag)
					.addToBackStack(DRAWER_SETTINGS_ID)
					.commitAllowingStateLoss()
			}
		}
	}
}
