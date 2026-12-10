package net.osmand.plus.track

import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import androidx.savedstate.SavedStateRegistry
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.base.BaseOsmAndFragment
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.mapcontextmenu.other.ChartMapFollower
import net.osmand.plus.settings.enums.ThemeUsageContext
import net.osmand.plus.views.controls.maphudbuttons.TrackMapSyncButton
import net.osmand.shared.data.KQuadRect
import java.util.function.BooleanSupplier
import java.util.function.Supplier

class TrackScreenMapSync private constructor(
	private val app: OsmandApplication,
	private val start: TrackMapSyncStart,
	private val target: Supplier<KQuadRect?>,
	private val coveredRects: Supplier<List<Rect>>,
	openNow: Boolean
) : TrackMapSyncClient, DefaultLifecycleObserver {

	private val sync = app.mapViewTrackingUtilities.trackMapSync
	private val positionManager = app.mapViewTrackingUtilities.mapDisplayPositionManager
	private var opened = false
	private var fragment: Fragment? = null
	private var closeOnDestroy: BooleanSupplier? = null
	private var shown = false

	private var view: View? = null
	private var treeObserver: ViewTreeObserver? = null
	private var reportedRects: List<Rect>? = null

	private var button: TrackMapSyncButton? = null
	private var buttonAvailable: BooleanSupplier? = null
	private var buttonGiven = false

	private val viewOwnerObserver = Observer<LifecycleOwner?> { owner ->
		if (owner != null) {
			onViewCreated()
		} else {
			onViewDestroyed()
		}
	}

	private val preDrawListener = ViewTreeObserver.OnPreDrawListener {
		onPreDraw()
		true
	}

	private val attachStateListener = object : View.OnAttachStateChangeListener {
		override fun onViewAttachedToWindow(v: View) {
			addPreDrawListener(v)
		}

		override fun onViewDetachedFromWindow(v: View) {
			removePreDrawListener()
		}
	}

	private val savedStateProvider = SavedStateRegistry.SavedStateProvider {
		Bundle().apply {
			putBoolean(SAVED_STATE_KEY, sync.getSyncToSave(this@TrackScreenMapSync))
		}
	}

	var isOpen = true
		private set

	constructor(
		app: OsmandApplication,
		start: TrackMapSyncStart,
		target: Supplier<KQuadRect?>,
		coveredRects: Supplier<List<Rect>>
	) : this(app, start, target, coveredRects, true)

	init {
		if (openNow) {
			open(null)
		}
	}

	fun attach(fragment: Fragment, closeOnDestroy: BooleanSupplier) {
		if (!isOpen) {
			return
		}
		detach()
		if (!opened) {
			open(consumeRestoredSync(fragment))
		}
		this.fragment = fragment
		this.closeOnDestroy = closeOnDestroy
		fragment.lifecycle.addObserver(this)
		fragment.savedStateRegistry.registerSavedStateProvider(SAVED_STATE_KEY, savedStateProvider)
		fragment.viewLifecycleOwnerLiveData.observeForever(viewOwnerObserver)
	}

	override fun onResume(owner: LifecycleOwner) {
		setShown(fragment?.isHidden == false)
	}

	override fun onPause(owner: LifecycleOwner) {
		setShown(false)
	}

	override fun onDestroy(owner: LifecycleOwner) {
		val closing = closeOnDestroy?.asBoolean ?: true
		detach()
		if (closing) {
			close()
		}
	}

	fun onTargetChanged() {
		sync.onTargetChanged(this)
	}

	fun setButton(button: TrackMapSyncButton?, available: BooleanSupplier?) {
		unbindButton()
		buttonGiven = button != null
		if (button != null && isOpen) {
			bindButton(button, available)
		}
	}

	fun chartMapFollower(alwaysMove: BooleanSupplier?): ChartMapFollower {
		return object : ChartMapFollower {
			override fun canMoveMap(): Boolean {
				return alwaysMove?.asBoolean == true || canFollowChart()
			}

			override fun usesVisibleMap(): Boolean {
				return true
			}
		}
	}

	fun canFollowChart(): Boolean {
		return sync.canFollowChart(this)
	}

	fun followChartPoint(lat: Double, lon: Double) {
		sync.followChartPoint(this, lat, lon)
	}

	fun close() {
		if (!isOpen) {
			return
		}
		isOpen = false
		detach()
		unbindButton()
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

	private fun open(restoredSync: Boolean?) {
		opened = true
		sync.open(this, start, restoredSync)
	}

	private fun consumeRestoredSync(fragment: Fragment): Boolean? {
		if (!fragment.isAdded) {
			return null
		}
		val state = fragment.savedStateRegistry.consumeRestoredStateForKey(SAVED_STATE_KEY)
		return if (state != null && state.containsKey(SAVED_STATE_KEY)) {
			state.getBoolean(SAVED_STATE_KEY)
		} else {
			null
		}
	}

	private fun detach() {
		val attached = fragment ?: return
		onViewDestroyed()
		attached.viewLifecycleOwnerLiveData.removeObserver(viewOwnerObserver)
		attached.savedStateRegistry.unregisterSavedStateProvider(SAVED_STATE_KEY)
		attached.lifecycle.removeObserver(this)
		fragment = null
		closeOnDestroy = null
	}

	private fun onViewCreated() {
		val fragmentView = fragment?.view ?: return
		if (view === fragmentView) {
			return
		}
		onViewDestroyed()
		view = fragmentView
		reportedRects = null
		fragmentView.addOnAttachStateChangeListener(attachStateListener)
		if (fragmentView.isAttachedToWindow) {
			addPreDrawListener(fragmentView)
		}
		if (!buttonGiven) {
			val found = fragmentView.findViewById<View>(R.id.map_center_on_track)
			if (found is TrackMapSyncButton) {
				bindButton(found, null)
			}
		}
	}

	private fun onViewDestroyed() {
		val destroyed = view ?: return
		removePreDrawListener()
		destroyed.removeOnAttachStateChangeListener(attachStateListener)
		view = null
		reportedRects = null
		unbindButton()
		buttonGiven = false
	}

	private fun addPreDrawListener(view: View) {
		removePreDrawListener()
		val observer = view.viewTreeObserver
		observer.addOnPreDrawListener(preDrawListener)
		treeObserver = observer
	}

	private fun removePreDrawListener() {
		val observer = treeObserver ?: return
		if (observer.isAlive) {
			observer.removeOnPreDrawListener(preDrawListener)
		}
		treeObserver = null
	}

	private fun onPreDraw() {
		val attached = fragment ?: return
		if (attached.isResumed) {
			setShown(!attached.isHidden)
		}
		updateButtonVisibility()
		val rects = getCoveredScreenRects()
		if (rects != reportedRects) {
			reportedRects = rects.map { Rect(it) }
			if (shown) {
				positionManager.updateMapDisplayPosition(true)
			}
			sync.onVisibleAreaChanged(this)
		}
	}

	private fun setShown(shown: Boolean) {
		if (this.shown == shown) {
			return
		}
		this.shown = shown
		if (shown) {
			positionManager.registerCoveredScreenRectProvider(this)
		} else {
			positionManager.unregisterCoveredScreenRectProvider(this)
		}
		positionManager.updateMapDisplayPosition(true)
		sync.setShown(this, shown)
		updateButtonVisibility()
	}

	private fun bindButton(button: TrackMapSyncButton, available: BooleanSupplier?) {
		this.button = button
		buttonAvailable = available
		sync.bindButton(button, isNightMode())
		updateButtonVisibility()
	}

	private fun unbindButton() {
		button?.let { sync.unbindButton(it) }
		button = null
		buttonAvailable = null
	}

	private fun updateButtonVisibility() {
		val button = button ?: return
		AndroidUiHelper.updateVisibility(button, shown && buttonAvailable?.asBoolean != false)
	}

	private fun isNightMode(): Boolean {
		val baseFragment = fragment as? BaseOsmAndFragment
		return baseFragment?.isNightMode
			?: app.daynightHelper.isNightMode(app.settings.applicationMode, ThemeUsageContext.MAP)
	}

	companion object {

		private const val SAVED_STATE_KEY = "track_map_sync"

		@JvmStatic
		fun attach(
			fragment: Fragment,
			start: TrackMapSyncStart,
			target: Supplier<KQuadRect?>,
			coveredRects: Supplier<List<Rect>>
		): TrackScreenMapSync {
			val app = fragment.requireActivity().application as OsmandApplication
			val mapSync = TrackScreenMapSync(app, start, target, coveredRects, false)
			mapSync.attach(fragment) { true }
			return mapSync
		}
	}
}
