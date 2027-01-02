package net.osmand.plus.configmap

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import net.osmand.plus.R
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.widgets.ui.SettingRow

class MapLanguageBottomSheet : MapChoiceBottomSheet() {

	private val rows = LinkedHashMap<String, View>()
	private var languages: Map<String, String> = emptyMap()
	private var filter = ""
	private var transliterate = false
	private var transliterateChosen = false
	private var showLocalNames = false
	private lateinit var transliterateRow: SettingRow
	private lateinit var localNamesRow: SettingRow

	override fun getPreferences(): List<OsmandPreference<*>> = listOf(
		osmandSettings.MAP_PREFERRED_LOCALE, osmandSettings.MAP_TRANSLITERATE_NAMES, osmandSettings.MAP_SHOW_LOCAL_NAMES)

	override fun getTitle(): String = getString(R.string.map_locale)

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		transliterate = savedInstanceState?.getBoolean(TRANSLITERATE_KEY) ?: osmandSettings.MAP_TRANSLITERATE_NAMES.get()
		transliterateChosen = savedInstanceState?.getBoolean(TRANSLITERATE_CHOSEN_KEY)
			?: osmandSettings.MAP_TRANSLITERATE_NAMES.isSet
		showLocalNames = savedInstanceState?.getBoolean(LOCAL_NAMES_KEY) ?: osmandSettings.MAP_SHOW_LOCAL_NAMES.get()
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putBoolean(TRANSLITERATE_KEY, transliterate)
		outState.putBoolean(TRANSLITERATE_CHOSEN_KEY, transliterateChosen)
		outState.putBoolean(LOCAL_NAMES_KEY, showLocalNames)
	}

	override fun createChoiceRows() {
		rows.clear()
		languages = ConfigureMapUtils.getSorterMapLanguages(osmandApp)
		for ((id, name) in languages) {
			rows[id] = addRadioRow(name) { select(id) }
		}
		transliterateRow = addSwitchRow(R.string.use_latin_name_if_missing) {
			transliterate = !transliterate
			transliterateChosen = true
		}
		localNamesRow = addSwitchRow(R.string.show_local_names) { showLocalNames = !showLocalNames }
		addFilterField {
			filter = it
			bindRows()
		}
	}

	private fun addSwitchRow(titleId: Int, onToggle: () -> Unit): SettingRow {
		val row = SettingRow(addRow(R.layout.item_ui_setting_row))
		row.view.findViewById<View>(R.id.icon).visibility = View.INVISIBLE
		row.setTitle(titleId)
		row.setOnClickListener {
			onToggle()
			preview { writeLanguage(getSelectedLanguage()) }
		}
		return row
	}

	override fun getSelectedRow(): View? = rows[getSelectedLanguage()]

	private fun getSelectedLanguage(): String = osmandSettings.MAP_PREFERRED_LOCALE.get()

	private fun select(id: String) {
		if (id != getSelectedLanguage()) {
			if (!transliterateChosen) {
				transliterate = id == "en"
			}
			preview { writeLanguage(id) }
		}
	}

	private fun writeLanguage(id: String) {
		osmandSettings.MAP_PREFERRED_LOCALE.set(id)
		osmandSettings.MAP_TRANSLITERATE_NAMES.set(id.isNotEmpty() && transliterate)
		osmandSettings.MAP_SHOW_LOCAL_NAMES.set(id.isNotEmpty() && showLocalNames)
	}

	override fun resetPreferences() {
		super.resetPreferences()
		transliterate = false
		transliterateChosen = false
		showLocalNames = false
	}

	override fun bindRows() {
		val selected = getSelectedLanguage()
		for ((id, row) in rows) {
			bindRadioRow(row, id == selected)
			row.isVisible = matchesFilter(id)
		}
		val hasOptions = selected.isNotEmpty() && matchesFilter(selected)
		placeAfterSelected(rows[selected])
		transliterateRow.view.isVisible = hasOptions
		localNamesRow.view.isVisible = hasOptions
		transliterateRow.setChecked(transliterate)
		localNamesRow.setChecked(showLocalNames)
		updateGroups()
	}

	private fun matchesFilter(id: String): Boolean =
		filter.isEmpty() || languages[id].orEmpty().contains(filter, true) || id.equals(filter, true)

	private fun placeAfterSelected(selectedRow: View?) {
		val group = selectedRow?.parent as? ViewGroup ?: return
		if (group.indexOfChild(transliterateRow.view) == group.indexOfChild(selectedRow) + 1) {
			return
		}
		group.removeView(transliterateRow.view)
		group.removeView(localNamesRow.view)
		val index = group.indexOfChild(selectedRow) + 1
		group.addView(transliterateRow.view, index)
		group.addView(localNamesRow.view, index + 1)
	}

	companion object {
		private val TAG: String = MapLanguageBottomSheet::class.java.simpleName
		private const val TRANSLITERATE_KEY = "transliterate"
		private const val TRANSLITERATE_CHOSEN_KEY = "transliterate_chosen"
		private const val LOCAL_NAMES_KEY = "local_names"

		@JvmStatic
		fun showInstance(manager: FragmentManager) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				MapLanguageBottomSheet().show(manager, TAG)
			}
		}
	}
}
