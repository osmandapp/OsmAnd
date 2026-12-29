package net.osmand.plus.configmap

import android.content.DialogInterface
import android.os.Bundle
import android.view.View
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import com.google.android.material.slider.Slider
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.settings.backend.preferences.CommonPreference
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.UiUtilities
import net.osmand.plus.widgets.ui.SettingRow
import net.osmand.util.Algorithms
import kotlin.math.roundToInt

class MapSourceBottomSheet : MapChoiceBottomSheet() {

	interface SourceListener {

		fun getPreferences(): List<OsmandPreference<*>>

		fun getSelectedKey(): String?

		fun selectSource(key: String)

		fun refreshLayers(activity: MapActivity)

		fun onSourceApplied(activity: MapActivity)

		fun onActionClicked(activity: MapActivity, key: String)

		fun onClosed()
	}

	private val rows = LinkedHashMap<String, View>()
	private var sources: Map<String, String> = emptyMap()
	private var actions: Map<String, String> = emptyMap()
	private var transparency: CommonPreference<Int>? = null
	private var listener: SourceListener? = null
	private var filter = ""

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		if (listener == null) {
			dismissAllowingStateLoss()
		}
	}

	override fun getTitle(): String = getString(requireArguments().getInt(TITLE_ID_KEY))

	override fun getPreferences(): List<OsmandPreference<*>> =
		listener?.getPreferences().orEmpty() + listOfNotNull(transparency)

	override fun isResettable(): Boolean = transparency == null

	override fun createChoiceRows() {
		rows.clear()
		for ((key, title) in sources) {
			rows[key] = addRadioRow(title) {
				if (key != listener?.getSelectedKey()) {
					preview { listener?.selectSource(key) }
				}
			}
		}
		addFilterField {
			filter = it
			bindRows()
		}
		startGroup()
		for ((key, title) in actions) {
			val row = SettingRow(addRow(R.layout.item_ui_setting_row))
			row.setIcon(null)
			row.setTitle(title)
			row.setOnClickListener {
				val activity = mapActivity
				dismiss()
				if (activity != null) {
					listener?.onActionClicked(activity, key)
				}
			}
		}
	}

	override fun isMapDraggable(): Boolean = transparency != null || super.isMapDraggable()

	override fun onMapControlsAdded(controls: View) {
		val preference = transparency ?: return
		val slider = controls.findViewById<Slider>(R.id.preview_slider)
		slider.isVisible = true
		slider.valueTo = MAX_TRANSPARENCY
		slider.value = preference.get().toFloat()
		slider.contentDescription = getString(if (preference == osmandSettings.MAP_OVERLAY_TRANSPARENCY)
			R.string.overlay_transparency else R.string.map_transparency)
		UiUtilities.setupSlider(slider, nightMode, appMode.getProfileColor(nightMode))
		slider.addOnChangeListener { _, value, fromUser ->
			if (fromUser) {
				preview(::refreshTransparency) { preference.set(value.roundToInt()) }
			}
		}
	}

	private fun refreshTransparency(activity: MapActivity) {
		activity.mapLayers.mapControlsLayer.mapTransparencyHelper.updateTransparencySliderValue()
		activity.refreshMap()
	}

	override fun getSelectedRow(): View? = rows[listener?.getSelectedKey()]

	override fun bindRows() {
		val selectedKey = listener?.getSelectedKey()
		for ((key, row) in rows) {
			bindRadioRow(row, Algorithms.stringsEqual(key, selectedKey))
			row.isVisible = sources[key].orEmpty().contains(filter, true)
		}
		updateGroups()
	}

	override fun refreshPreview(activity: MapActivity) {
		listener?.refreshLayers(activity)
		if (transparency != null) {
			refreshTransparency(activity)
		}
	}

	override fun onApplied(activity: MapActivity) {
		listener?.onSourceApplied(activity)
	}

	override fun onDismiss(dialog: DialogInterface) {
		super.onDismiss(dialog)
		listener?.onClosed()
	}

	companion object {
		private val TAG: String = MapSourceBottomSheet::class.java.simpleName
		private const val TITLE_ID_KEY = "title_id"
		private const val MAX_TRANSPARENCY = 255f

		@JvmStatic
		fun showInstance(
			manager: FragmentManager, @StringRes titleId: Int,
			sources: Map<String, String>, actions: Map<String, String>,
			transparency: CommonPreference<Int>?, listener: SourceListener
		) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = MapSourceBottomSheet()
				fragment.arguments = Bundle().apply { putInt(TITLE_ID_KEY, titleId) }
				fragment.sources = sources
				fragment.actions = actions
				fragment.transparency = transparency
				fragment.listener = listener
				fragment.show(manager, TAG)
			}
		}
	}
}
