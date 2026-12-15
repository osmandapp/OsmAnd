package net.osmand.plus.myplaces.tracks.dialogs

import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentManager
import net.osmand.plus.R
import net.osmand.plus.configmap.tracks.viewholders.TrackViewHolder
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.myplaces.tracks.ItemsSelectionHelper
import net.osmand.plus.myplaces.tracks.dialogs.viewholders.TrackFolderViewHolder
import net.osmand.plus.shared.SharedUtil
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.utils.InsetTarget
import net.osmand.plus.utils.InsetTargetsCollection
import net.osmand.plus.utils.UpdateLocationUtils
import net.osmand.plus.widgets.dialogbutton.DialogButton
import net.osmand.shared.gpx.TrackItem
import net.osmand.shared.gpx.data.TrackFolder
import net.osmand.shared.gpx.data.TracksGroup
import java.io.File

/**
 * Full screen destination picker for moving tracks and track folders in My Places.
 * The list shows the folder being browsed; a tap on a subfolder opens it, back (and the toolbar arrow) goes to the parent,
 * close (✕) leaves the screen from any level, and "Move here" moves the items shown at the bottom into the browsed folder.
 */
class MoveTracksFragment : BaseTrackFolderFragment() {

	private var trackItems: Set<TrackItem> = emptySet()
	private var tracksGroups: Set<TracksGroup> = emptySet()

	private var moveButton: DialogButton? = null
	private var closingTarget = false

	override fun getFragmentTag(): String = TAG

	override fun getLayoutId(): Int = R.layout.fragment_move_tracks

	@ColorRes
	override fun getStatusBarColorId(): Int {
		AndroidUiHelper.setStatusBarContentColor(view, nightMode)
		return ColorUtilities.getStatusBarActiveColorId(nightMode)
	}

	override fun getInsetTargets(): InsetTargetsCollection {
		val collection = super.getInsetTargets()
		// the list ends above the bottom panel, only the panel needs the navigation bar inset
		collection.removeType(InsetTarget.Type.SCROLLABLE)
		collection.replace(InsetTarget.createBottomContainer(R.id.bottom_container))
		return collection
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		setHasOptionsMenu(true)
		requireActivity().onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
			override fun handleOnBackPressed() {
				onBackPressed()
			}
		})
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
		val view = super.onCreateView(inflater, container, savedInstanceState)
		if (view != null) {
			setupAddFolderButton(view)
			setupMovedItem(view)
			moveButton = view.findViewById<DialogButton>(R.id.move_button).apply {
				setOnClickListener { currentDir?.let { moveTo(it) } }
			}
		}
		updateContent()
		return view
	}

	override fun onResume() {
		super.onResume()
		// not in onCreateView: the replaced fragment can reset the action bar in its onDestroyView after that
		setupToolbar()
		updateToolbar()
	}

	override fun setupAdapter(view: View) {
		super.setupAdapter(view)
		adapter.setItemEnabledFilter { item -> item is TrackFolder && !isMovedFolderOrInside(item) }
	}

	override fun getAdapterItems(): MutableList<Any> {
		val items = mutableListOf<Any>()
		selectedFolder?.let { folder ->
			items.addAll(folder.getSubFolders())
			items.addAll(folder.getTrackItems())
		}
		return items
	}

	override fun updateContent() {
		super.updateContent()
		updateToolbar()
		moveButton?.isEnabled = canMoveHere()
	}

	override fun onTracksGroupSelected(group: TracksGroup, selected: Boolean) {
		if (group is TrackFolder && !isMovedFolderOrInside(group)) {
			setSelectedFolder(group)
			updateContent()
		}
	}

	override fun onTrackItemsSelected(items: MutableSet<TrackItem>, selected: Boolean) {
		// tracks are shown only to tell what the folder contains, they are not destinations
	}

	override fun getSelectionHelper(): ItemsSelectionHelper<TrackItem> {
		return ItemsSelectionHelper<TrackItem>().apply { setSelectedItems(trackItems) }
	}

	override fun onTrackFolderAdd(folderName: String?) {
		val dir = currentDir
		if (dir != null && !folderName.isNullOrEmpty()) {
			moveTo(File(dir, folderName))
		}
	}

	override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
		menu.clear()
		if (!isBrowsingRoot()) {
			// in a subfolder the navigation icon goes up, so closing needs its own button
			menu.add(Menu.NONE, CLOSE_ITEM_ID, Menu.NONE, R.string.shared_string_close)
				.setIcon(R.drawable.ic_action_close)
				.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
		}
	}

	override fun onOptionsItemSelected(item: MenuItem): Boolean {
		if (item.itemId == CLOSE_ITEM_ID) {
			dismiss()
			return true
		}
		return super.onOptionsItemSelected(item)
	}

	override fun onDestroy() {
		super.onDestroy()
		if (targetFragment is AvailableTracksFragment) {
			myActivity?.updateToolbar()
		}
	}

	override fun onDestroyView() {
		myActivity?.supportActionBar?.let { actionBar ->
			actionBar.subtitle = null
			// the selection screen styles the action bar itself when it comes back, but not when it is closed too
			if (targetFragment !is TracksSelectionFragment || closingTarget) {
				val colorId = ColorUtilities.getActiveButtonsAndLinksTextColorId(nightMode)
				actionBar.setHomeAsUpIndicator(uiUtilities.getIcon(AndroidUtils.getNavigationIconResId(app), colorId))
				actionBar.setBackgroundDrawable(ColorDrawable(ContextCompat.getColor(app, ColorUtilities.getAppBarColorId(nightMode))))
			}
		}
		moveButton = null
		super.onDestroyView()
	}

	private val currentDir: File?
		get() = selectedFolder?.let { SharedUtil.jFile(it.getDirFile()) }

	private val movedFolderDirs: List<File>
		get() = tracksGroups.filterIsInstance<TrackFolder>().map { SharedUtil.jFile(it.getDirFile()) }

	private fun isMovedFolderOrInside(folder: TrackFolder): Boolean {
		val path = SharedUtil.jFile(folder.getDirFile()).absolutePath
		return movedFolderDirs.any { path == it.absolutePath || path.startsWith(it.absolutePath + File.separator) }
	}

	private fun canMoveHere(): Boolean {
		val dir = currentDir ?: return false
		val trackDirs = trackItems.mapNotNull { item -> item.getFile()?.let { SharedUtil.jFile(it).parentFile } }
		val folderDirs = movedFolderDirs.mapNotNull { it.parentFile }
		return (trackDirs + folderDirs).any { it != dir }
	}

	private fun moveTo(destDir: File) {
		val foldersHelper = trackFoldersHelper ?: return
		val nameTaken = movedFolderDirs.any { it.parentFile != destDir && File(destDir, it.name).exists() }
		if (nameTaken) {
			app.showToastMessage(R.string.favorite_folder_rename_conflict)
			return
		}
		val target = targetFragment
		foldersHelper.moveTracks(trackItems, tracksGroups, destDir) {
			foldersHelper.reloadTracks(true)
			closingTarget = target is TracksSelectionFragment
			dismiss()
			if (target is TracksSelectionFragment) {
				target.dismiss()
			}
			true
		}
	}

	private fun isBrowsingRoot(): Boolean {
		val folder = selectedFolder
		return folder == null || folder == rootFolder || folder.getParentFolder() == null
	}

	private fun onBackPressed() {
		val parent = selectedFolder?.getParentFolder()
		if (isBrowsingRoot() || parent == null) {
			dismiss()
		} else {
			setSelectedFolder(parent)
			updateContent()
		}
	}

	private fun setupAddFolderButton(view: View) {
		view.findViewById<ImageView>(R.id.add_folder_icon)
			.setImageDrawable(uiUtilities.getActiveIcon(R.drawable.ic_action_folder_add, nightMode))
		view.findViewById<View>(R.id.add_folder_button).setOnClickListener {
			val dir = currentDir
			if (dir != null) {
				AddNewTrackFolderBottomSheet.showInstance(parentFragmentManager, dir, null, this, false)
			}
		}
	}

	private fun setupMovedItem(view: View) {
		val itemView = view.findViewById<View>(R.id.moved_item)
		val folder = tracksGroups.singleOrNull() as? TrackFolder
		val trackItem = trackItems.singleOrNull()
		if (folder != null && trackItems.isEmpty()) {
			TrackFolderViewHolder(itemView, null, nightMode, false).bindView(folder, false)
		} else if (trackItem != null && tracksGroups.isEmpty()) {
			val locationViewCache = UpdateLocationUtils.getUpdateLocationViewCache(itemView.context)
			TrackViewHolder(itemView, null, locationViewCache, nightMode)
				.bindView(tracksSortMode, trackItem, false, false, false, true)
		} else {
			itemView.findViewById<ImageView>(R.id.icon)
				.setImageDrawable(uiUtilities.getThemedIcon(R.drawable.ic_action_folder_move))
			itemView.findViewById<TextView>(R.id.title).text = getSelectedItemsTitle()
			AndroidUiHelper.updateVisibility(itemView.findViewById(R.id.description), false)
			AndroidUiHelper.updateVisibility(itemView.findViewById(R.id.divider), false)
		}
		AndroidUiHelper.updateVisibility(itemView.findViewById(R.id.menu_button), false)
		AndroidUiHelper.updateVisibility(itemView.findViewById(R.id.checkbox_container), false)
		AndroidUiHelper.updateVisibility(itemView.findViewById(R.id.direction_icon), false)
		itemView.setOnClickListener(null)
		itemView.setOnLongClickListener(null)
		itemView.isClickable = false
		itemView.isLongClickable = false
	}

	private fun getSelectedItemsTitle(): String {
		val items = trackItems.size + tracksGroups.size
		val tracks = trackItems.size + tracksGroups.sumOf { group ->
			if (group is TrackFolder) group.getFlattenedTrackItems().size else group.getTrackItems().size
		}
		val selected = resources.getQuantityString(R.plurals.tracks, tracks, items, tracks)
		return getString(R.string.ltr_or_rtl_combine_via_colon, getString(R.string.shared_string_selected), selected)
	}

	private fun setupToolbar() {
		myActivity?.supportActionBar?.let { actionBar ->
			actionBar.setBackgroundDrawable(ColorDrawable(ColorUtilities.getToolbarActiveColor(app, nightMode)))
		}
	}

	private fun updateToolbar() {
		val activity = myActivity ?: return
		activity.supportActionBar?.let { actionBar ->
			val root = isBrowsingRoot()
			actionBar.setHomeAsUpIndicator(if (root) R.drawable.ic_action_close else AndroidUtils.getNavigationIconResId(app))
			actionBar.title = getString(R.string.shared_string_move)
			actionBar.subtitle = if (root) null else selectedFolder?.relativePath
		}
		activity.invalidateOptionsMenu()
	}

	companion object {

		val TAG: String = MoveTracksFragment::class.java.simpleName

		private const val CLOSE_ITEM_ID = 1

		@JvmStatic
		fun showInstance(
			manager: FragmentManager,
			rootFolder: TrackFolder,
			trackItems: Set<TrackItem>,
			tracksGroups: Set<TracksGroup>,
			target: BaseTrackFolderFragment
		) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = MoveTracksFragment()
				fragment.trackItems = HashSet(trackItems)
				fragment.tracksGroups = HashSet(tracksGroups)
				fragment.retainInstance = true
				// take the root of the tree the items were picked from, it is the tree shown on screen
				val shownFolder = tracksGroups.firstOrNull { it is TrackFolder } as? TrackFolder ?: target.selectedFolder
				val root = shownFolder?.getRootFolder() ?: rootFolder
				fragment.setRootFolder(root)
				fragment.setSelectedFolder(root)
				fragment.setTargetFragment(target, 0)
				manager.beginTransaction()
					.replace(R.id.fragmentContainer, fragment, TAG)
					.addToBackStack(TAG)
					.commitAllowingStateLoss()
			}
		}
	}
}
