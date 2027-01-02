package net.osmand.plus.configmap

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import net.osmand.ResultMatcher
import net.osmand.map.TileSourceManager.TileSourceTemplate
import net.osmand.plus.R
import net.osmand.plus.utils.AndroidUtils

class InstallMapSourcesBottomSheet : MapPreviewBottomSheet() {

	private val rows = LinkedHashMap<TileSourceTemplate, View>()
	private val selected = LinkedHashSet<TileSourceTemplate>()
	private var templates: List<TileSourceTemplate> = emptyList()
	private var resultMatcher: ResultMatcher<TileSourceTemplate>? = null
	private var applyButton: MaterialButton? = null

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		if (templates.isEmpty()) {
			dismissAllowingStateLoss()
		}
	}

	override fun getTitle(): String = getString(R.string.select_tile_source_to_install)

	override fun createRows() {
		rows.clear()
		val installed = osmandSettings.tileSourceEntries.keys
		for (template in templates) {
			val row = addRow(R.layout.item_ui_checkbox_row)
			row.findViewById<TextView>(R.id.title).text = template.name
			row.findViewById<TextView>(R.id.subtitle).apply {
				setText(R.string.tile_source_already_installed)
				isVisible = template.name in installed
			}
			row.findViewById<View>(R.id.row_card).setOnClickListener {
				if (!selected.remove(template)) {
					selected.add(template)
				}
				bindRow(template, row)
			}
			rows[template] = row
		}
		addFilterField { filter ->
			rows.forEach { (template, row) -> row.isVisible = template.name.contains(filter, true) }
			updateGroups()
		}
		applyButton = addApplyButton { install() }
		rows.forEach { (template, row) -> bindRow(template, row) }
	}

	private fun bindRow(template: TileSourceTemplate, row: View) {
		val checked = template in selected
		row.findViewById<MaterialCheckBox>(R.id.checkbox).isChecked = checked
		ViewCompat.setStateDescription(row.findViewById(R.id.row_card),
			getString(if (checked) R.string.shared_string_selected else R.string.shared_string_not_selected))
		applyButton?.isEnabled = selected.isNotEmpty()
	}

	private fun install() {
		dismiss()
		templates.filter { it in selected && osmandSettings.installTileSource(it) }
			.forEach { resultMatcher?.publish(it) }
		resultMatcher?.publish(null)
	}

	companion object {
		private val TAG: String = InstallMapSourcesBottomSheet::class.java.simpleName

		@JvmStatic
		fun showInstance(
			manager: FragmentManager, templates: List<TileSourceTemplate>,
			resultMatcher: ResultMatcher<TileSourceTemplate>?
		) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = InstallMapSourcesBottomSheet()
				fragment.templates = templates
				fragment.resultMatcher = resultMatcher
				fragment.show(manager, TAG)
			}
		}
	}
}
