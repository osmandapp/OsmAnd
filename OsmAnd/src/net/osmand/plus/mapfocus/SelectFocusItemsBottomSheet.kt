package net.osmand.plus.mapfocus

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.FragmentManager
import com.google.android.material.checkbox.MaterialCheckBox
import net.osmand.plus.R
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.widgets.ui.SegmentedList

class SelectFocusItemsBottomSheet : BaseMapFocusBottomSheet() {

	private val selected = LinkedHashMap<MapFocusItemType, LinkedHashSet<String>>()
	private var items: List<MapFocusItem> = emptyList()
	private var query = ""

	override fun getTitleRes(): Int = selected.keys.first().titleId

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val state = savedInstanceState ?: requireArguments()
		for (type in MapFocusItemType.entries) {
			state.getStringArrayList(type.name)?.let { selected[type] = LinkedHashSet(it) }
		}
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		selected.forEach { (type, ids) -> outState.putStringArrayList(type.name, ArrayList(ids)) }
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
		val view = super.onCreateView(inflater, container, savedInstanceState)
		mainView.findViewById<View>(R.id.secondary_button).setOnClickListener { dismiss() }
		mainView.findViewById<View>(R.id.primary_button).setOnClickListener {
			val editor = parentFragmentManager.findFragmentByTag(EditMapFocusFragment.TAG)
			(editor as? EditMapFocusFragment)?.onItemsSelected(selected.mapValues { it.value.toList() })
			dismiss()
		}
		mainView.findViewById<EditText>(R.id.search_edit).doAfterTextChanged {
			query = it.toString().trim()
			updateRows()
		}
		showItems()
		if (MapFocusItemType.SMART_FOLDERS in selected) {
			manager.loadSmartFolders { if (isAdded) showItems() }
		}
		return view
	}

	override fun onStart() {
		super.onStart()
		dialog?.window?.apply {
			addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
			setDimAmount(0.30f)
		}
	}

	private fun showItems() {
		items = manager.getAvailableItems(selected.keys.toList())
		mainView.findViewById<View>(R.id.search_layout).isVisible = items.size > MIN_ITEMS_TO_SEARCH
		updateRows()
	}

	private fun updateRows() {
		rows.removeAllViews()
		items.filter { query.isEmpty() || it.name.contains(query, ignoreCase = true) }.forEach { addRow(it) }
		if (rows.childCount == 0) {
			val row = createRow()
			row.setIcon(null)
			row.setTitle(if (items.isEmpty()) R.string.map_focus_nothing_to_select else R.string.search_nothing_found)
			row.setRowEnabled(false)
			rows.addView(row.view)
		}
		SegmentedList.apply(rows)
	}

	private fun addRow(item: MapFocusItem) {
		val ids = selected.getValue(item.type)
		val row = createRow()
		val container = row.view as LinearLayout
		row.setIcon(item.iconId, item.color)
		row.setTitle(item.name)
		row.setSubtitle(item.description)

		val checkBox = MaterialCheckBox(container.context).apply {
			isChecked = item.id in ids
			isClickable = false
			isFocusable = false
			minWidth = 0
			minimumWidth = 0
		}
		container.addView(checkBox)
		row.setOnClickListener {
			if (!ids.remove(item.id)) {
				ids.add(item.id)
			}
			checkBox.isChecked = item.id in ids
		}
		rows.addView(container)
	}

	companion object {
		private val TAG: String = SelectFocusItemsBottomSheet::class.java.simpleName
		private const val MIN_ITEMS_TO_SEARCH = 8

		fun showInstance(manager: FragmentManager, selected: Map<MapFocusItemType, List<String>>) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = SelectFocusItemsBottomSheet()
				fragment.arguments = Bundle().apply {
					selected.forEach { (type, ids) -> putStringArrayList(type.name, ArrayList(ids)) }
				}
				fragment.show(manager, TAG)
			}
		}
	}
}
