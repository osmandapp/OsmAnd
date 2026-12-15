package net.osmand.plus.settings.datastorage

import android.os.Bundle
import android.util.Pair
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.fragment.app.FragmentManager
import com.google.android.material.appbar.MaterialToolbar
import net.osmand.plus.R
import net.osmand.plus.base.BaseFullScreenDialogFragment
import net.osmand.plus.settings.backend.backup.items.FileSettingsItem.FileSubtype
import net.osmand.plus.settings.enums.ThemeUsageContext
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.InsetTarget
import net.osmand.plus.utils.InsetTargetsCollection
import net.osmand.plus.widgets.ui.GroupHeaderView
import net.osmand.plus.widgets.ui.ScreenDescriptionView
import net.osmand.plus.widgets.ui.SegmentedList
import net.osmand.plus.widgets.ui.SettingRow

/**
 * Files that a move of the OsmAnd data folder could not copy, by folder, with the reason.
 * They stay in the old folder.
 */
class NotCopiedFilesFragment : BaseFullScreenDialogFragment() {

	override fun getThemeId(): Int =
		if (nightMode) R.style.OsmandMaterialDarkTheme else R.style.OsmandMaterialLightTheme

	override fun getDialogThemeId(): Int = getThemeId()

	override fun getStatusBarColorId(): Int =
		if (nightMode) R.color.surface_dark else R.color.surface_light

	override fun getThemeUsageContext(): ThemeUsageContext = ThemeUsageContext.APP

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		val view = themedInflater.inflate(R.layout.fragment_not_copied_files, container, false)
		val args = requireArguments()

		val toolbar: MaterialToolbar = view.findViewById(R.id.toolbar)
		toolbar.setTitle(R.string.not_copied_files)
		toolbar.setNavigationIcon(AndroidUtils.getNavigationIconResId(view.context))
		toolbar.setNavigationContentDescription(R.string.shared_string_close)
		toolbar.setNavigationOnClickListener { dismiss() }

		view.findViewById<ScreenDescriptionView>(R.id.description)
			.setText(getString(R.string.not_copied_files_descr, args.getString(FOLDER_KEY)))

		val paths = args.getStringArray(PATHS_KEY).orEmpty()
		val errors = args.getStringArray(ERRORS_KEY).orEmpty()
		val sizes = args.getLongArray(SIZES_KEY) ?: LongArray(0)
		val files = paths.indices.map { i -> NotCopiedFile(paths[i], errors[i], sizes[i]) }

		val groups: ViewGroup = view.findViewById(R.id.groups)
		val iconColor = AndroidUtils.getColorFromAttr(view.context, R.attr.colorOnSurfaceVariant)
		val folders = files.sortedWith(compareBy({ it.folder.lowercase() }, { it.name.lowercase() })).groupBy { it.folder }
		for ((folder, folderFiles) in folders) {
			val header = GroupHeaderView(view.context)
			header.setTitle(folder.ifEmpty { "/" })
			if (groups.childCount > 0) {
				header.layoutParams = LinearLayout.LayoutParams(
					ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
				).apply { topMargin = resources.getDimensionPixelSize(R.dimen.ui_group_gap) }
			}
			groups.addView(header)

			val rows = LinearLayout(view.context)
			rows.orientation = LinearLayout.VERTICAL
			for (file in folderFiles) {
				val rowView = themedInflater.inflate(R.layout.item_ui_setting_row, rows, false)
				rowView.isClickable = false
				rowView.isFocusable = false
				val row = SettingRow(rowView)
				row.setIcon(FileSubtype.getSubtypeByFileName(file.path).iconId, iconColor)
				row.setTitle(file.name)
				row.setSubtitle(AndroidUtils.formatSize(app, file.size) + " • " + getReason(file))
				rows.addView(rowView)
			}
			SegmentedList.apply(rows)
			groups.addView(rows)
		}
		return view
	}

	private fun getReason(file: NotCopiedFile): String {
		val chars = file.name.filter { it in NOT_ALLOWED_CHARS }.toSet().joinToString(" ")
		val error = file.error
		return when {
			chars.isNotEmpty() -> getString(R.string.file_name_not_allowed_chars, chars)
			error.contains("ENOSPC") -> getString(R.string.export_not_enough_space)
			// "<target path>: open failed: EINVAL (Invalid argument)" - the path is on the screen already
			else -> error.substringAfter(file.path + ": ")
		}
	}

	override fun getInsetTargets(): InsetTargetsCollection {
		val collection = InsetTargetsCollection()
		collection.add(InsetTarget.createRootInset())
		collection.add(InsetTarget.createScrollable(R.id.scroll_view))
		return collection
	}

	override fun getAnalyticsScreen() = "not_copied_files"

	private class NotCopiedFile(path: String, val error: String, val size: Long) {
		val path = path.removePrefix("/")
		val folder = this.path.substringBeforeLast('/', "")
		val name = this.path.substringAfterLast('/')
	}

	companion object {
		private val TAG = NotCopiedFilesFragment::class.java.simpleName
		private const val FOLDER_KEY = "folder"
		private const val PATHS_KEY = "paths"
		private const val ERRORS_KEY = "errors"
		private const val SIZES_KEY = "sizes"

		/** Characters that FAT and exFAT SD cards do not allow in file names. */
		private const val NOT_ALLOWED_CHARS = "\\:?*\"<>|"

		@JvmStatic
		fun showInstance(
			manager: FragmentManager,
			oldFolder: String,
			errors: Map<String, Pair<String, Long>>
		) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val entries = errors.entries.toList()
				val fragment = NotCopiedFilesFragment()
				fragment.arguments = Bundle().apply {
					putString(FOLDER_KEY, oldFolder)
					putStringArray(PATHS_KEY, entries.map { it.key }.toTypedArray())
					putStringArray(ERRORS_KEY, entries.map { it.value.first ?: "" }.toTypedArray())
					putLongArray(SIZES_KEY, entries.map { it.value.second ?: 0L }.toLongArray())
				}
				fragment.show(manager, TAG)
			}
		}
	}
}
