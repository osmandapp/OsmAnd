package net.osmand.plus.mapfocus

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.radiobutton.MaterialRadioButton
import net.osmand.plus.R
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.widgets.ui.SegmentedList

class MapFocusBottomSheet : BaseMapFocusBottomSheet() {

	override fun getTitleRes(): Int = R.string.map_focus

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
		val view = super.onCreateView(inflater, container, savedInstanceState)
		mainView.findViewById<View>(R.id.secondary_button).isVisible = false
		mainView.findViewById<MaterialButton>(R.id.primary_button).apply {
			setText(R.string.map_focus_new)
			(layoutParams as LinearLayout.LayoutParams).marginStart = 0
			setOnClickListener { edit(null) }
		}
		updateRows()
		return view
	}

	override fun onStart() {
		super.onStart()
		dialog?.window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
	}

	fun updateRows() {
		rows.removeAllViews()
		val active = manager.getActive()
		val ids = arguments?.getStringArrayList(FOCUS_IDS_KEY)
		addRow(getString(R.string.shared_string_off), null, active == null, null)
		manager.getAvailableFocuses()
			.filter { ids == null || it.id in ids || it.id == active?.id }
			.forEach { addRow(it.name, manager.getDescription(it), it.id == active?.id, it) }
		SegmentedList.apply(rows)
	}

	private fun addRow(title: String, description: String?, selected: Boolean, focus: MapFocus?) {
		val row = createRow()
		val container = row.view as LinearLayout
		row.setIcon(null)
		row.setTitle(title)
		row.setSubtitle(description)
		row.setOnClickListener {
			manager.activate(focus)
			updateRows()
		}
		val radioButton = MaterialRadioButton(container.context).apply {
			isChecked = selected
			isClickable = false
			isFocusable = false
			minWidth = 0
			minimumWidth = 0
		}
		container.addView(radioButton, 0, LinearLayout.LayoutParams(
			LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
			marginEnd = resources.getDimensionPixelSize(R.dimen.content_padding)
		})
		if (focus != null) {
			container.addView(createEditButton(container, focus))
		}
		rows.addView(container)
	}

	private fun createEditButton(container: View, focus: MapFocus): View {
		val size = resources.getDimensionPixelSize(R.dimen.ui_row_min_height)
		return ImageView(container.context).apply {
			layoutParams = LinearLayout.LayoutParams(size, size)
			scaleType = ImageView.ScaleType.CENTER
			setImageResource(R.drawable.ic_action_edit_outlined)
			setColorFilter(MaterialColors.getColor(container, com.google.android.material.R.attr.colorOnSurfaceVariant))
			contentDescription = getString(R.string.shared_string_edit)
			setBackgroundResource(AndroidUtils.resolveAttribute(container.context,
				androidx.appcompat.R.attr.selectableItemBackgroundBorderless))
			setOnClickListener { edit(focus.id) }
		}
	}

	private fun edit(id: String?) {
		EditMapFocusFragment.showInstance(parentFragmentManager, id) {
			if (id == null) {
				manager.activate(it)
			}
		}
	}

	companion object {
		@JvmField
		val TAG: String = MapFocusBottomSheet::class.java.simpleName
		private const val FOCUS_IDS_KEY = "focus_ids"

		@JvmStatic
		@JvmOverloads
		fun showInstance(manager: FragmentManager, focusIds: List<String>? = null) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = MapFocusBottomSheet()
				fragment.arguments = Bundle().apply {
					putStringArrayList(FOCUS_IDS_KEY, focusIds?.let { ArrayList(it) })
				}
				fragment.show(manager, TAG)
			}
		}
	}
}
