package net.osmand.plus.track

import android.graphics.Rect
import android.view.View
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.base.ContextMenuFragment
import net.osmand.plus.base.ContextMenuFragment.MenuState
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.views.controls.maphudbuttons.TrackMapSyncButton
import net.osmand.shared.data.KQuadRect
import java.util.function.Supplier

class TrackPanelMapSync(
	private val fragment: ContextMenuFragment,
	start: TrackMapSyncStart,
	target: Supplier<KQuadRect?>,
	coveredRects: Supplier<List<Rect>>
) {

	private val app = fragment.requireActivity().application as OsmandApplication
	private val positionManager = app.mapViewTrackingUtilities.mapDisplayPositionManager
	private val mapSync = TrackScreenMapSync.forFragment(fragment, start, {
		if (fragment.isPortrait && fragment.currentMenuState == MenuState.FULL_SCREEN) {
			null
		} else {
			target.get()
		}
	}, coveredRects)
	private var menuPosY = 0

	fun onHiddenChanged(hidden: Boolean) {
		mapSync.onHiddenChanged(hidden)
	}

	fun onMenuPositionChanged(posY: Int) {
		menuPosY = posY
		positionManager.updateMapDisplayPosition(true)
		mapSync.onVisibleAreaChanged()
	}

	fun onTargetChanged() {
		mapSync.onTargetChanged()
	}

	fun bindButton(view: View, nightMode: Boolean) {
		val found = view.findViewById<View>(R.id.map_center_on_track)
		if (found is TrackMapSyncButton) {
			mapSync.bindButton(found, nightMode)
			AndroidUiHelper.updateVisibility(found, true)
		}
	}

	fun unbindButton() {
		mapSync.unbindButton()
	}

	fun canFollowChart(): Boolean {
		return mapSync.canFollowChart()
	}

	fun getSyncToSave(): Boolean {
		return mapSync.getSyncToSave()
	}

	fun getMenuRect(): Rect? {
		val mainView = fragment.mainView ?: return null
		val rect = AndroidUtils.getViewBoundOnScreen(mainView)
		if (fragment.isPortrait) {
			rect.offset(0, menuPosY - fragment.viewY)
		}
		return rect
	}
}
