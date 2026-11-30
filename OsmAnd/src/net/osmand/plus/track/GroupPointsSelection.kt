package net.osmand.plus.track

import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.base.MultipleSelectionBottomSheet
import net.osmand.plus.base.SelectionBottomSheet.DialogStateListener
import net.osmand.plus.base.SelectionBottomSheet.SelectableItem
import net.osmand.plus.myplaces.tracks.tasks.DeletePointsTask
import net.osmand.plus.render.RenderingIcons
import net.osmand.plus.track.helpers.GpxDisplayGroup
import net.osmand.plus.track.helpers.GpxDisplayItem
import net.osmand.plus.track.helpers.save.SaveGpxHelper
import net.osmand.shared.gpx.GpxFile
import net.osmand.shared.gpx.GpxUtilities.PointsGroup
import net.osmand.shared.gpx.primitives.WptPt
import net.osmand.util.Algorithms
import java.io.File

/**
 * Points of one waypoint group of a track: lets the user pick which of them an action
 * (copy to another track, add to favorites, add to navigation) should take, and copies
 * the picked points into another track with all their data (description, links, photos).
 */
class GroupPointsSelection(
	private val app: OsmandApplication,
	private val group: GpxDisplayGroup
) {

	fun select(
		activity: AppCompatActivity,
		@StringRes titleId: Int,
		@StringRes applyTitleId: Int,
		onSelected: OnPointsSelected
	) {
		val displayItems = group.displayItems.filter { it.locationStart != null }
		if (displayItems.size <= 1) {
			onSelected.onPointsSelected(group)
			return
		}
		val items = displayItems.map { createItem(it) }
		val dialog = MultipleSelectionBottomSheet.showInstance(activity, items, items, true)
		dialog.setDialogStateListener(object : DialogStateListener {
			override fun onDialogCreated() {
				dialog.setTitle(app.getString(titleId))
				dialog.setApplyButtonTitle(app.getString(applyTitleId))
			}
		})
		dialog.setOnApplySelectionListener { selected ->
			val selectedItems = selected.mapNotNull { it.`object` }
			onSelected.onPointsSelected(createGroup(selectedItems))
		}
	}

	/** Returns the number of copied points. */
	fun copyToTrack(selected: GpxDisplayGroup, target: GpxFile): Int {
		val source = group.gpxFile
		var copied = 0
		for (item in selected.displayItems) {
			val wpt = item.locationStart ?: continue
			val copy = WptPt(wpt)
			val category = copy.category
			if (!Algorithms.isEmpty(category) && !target.pointsGroups.containsKey(category)) {
				source.pointsGroups[category]?.let {
					target.pointsGroups[category!!] = PointsGroup(it.name, it.iconName, it.backgroundType, it.color)
				}
			}
			target.addPoint(copy)
			copied++
		}
		if (copied > 0) {
			SaveGpxHelper.saveGpx(File(target.path), target) { errorMessage ->
				if (errorMessage == null) {
					app.selectedGpxHelper.setGpxFileToDisplay(target)
				}
			}
			DeletePointsTask.syncGpx(app, target)
		}
		return copied
	}

	private fun createItem(displayItem: GpxDisplayItem): SelectableItem<GpxDisplayItem> {
		val wpt = displayItem.locationStart
		val item = SelectableItem<GpxDisplayItem>()
		item.title = if (Algorithms.isEmpty(displayItem.name)) app.getString(R.string.shared_string_waypoint) else displayItem.name
		item.description = wpt.desc?.let { Algorithms.trimIfNotNull(it) }?.take(80) ?: ""
		val iconId = RenderingIcons.getBigIconResourceId(wpt.getIconNameOrDefault())
		item.iconId = if (iconId != 0) iconId else R.drawable.ic_action_marker_dark
		item.`object` = displayItem
		return item
	}

	private fun createGroup(items: List<GpxDisplayItem>): GpxDisplayGroup {
		val copy = group.copy()
		copy.clearDisplayItems()
		copy.addDisplayItems(items)
		return copy
	}

	fun interface OnPointsSelected {
		fun onPointsSelected(selected: GpxDisplayGroup)
	}
}
