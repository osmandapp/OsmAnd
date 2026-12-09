package net.osmand.plus.track

import android.graphics.Rect
import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.github.ksoichiro.android.observablescrollview.ScrollUtils
import net.osmand.plus.OsmandApplication
import net.osmand.plus.views.controls.maphudbuttons.TrackMapSyncButton
import net.osmand.shared.data.KQuadRect
import java.util.function.BooleanSupplier
import java.util.function.Supplier

class TrackScreenMapSync(
	app: OsmandApplication,
	start: TrackMapSyncStart,
	private val target: Supplier<KQuadRect?>,
	private val coveredRects: Supplier<List<Rect>>
) : TrackMapSyncClient, DefaultLifecycleObserver {

	private val sync = app.mapViewTrackingUtilities.trackMapSync
	private val positionManager = app.mapViewTrackingUtilities.mapDisplayPositionManager
	private var fragment: Fragment? = null
	private var closeOnDestroy: BooleanSupplier? = null
	private var button: TrackMapSyncButton? = null

	var isOpen = true
		private set

	init {
		sync.open(this, start)
	}

	fun attach(fragment: Fragment, closeOnDestroy: BooleanSupplier) {
		if (!isOpen) {
			return
		}
		detach()
		this.fragment = fragment
		this.closeOnDestroy = closeOnDestroy
		fragment.lifecycle.addObserver(this)
	}

	override fun onResume(owner: LifecycleOwner) {
		updateShown(fragment?.isHidden == false)
	}

	override fun onPause(owner: LifecycleOwner) {
		updateShown(false)
	}

	override fun onDestroy(owner: LifecycleOwner) {
		val closing = closeOnDestroy?.asBoolean ?: true
		detach()
		if (closing) {
			close()
		}
	}

	fun onHiddenChanged(hidden: Boolean) {
		if (fragment?.isResumed == true) {
			updateShown(!hidden)
		}
	}

	fun onTargetChanged() {
		sync.onTargetChanged(this)
	}

	fun onVisibleAreaChanged() {
		sync.onVisibleAreaChanged(this)
	}

	fun reportVisibleAreaAfterLayout(view: View) {
		ScrollUtils.addOnGlobalLayoutListener(view) { onVisibleAreaChanged() }
	}

	fun positionOnce() {
		sync.positionOnce(this)
	}

	fun bindButton(button: TrackMapSyncButton, nightMode: Boolean) {
		unbindButton()
		this.button = button
		sync.bindButton(button, nightMode)
	}

	fun unbindButton() {
		button?.let { sync.unbindButton(it) }
		button = null
	}

	fun isInSync(): Boolean {
		return sync.isInSync
	}

	fun canFollowChart(): Boolean {
		return sync.canFollowChart(this)
	}

	fun followChartPoint(lat: Double, lon: Double) {
		sync.followChartPoint(this, lat, lon)
	}

	fun getSyncToSave(): Boolean {
		return sync.getSyncToSave(this)
	}

	fun close() {
		if (!isOpen) {
			return
		}
		isOpen = false
		detach()
		positionManager.unregisterCoveredScreenRectProvider(this)
		sync.close(this)
	}

	override fun getMapSyncTarget(): KQuadRect? {
		return target.get()
	}

	override fun getCoveredScreenRects(): List<Rect> {
		val attached = fragment
		return if (attached == null || attached.isHidden || attached.view == null) {
			emptyList()
		} else {
			coveredRects.get()
		}
	}

	private fun detach() {
		fragment?.lifecycle?.removeObserver(this)
		fragment = null
		closeOnDestroy = null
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

	companion object {

		@JvmStatic
		fun forFragment(
			fragment: Fragment,
			start: TrackMapSyncStart,
			target: Supplier<KQuadRect?>,
			coveredRects: Supplier<List<Rect>>
		): TrackScreenMapSync {
			val mapSync = TrackScreenMapSync(fragment.requireActivity().application as OsmandApplication, start, target, coveredRects)
			mapSync.attach(fragment) { true }
			return mapSync
		}
	}
}
