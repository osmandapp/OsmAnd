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
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.base.BaseOsmAndFragment
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.mapcontextmenu.other.ChartMapFollower
import net.osmand.plus.mapcontextmenu.other.TrackDetailsMenu
import net.osmand.plus.settings.enums.ThemeUsageContext
import net.osmand.plus.utils.UiUtilities
import net.osmand.plus.views.controls.MapHudLayout
import net.osmand.plus.views.controls.maphudbuttons.TrackMapSyncButton
import net.osmand.shared.data.KQuadRect
import java.util.function.BooleanSupplier
import java.util.function.Supplier

class TrackScreenMapSync private constructor(
	private val app: OsmandApplication,
	private val target: Supplier<KQuadRect?>,
	private val coveredRects: Supplier<List<Rect>>
) : TrackMapSyncClient, DefaultLifecycleObserver {

	private val sync = app.mapViewTrackingUtilities.trackMapSync
	private val positionManager = app.mapViewTrackingUtilities.mapDisplayPositionManager
	private var open = false
	private var fragment: Fragment? = null
	private var shown = false

	private var view: View? = null
	private var treeObserver: ViewTreeObserver? = null
	private val reportedRects = mutableListOf<Rect>()
	private var rectsReported = false

	private var button: TrackMapSyncButton? = null
	private var buttonAvailable: BooleanSupplier? = null
	private var buttonGiven = false
	private var buttonOnMapHud = false
	private var hudLayout: MapHudLayout? = null
	private var hudButtonContainer: View? = null

	private var chartMenu: TrackDetailsMenu? = null
	private var chartFollower: ChartMapFollower? = null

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
			putBoolean(SYNC_KEY, sync.getSyncToSave(this@TrackScreenMapSync))
			putBoolean(CONTINUED_KEY, sync.isContinued(this@TrackScreenMapSync))
		}
	}

	private fun attach(fragment: Fragment, start: TrackMapSyncStart) {
		val restored = consumeRestoredState(fragment)
		open = true
		this.fragment = fragment
		if (restored != null && restored.getBoolean(CONTINUED_KEY)) {
			sync.open(this, TrackMapSyncStart.CONTINUE, null)
		} else {
			val restoredSync = if (restored != null && restored.containsKey(SYNC_KEY)) {
				restored.getBoolean(SYNC_KEY)
			} else {
				null
			}
			sync.open(this, start, restoredSync)
		}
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
		close()
	}

	fun onTargetChanged() {
		sync.onTargetChanged(this)
		updateButtonVisibility()
	}

	fun onTrackOpened() {
		sync.onTrackOpened(this)
		updateButtonVisibility()
	}

	fun onExplicitMapMove() {
		sync.onExplicitMapMove()
	}

	fun setButton(button: TrackMapSyncButton?, available: BooleanSupplier?) {
		unbindButton()
		buttonGiven = button != null
		if (button != null && open) {
			bindButton(button, available)
		}
	}

	fun showButtonOnMapHud() {
		buttonOnMapHud = true
	}

	fun followChart(menu: TrackDetailsMenu, alwaysMove: BooleanSupplier?) {
		stopFollowingChart()
		val follower = createChartFollower(alwaysMove)
		menu.setChartMapFollower(follower)
		chartMenu = menu
		chartFollower = follower
	}

	private fun stopFollowingChart() {
		val menu = chartMenu
		val follower = chartFollower
		if (menu != null && follower != null) {
			menu.removeChartMapFollower(follower)
		}
		chartMenu = null
		chartFollower = null
	}

	private fun createChartFollower(alwaysMove: BooleanSupplier?): ChartMapFollower {
		return object : ChartMapFollower {
			override fun followPoint(location: LatLon, dragging: Boolean) {
				sync.followChartPoint(this@TrackScreenMapSync, location.latitude, location.longitude,
					alwaysMove?.asBoolean == true)
			}

			override fun fitRange(range: QuadRect) {
				sync.fitChartRange(this@TrackScreenMapSync,
					KQuadRect(range.left, range.top, range.right, range.bottom), alwaysMove?.asBoolean == true)
			}
		}
	}

	fun followChartPoint(lat: Double, lon: Double) {
		sync.followChartPoint(this, lat, lon)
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

	private fun close() {
		if (!open) {
			return
		}
		open = false
		detach()
		unbindButton()
		stopFollowingChart()
		positionManager.unregisterCoveredScreenRectProvider(this)
		sync.close(this)
	}

	private fun consumeRestoredState(fragment: Fragment): Bundle? {
		return if (fragment.isAdded) {
			fragment.savedStateRegistry.consumeRestoredStateForKey(SAVED_STATE_KEY)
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
	}

	private fun onViewCreated() {
		val fragmentView = fragment?.view ?: return
		if (view === fragmentView) {
			return
		}
		onViewDestroyed()
		view = fragmentView
		rectsReported = false
		fragmentView.addOnAttachStateChangeListener(attachStateListener)
		if (fragmentView.isAttachedToWindow) {
			addPreDrawListener(fragmentView)
		}
		if (!buttonGiven) {
			val found = fragmentView.findViewById<View>(R.id.map_center_on_track)
			if (found is TrackMapSyncButton) {
				bindButton(found, null)
			} else if (buttonOnMapHud) {
				addMapHudButton()
			}
		}
	}

	private fun addMapHudButton() {
		val hud = fragment?.activity?.findViewById<MapHudLayout>(R.id.map_hud_layout) ?: return
		val inflater = UiUtilities.getInflater(hud.context, isNightMode())
		val container = inflater.inflate(R.layout.track_map_sync_button, hud, false)
		val hudButton = container.findViewById<TrackMapSyncButton>(R.id.map_center_on_track) ?: return
		hudLayout = hud
		hudButtonContainer = container
		bindButton(hudButton, null)
		if (shown) {
			hud.addWidget(container)
		}
	}

	private fun removeMapHudButton() {
		val hud = hudLayout
		val container = hudButtonContainer
		if (hud != null && container != null) {
			hud.removeWidget(container)
		}
		hudLayout = null
		hudButtonContainer = null
	}

	private fun updateMapHudButton() {
		val hud = hudLayout ?: return
		val container = hudButtonContainer ?: return
		if (shown) {
			hud.addWidget(container)
		} else {
			hud.removeWidget(container)
		}
	}

	private fun onViewDestroyed() {
		val destroyed = view ?: return
		removePreDrawListener()
		destroyed.removeOnAttachStateChangeListener(attachStateListener)
		view = null
		rectsReported = false
		unbindButton()
		removeMapHudButton()
		buttonGiven = false
		sync.onVisibleAreaLost(this)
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
		sync.captureMissingTarget(this)
		updateButtonVisibility()
		val rects = getCoveredScreenRects()
		if (!isReported(rects)) {
			rememberReported(rects)
			if (shown) {
				positionManager.updateMapDisplayPosition(true)
			}
			sync.onVisibleAreaChanged(this)
		}
	}

	private fun isReported(rects: List<Rect>): Boolean {
		if (!rectsReported || rects.size != reportedRects.size) {
			return false
		}
		for (i in rects.indices) {
			if (rects[i] != reportedRects[i]) {
				return false
			}
		}
		return true
	}

	private fun rememberReported(rects: List<Rect>) {
		for (i in rects.indices) {
			if (i < reportedRects.size) {
				reportedRects[i].set(rects[i])
			} else {
				reportedRects.add(Rect(rects[i]))
			}
		}
		while (reportedRects.size > rects.size) {
			reportedRects.removeAt(reportedRects.size - 1)
		}
		rectsReported = true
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
		updateMapHudButton()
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
		AndroidUiHelper.updateVisibility(button, shown && sync.hasTarget(this) && buttonAvailable?.asBoolean != false)
	}

	private fun isNightMode(): Boolean {
		val baseFragment = fragment as? BaseOsmAndFragment
		return baseFragment?.isNightMode
			?: app.daynightHelper.isNightMode(app.settings.applicationMode, ThemeUsageContext.MAP)
	}

	companion object {

		private const val SAVED_STATE_KEY = "track_map_sync"
		private const val SYNC_KEY = "sync"
		private const val CONTINUED_KEY = "continued"

		@JvmStatic
		fun attach(
			fragment: Fragment,
			start: TrackMapSyncStart,
			target: Supplier<KQuadRect?>,
			coveredRects: Supplier<List<Rect>>
		): TrackScreenMapSync {
			val app = fragment.requireActivity().application as OsmandApplication
			val mapSync = TrackScreenMapSync(app, target, coveredRects)
			mapSync.attach(fragment, start)
			return mapSync
		}
	}
}
