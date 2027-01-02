package net.osmand.plus.configmap

import android.view.View
import androidx.fragment.app.FragmentManager
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.utils.AndroidUtils
import kotlin.math.roundToInt

class MapMagnifierBottomSheet : MapChoiceBottomSheet() {

	private val rows = LinkedHashMap<Int, View>()

	override fun getPreferences(): List<OsmandPreference<*>> = listOf(osmandSettings.MAP_DENSITY)

	override fun getTitle(): String = getString(R.string.map_magnifier)

	override fun isMapDraggable(): Boolean = true

	override fun createChoiceRows() {
		rows.clear()
		val initial = initialValues.first()?.let { toPercent(osmandSettings.MAP_DENSITY.parseString(it)) }
		for (percent in (PERCENTS + listOfNotNull(initial)).toSortedSet()) {
			rows[percent] = addRadioRow("$percent %") {
				if (percent != getSelectedPercent()) {
					preview { osmandSettings.MAP_DENSITY.set(percent / 100f) }
				}
			}
		}
	}

	override fun getSelectedRow(): View? = rows[getSelectedPercent()]

	override fun bindRows() = rows.forEach { (percent, row) -> bindRadioRow(row, percent == getSelectedPercent()) }

	override fun refreshPreview(activity: MapActivity) {
		if (!activity.mapView.isCarView) {
			activity.mapView.applyDisplayScaleSettings()
		}
	}

	private fun getSelectedPercent(): Int = toPercent(osmandSettings.MAP_DENSITY.get())

	private fun toPercent(density: Float): Int = (density * 100).roundToInt()

	companion object {
		private val TAG: String = MapMagnifierBottomSheet::class.java.simpleName
		private val PERCENTS = listOf(25, 33, 50, 75, 100, 125, 150, 200, 300, 400)

		@JvmStatic
		fun showInstance(manager: FragmentManager) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				MapMagnifierBottomSheet().show(manager, TAG)
			}
		}
	}
}
