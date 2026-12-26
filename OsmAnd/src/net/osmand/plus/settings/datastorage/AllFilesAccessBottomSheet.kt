package net.osmand.plus.settings.datastorage

import android.os.Bundle
import android.text.BidiFormatter
import androidx.core.os.bundleOf
import androidx.fragment.app.FragmentManager
import net.osmand.plus.R
import net.osmand.plus.base.bottomsheetmenu.simpleitems.LongDescriptionItem
import net.osmand.plus.base.bottomsheetmenu.simpleitems.TitleItem
import net.osmand.plus.settings.bottomsheets.BasePreferenceBottomSheet
import net.osmand.plus.settings.bottomsheets.SelectFolderBottomSheet
import net.osmand.plus.utils.AndroidUtils
import java.io.File

/** Stays open while the user is in the system settings and continues once the access is granted. */
class AllFilesAccessBottomSheet : BasePreferenceBottomSheet() {

	private val directory get() = requireArguments().getString(SelectFolderBottomSheet.NEW_PATH)!!

	override fun createMenuItems(savedInstanceState: Bundle?) {
		items.add(TitleItem(getString(R.string.all_files_access_title)))
		val path = BidiFormatter.getInstance().unicodeWrap(directory)
		items.add(LongDescriptionItem(getString(R.string.all_files_access_description, path)))
	}

	override fun onResume() {
		super.onResume()
		if (!AllFilesAccess(app).isMissingFor(File(directory))) {
			useDirectory()
			dismiss()
		}
	}

	override fun getDismissButtonTextId() = R.string.shared_string_skip

	override fun onDismissButtonClickAction() {
		useDirectory()
	}

	override fun getRightBottomButtonTextId() = R.string.give_permission

	override fun onRightBottomButtonClick() {
		AllFilesAccess(app).request(requireActivity())
	}

	private fun useDirectory() {
		val preference = preference ?: return
		(targetFragment as? DataStorageFragment)?.onPreferenceChange(preference, requireArguments())
	}

	companion object {
		const val TAG = "AllFilesAccessBottomSheet"

		@JvmStatic
		fun showInstance(manager: FragmentManager, target: DataStorageFragment, directory: String) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = AllFilesAccessBottomSheet()
				// The result of SelectFolderBottomSheet, sent again after the question is answered
				fragment.arguments = bundleOf(
					PREFERENCE_ID to DataStorageHelper.MANUALLY_SPECIFIED,
					SelectFolderBottomSheet.TAG to true,
					SelectFolderBottomSheet.PATH_CHANGED to true,
					SelectFolderBottomSheet.NEW_PATH to directory,
					TAG to true
				)
				fragment.setTargetFragment(target, 0)
				fragment.setUsedOnMap(false)
				fragment.show(manager, TAG)
			}
		}
	}
}
