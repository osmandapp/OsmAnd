package net.osmand.plus.dialogs

import android.view.View
import androidx.fragment.app.FragmentManager
import net.osmand.OsmAndCollator
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.configmap.MapChoiceBottomSheet
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.render.RendererRegistry
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.utils.AndroidUtils
import net.osmand.util.Algorithms

class SelectMapStyleBottomSheetDialogFragment : MapChoiceBottomSheet() {

	private val rows = LinkedHashMap<String, View>()
	private var selectStyleListener: SelectStyleListener? = null

	override fun getPreferences(): List<OsmandPreference<*>> = listOf(osmandSettings.RENDERER)

	override fun getTitle(): String = getString(R.string.map_widget_renderer)

	override fun createChoiceRows() {
		rows.clear()
		for ((title, name) in getStyles()) {
			rows[name] = addRadioRow(title) { select(name) }
		}
	}

	override fun getSelectedRow(): View? = rows[getSelectedStyle()]

	private fun getSelectedStyle(): String = osmandSettings.RENDERER.get()

	private fun getStyles(): List<Pair<String, String>> {
		val disabled = PluginsHelper.getDisabledRendererNames()
		val collator = OsmAndCollator.primaryCollator()
		return osmandApp.rendererRegistry.getRenderers(false)
			.filterValues { Algorithms.getFileWithoutDirs(it) !in disabled }
			.keys
			.map { RendererRegistry.getRendererName(requireContext(), it) to it }
			.sortedWith { first, second ->
				when {
					first.second == second.second -> 0
					first.second == RendererRegistry.DEFAULT_RENDER -> -1
					second.second == RendererRegistry.DEFAULT_RENDER -> 1
					else -> collator.compare(first.first, second.first)
				}
			}
	}

	private fun select(name: String) {
		if (name == getSelectedStyle()) {
			return
		}
		if (osmandApp.rendererRegistry.getRenderer(name) == null) {
			osmandApp.showShortToastMessage(R.string.renderer_load_exception)
		} else {
			preview { osmandSettings.RENDERER.set(name) }
		}
	}

	override fun refreshPreview(activity: MapActivity) {
		loadStyle(activity, getSelectedStyle())
	}

	override fun onApplied(activity: MapActivity) {
		setStyle(activity, getSelectedStyle())
		selectStyleListener?.onMapStyleSelected()
	}

	override fun bindRows() {
		val selected = getSelectedStyle()
		for ((name, row) in rows) {
			val checked = name == selected
			bindRadioRow(row, checked,
				if (checked) RendererRegistry.getRendererDescription(requireContext(), name) else null)
		}
	}

	interface SelectStyleListener {
		fun onMapStyleSelected()
	}

	companion object {
		@JvmField
		val TAG: String = SelectMapStyleBottomSheetDialogFragment::class.java.simpleName

		@JvmStatic
		fun setStyle(mapActivity: MapActivity, selectedStyle: String) {
			if (loadStyle(mapActivity, selectedStyle)) {
				mapActivity.app.routeLayersHelper.toggleSkiRoutes(selectedStyle == RendererRegistry.WINTER_SKI_RENDER)
				mapActivity.dashboard.refreshContent(false)
			}
		}

		private fun loadStyle(mapActivity: MapActivity, name: String): Boolean {
			val app = mapActivity.app
			val loaded = app.rendererRegistry.getRenderer(name)
			if (loaded == null) {
				app.showShortToastMessage(R.string.renderer_load_exception)
				return false
			}
			app.settings.RENDERER.set(name)
			app.rendererRegistry.setCurrentSelectedRender(loaded)
			mapActivity.refreshMapComplete()
			return true
		}

		@JvmStatic
		@JvmOverloads
		fun showInstance(manager: FragmentManager, listener: SelectStyleListener? = null) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = SelectMapStyleBottomSheetDialogFragment()
				fragment.selectStyleListener = listener
				fragment.show(manager, TAG)
			}
		}
	}
}
