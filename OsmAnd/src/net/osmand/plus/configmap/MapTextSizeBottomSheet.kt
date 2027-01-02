package net.osmand.plus.configmap

import android.view.View
import androidx.fragment.app.FragmentManager
import net.osmand.plus.R
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.utils.AndroidUtils
import kotlin.math.abs

class MapTextSizeBottomSheet : MapChoiceBottomSheet() {

	private val rows = LinkedHashMap<Float, View>()

	override fun getPreferences(): List<OsmandPreference<*>> = listOf(osmandSettings.TEXT_SCALE)

	override fun getTitle(): String = getString(R.string.text_size)

	override fun createChoiceRows() {
		rows.clear()
		for (scale in SCALES) {
			rows[scale] = addRadioRow("${(scale * 100).toInt()} %") {
				if (!isSelected(scale)) {
					preview { osmandSettings.TEXT_SCALE.set(scale) }
				}
			}
		}
	}

	override fun getSelectedRow(): View? = rows.entries.firstOrNull { isSelected(it.key) }?.value

	override fun bindRows() = rows.forEach { (scale, row) -> bindRadioRow(row, isSelected(scale)) }

	private fun isSelected(scale: Float): Boolean = abs(osmandSettings.TEXT_SCALE.get() - scale) < 0.05f

	companion object {
		private val TAG: String = MapTextSizeBottomSheet::class.java.simpleName
		private val SCALES = listOf(0.33f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f)

		@JvmStatic
		fun showInstance(manager: FragmentManager) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				MapTextSizeBottomSheet().show(manager, TAG)
			}
		}
	}
}
