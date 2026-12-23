package net.osmand.plus.mapfocus

import android.os.Bundle
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.FragmentManager
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import net.osmand.plus.R
import net.osmand.plus.base.BaseFullScreenDialogFragment
import net.osmand.plus.configmap.tracks.TracksTabsFragment
import net.osmand.plus.configmap.tracks.TracksTabsFragment.TracksSelectionListener
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.widgets.ui.SegmentedList
import net.osmand.plus.widgets.ui.SettingRow
import org.json.JSONObject

class EditMapFocusFragment : BaseFullScreenDialogFragment(), TracksSelectionListener {

	private lateinit var draft: MapFocus
	private lateinit var materialInflater: LayoutInflater
	private var autoName = true
	private var settingName = false
	private var onSaved: ((MapFocus) -> Unit)? = null

	private val manager: MapFocusManager
		get() = app.mapFocusManager

	private val isNew: Boolean
		get() = manager.getItem(draft.id) == null

	override fun getThemeId(): Int =
		if (nightMode) R.style.OsmandMaterialDarkTheme else R.style.OsmandMaterialLightTheme

	override fun getStatusBarColorId(): Int = if (nightMode) R.color.surface_dark else R.color.surface_light

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val saved = savedInstanceState?.getString(DRAFT_KEY)
		draft = if (saved != null) {
			manager.fromJson(JSONObject(saved))
		} else {
			val id = arguments?.getString(FOCUS_ID_KEY)
			manager.getItem(id) ?: manager.getActive()?.takeIf { it.id == id } ?: MapFocus(manager.createId(), "")
		}
		autoName = savedInstanceState?.getBoolean(AUTO_NAME_KEY)
			?: (draft.name.isEmpty() || draft.name == manager.getDefaultName(draft))
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putString(DRAFT_KEY, manager.toJson(draft).toString())
		outState.putBoolean(AUTO_NAME_KEY, autoName)
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		materialInflater = LayoutInflater.from(ContextThemeWrapper(requireActivity(), themeId))
		val view = materialInflater.inflate(R.layout.fragment_edit_map_focus, container, false)
		setupToolbar(view)
		setupName(view)
		setupToggle(view.findViewById(R.id.favorites_toggle), draft.hideOtherFavorites) {
			draft = draft.copy(hideOtherFavorites = it)
		}
		setupToggle(view.findViewById(R.id.tracks_toggle), draft.hideOtherTracks) {
			draft = draft.copy(hideOtherTracks = it)
		}
		view.findViewById<View>(R.id.save_button).setOnClickListener { save() }
		updateRows(view)
		return view
	}

	override fun onStart() {
		super.onStart()
		AndroidUiHelper.setStatusBarContentColor(dialog?.window?.decorView, nightMode)
	}

	private fun setupToolbar(view: View) {
		val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
		toolbar.setTitle(if (isNew) R.string.map_focus_new else R.string.map_focus_edit)
		toolbar.setNavigationContentDescription(R.string.access_shared_string_navigate_up)
		toolbar.setNavigationOnClickListener { dismiss() }
		if (!isNew) {
			toolbar.menu.add(R.string.shared_string_delete).apply {
				icon = getPaintedIcon(R.drawable.ic_action_delete_outlined,
					MaterialColors.getColor(toolbar, com.google.android.material.R.attr.colorOnSurfaceVariant))
				setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
				setOnMenuItemClickListener {
					showDeleteDialog()
					true
				}
			}
		}
	}

	private fun setupName(view: View) {
		val editText = view.findViewById<EditText>(R.id.name_edit)
		editText.setText(draft.name)
		editText.doAfterTextChanged {
			if (!settingName) {
				draft = draft.copy(name = it.toString())
				autoName = it.isNullOrBlank()
			}
		}
	}

	private fun setupToggle(group: MaterialButtonToggleGroup, hide: Boolean, onChanged: (Boolean) -> Unit) {
		group.check(if (hide) R.id.hide_button else R.id.keep_button)
		group.addOnButtonCheckedListener { _, checkedId, isChecked ->
			if (isChecked) {
				onChanged(checkedId == R.id.hide_button)
			}
		}
	}

	private fun updateRows(view: View) {
		val container = view.findViewById<LinearLayout>(R.id.content_rows)
		val activeColor = MaterialColors.getColor(container, androidx.appcompat.R.attr.colorPrimary)
		val iconColor = MaterialColors.getColor(container, com.google.android.material.R.attr.colorOnSurfaceVariant)
		container.removeAllViews()
		for (type in MapFocusItemType.entries) {
			val names = manager.getItemNames(draft, type)
			val row = SettingRow(materialInflater.inflate(R.layout.item_ui_setting_row, container, false))
			row.setIcon(type.iconId, if (names.isEmpty()) iconColor else activeColor)
			row.setTitle(type.titleId)
			row.setSubtitle(names.joinToString(", ").ifEmpty { getString(R.string.shared_string_none) })
			row.setOnClickListener { selectItems(type) }
			container.addView(row.view)
		}
		SegmentedList.apply(container)
		view.findViewById<View>(R.id.save_button).isEnabled = !draft.isEmpty()
	}

	private fun selectItems(type: MapFocusItemType) {
		if (type == MapFocusItemType.TRACKS) {
			TracksTabsFragment.showSelectTracksInstance(requireActivity(), draft.tracks, TAG)
		} else {
			SelectFocusItemsBottomSheet.showInstance(parentFragmentManager, type, draft.getItems(type))
		}
	}

	override fun onTracksSelected(paths: List<String>) {
		onItemsSelected(MapFocusItemType.TRACKS, paths.toList())
	}

	fun onItemsSelected(type: MapFocusItemType, ids: List<String>) {
		draft = draft.withItems(type, ids)
		if (autoName) {
			draft = draft.copy(name = manager.getDefaultName(draft))
		}
		view?.let {
			if (autoName) {
				settingName = true
				it.findViewById<EditText>(R.id.name_edit).setText(draft.name)
				settingName = false
			}
			updateRows(it)
		}
	}

	private fun save() {
		val focus = draft.copy(name = draft.name.trim().ifEmpty { manager.getDefaultName(draft) })
		manager.save(focus)
		onSaved?.invoke(focus)
		close()
	}

	private fun showDeleteDialog() {
		MaterialAlertDialogBuilder(materialInflater.context)
			.setTitle(R.string.map_focus_delete)
			.setMessage(manager.getItem(draft.id)?.name)
			.setNegativeButton(R.string.shared_string_cancel, null)
			.setPositiveButton(R.string.shared_string_delete) { _, _ ->
				manager.delete(draft.id)
				close()
			}
			.show()
	}

	private fun close() {
		val sheet = parentFragmentManager.findFragmentByTag(MapFocusBottomSheet.TAG)
		(sheet as? MapFocusBottomSheet)?.updateRows()
		dismiss()
	}

	companion object {
		val TAG: String = EditMapFocusFragment::class.java.simpleName
		private const val FOCUS_ID_KEY = "focus_id"
		private const val DRAFT_KEY = "draft"
		private const val AUTO_NAME_KEY = "auto_name"

		fun showInstance(manager: FragmentManager, focusId: String?, onSaved: ((MapFocus) -> Unit)? = null) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = EditMapFocusFragment()
				fragment.arguments = Bundle().apply { putString(FOCUS_ID_KEY, focusId) }
				fragment.onSaved = onSaved
				fragment.show(manager, TAG)
			}
		}
	}
}
