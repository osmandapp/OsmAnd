package net.osmand.plus.track

import android.graphics.Rect
import android.view.View
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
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
	private val target: Supplier<KQuadRect?>,
	private val coveredRects: Supplier<List<Rect>>
) : TrackMapSyncClient, DefaultLifecycleObserver {

	private val app = fragment.requireActivity().application as OsmandApplication
	private val sync = app.mapViewTrackingUtilities.trackMapSync
	private val positionManager = app.mapViewTrackingUtilities.mapDisplayPositionManager
	private var button: TrackMapSyncButton? = null
	private var menuPosY = 0

	init {
		sync.open(this, start)
		fragment.lifecycle.addObserver(this)
	}

	override fun onResume(owner: LifecycleOwner) {
		updateShown(!fragment.isHidden)
	}

	override fun onPause(owner: LifecycleOwner) {
		updateShown(false)
	}

	override fun onDestroy(owner: LifecycleOwner) {
		fragment.lifecycle.removeObserver(this)
		sync.close(this)
	}

	fun onHiddenChanged(hidden: Boolean) {
		if (fragment.isResumed) {
			updateShown(!hidden)
		}
	}

	fun onMenuPositionChanged(posY: Int) {
		menuPosY = posY
		positionManager.updateMapDisplayPosition(true)
		sync.onVisibleAreaChanged(this)
	}

	fun onTargetChanged() {
		sync.onTargetChanged(this)
	}

	fun bindButton(view: View, nightMode: Boolean) {
		val found = view.findViewById<View>(R.id.map_center_on_track)
		if (found is TrackMapSyncButton) {
			unbindButton()
			button = found
			sync.bindButton(found, nightMode)
			AndroidUiHelper.updateVisibility(found, true)
		}
	}

	fun unbindButton() {
		button?.let { sync.unbindButton(it) }
		button = null
	}

	fun getMenuRect(): Rect? {
		val mainView = fragment.mainView ?: return null
		val rect = AndroidUtils.getViewBoundOnScreen(mainView)
		if (fragment.isPortrait) {
			rect.offset(0, menuPosY - fragment.viewY)
		}
		return rect
	}

	override fun getMapSyncTarget(): KQuadRect? {
		if (fragment.isPortrait && fragment.currentMenuState == MenuState.FULL_SCREEN) {
			return null
		}
		return target.get()
	}

	override fun getCoveredScreenRects(): List<Rect> {
		return if (fragment.isHidden || fragment.view == null) emptyList() else coveredRects.get()
	}

	private fun updateShown(shown: Boolean) {
		if (shown) {
			positionManager.registerCoveredScreenRectProvider(this)
		} else {
			positionManager.unregisterCoveredScreenRectProvider(this)
		}
		positionManager.updateMapDisplayPosition(true)
		sync.setShown(this, shown)
	}
}
