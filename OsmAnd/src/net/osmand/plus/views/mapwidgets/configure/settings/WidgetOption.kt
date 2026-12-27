package net.osmand.plus.views.mapwidgets.configure.settings

import android.content.Context
import androidx.annotation.StringRes
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.preferences.OsmandPreference

class WidgetOption<T : Enum<T>>(
	@param:StringRes @field:StringRes val titleId: Int,
	private val pref: OsmandPreference<T>,
	private val values: List<T>,
	private val getValueTitleId: (T) -> Int
) {
	var selectedIndex = 0

	fun load(appMode: ApplicationMode) {
		selectedIndex = pref.getModeValue(appMode).ordinal
	}

	fun save(appMode: ApplicationMode) {
		pref.setModeValue(appMode, values[selectedIndex])
	}

	fun getValueTitles(context: Context): Array<CharSequence> =
		values.map { context.getString(getValueTitleId(it)) }.toTypedArray()
}
