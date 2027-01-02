package net.osmand.plus.configmap

import android.view.View
import androidx.fragment.app.FragmentManager
import net.osmand.plus.R
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.settings.enums.DayNightMode
import net.osmand.plus.utils.AndroidUtils
import java.text.DateFormat

class MapModeBottomSheet : MapChoiceBottomSheet() {

	private val rows = LinkedHashMap<DayNightMode, View>()

	override fun getPreferences(): List<OsmandPreference<*>> = listOf(osmandSettings.DAYNIGHT_MODE)

	override fun getTitle(): String = getString(R.string.map_mode)

	override fun createChoiceRows() {
		rows.clear()
		for (mode in DayNightMode.values()) {
			rows[mode] = addRadioRow(mode.toHumanString(requireContext())) {
				if (mode != osmandSettings.DAYNIGHT_MODE.get()) {
					preview { osmandSettings.DAYNIGHT_MODE.set(mode) }
				}
			}
		}
	}

	override fun getSelectedRow(): View? = rows[osmandSettings.DAYNIGHT_MODE.get()]

	override fun bindRows() {
		val selected = osmandSettings.DAYNIGHT_MODE.get()
		rows.forEach { (mode, row) -> bindRadioRow(row, mode == selected, if (mode == selected) getSummary(mode) else null) }
	}

	private fun getSummary(mode: DayNightMode): String =
		listOfNotNull(getString(mode.summaryRes), if (mode.isAuto) getSunriseSunset() else null).joinToString("\n")

	private fun getSunriseSunset(): String? {
		val times = osmandApp.daynightHelper.sunriseSunset ?: return null
		val sunrise = times.sunrise ?: return null
		val sunset = times.sunset ?: return null
		val format = DateFormat.getTimeInstance(DateFormat.SHORT)
		return getString(R.string.ltr_or_rtl_combine_via_comma,
			getString(R.string.ltr_or_rtl_combine_via_dash, getString(R.string.shared_string_sunrise), format.format(sunrise)),
			getString(R.string.ltr_or_rtl_combine_via_dash, getString(R.string.shared_string_sunset), format.format(sunset)))
	}

	override fun getAnalyticsScreen(): String = "map_mode"

	companion object {
		private val TAG: String = MapModeBottomSheet::class.java.simpleName

		@JvmStatic
		fun showInstance(manager: FragmentManager) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				MapModeBottomSheet().show(manager, TAG)
			}
		}
	}
}
