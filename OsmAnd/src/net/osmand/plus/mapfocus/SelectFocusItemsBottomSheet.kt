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

	private lateinit var type: MapFocusItemType
	private var selected = LinkedHashSet<String>()
	private var items: List<MapFocusItem> = emptyList()
	private var query = ""

	override fun getTitleRes(): Int = type.titleId

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		type = MapFocusItemType.valueOf(requireArguments().getString(TYPE_KEY)!!)
		(savedInstanceState ?: requireArguments()).getStringArrayList(SELECTED_KEY)?.let { selected.addAll(it) }
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putStringArrayList(SELECTED_KEY, ArrayList(selected))
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
		val view = super.onCreateView(inflater, container, savedInstanceState)
		mainView.findViewById<View>(R.id.secondary_button).setOnClickListener { dismiss() }
		mainView.findViewById<View>(R.id.primary_button).setOnClickListener {
			val editor = parentFragmentManager.findFragmentByTag(EditMapFocusFragment.TAG)
			(editor as? EditMapFocusFragment)?.onItemsSelected(type, selected.toList())
			dismiss()
		}
		mainView.findViewById<EditText>(R.id.search_edit).doAfterTextChanged {
			query = it.toString().trim()
			updateRows()
		}
		showItems()
		if (type == MapFocusItemType.SMART_FOLDERS) {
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
		items = manager.getAvailableItems(type)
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
		val row = createRow()
		val container = row.view as LinearLayout
		row.setIcon(item.iconId, item.color)
		row.setTitle(item.name)
		row.setSubtitle(item.description)

		val checkBox = MaterialCheckBox(container.context).apply {
			isChecked = item.id in selected
			isClickable = false
			isFocusable = false
			minWidth = 0
			minimumWidth = 0
		}
		container.addView(checkBox)
		row.setOnClickListener {
			if (!selected.remove(item.id)) {
				selected.add(item.id)
			}
			checkBox.isChecked = item.id in selected
		}
		rows.addView(container)
	}

	companion object {
		private val TAG: String = SelectFocusItemsBottomSheet::class.java.simpleName
		private const val TYPE_KEY = "type"
		private const val SELECTED_KEY = "selected"
		private const val MIN_ITEMS_TO_SEARCH = 8

		fun showInstance(manager: FragmentManager, type: MapFocusItemType, selected: List<String>) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = SelectFocusItemsBottomSheet()
				fragment.arguments = Bundle().apply {
					putString(TYPE_KEY, type.name)
					putStringArrayList(SELECTED_KEY, ArrayList(selected))
				}
				fragment.show(manager, TAG)
			}
		}
	}
}
