package net.osmand.plus.track

import android.graphics.Rect
import android.os.Bundle
import android.view.LayoutInflater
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
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.mapcontextmenu.other.ChartMapFollower
import net.osmand.plus.mapcontextmenu.other.TrackDetailsMenu
import net.osmand.plus.views.controls.MapHudLayout
import net.osmand.plus.views.layers.MapControlsLayer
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
	private var fragment: Fragment? = null

	private var view: View? = null
	private var treeObserver: ViewTreeObserver? = null
	private var reportedRects: List<Rect>? = null

	override val isAreaKnown: Boolean
		get() = reportedRects != null

	private var button: TrackMapSyncButton? = null
	private var buttonAvailable: BooleanSupplier? = null
	private val stateListener: (Boolean) -> Unit = { inSync -> button?.setInSync(inSync) }
	private var hudLayout: MapHudLayout? = null
	private var hudButtonContainer: View? = null
	private var onSyncRequestedAction: Runnable? = null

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
			putString(START_KEY, sync.getStartToSave(this@TrackScreenMapSync).name)
		}
	}

	private fun attach(fragment: Fragment, start: TrackMapSyncStart) {
		val restoredStart = consumeRestoredState(fragment)?.getString(START_KEY)
		this.fragment = fragment
		sync.open(this, if (restoredStart != null) TrackMapSyncStart.valueOf(restoredStart) else start)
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

	fun setOnSyncRequested(action: Runnable?) {
		onSyncRequestedAction = action
	}

	override fun onSyncRequested() {
		onSyncRequestedAction?.run()
	}

	fun setButton(button: TrackMapSyncButton?, available: BooleanSupplier?) {
		unbindButton()
		if (button != null && fragment != null) {
			bindButton(button, available)
		}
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
		if (fragment == null) {
			return
		}
		unbindButton()
		detach()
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
		reportedRects = null
		fragmentView.addOnAttachStateChangeListener(attachStateListener)
		if (fragmentView.isAttachedToWindow) {
			addPreDrawListener(fragmentView)
		}
		if (button == null) {
			val found = fragmentView.findViewById<View>(R.id.map_center_on_track)
			if (found is TrackMapSyncButton) {
				bindButton(found, null)
			} else {
				addMapHudButton()
			}
		}
	}

	private fun addMapHudButton() {
		val hud = fragment?.activity?.findViewById<MapHudLayout>(R.id.map_hud_layout) ?: return
		val container = LayoutInflater.from(hud.context).inflate(R.layout.track_map_sync_button, hud, false)
		val hudButton = container.findViewById<TrackMapSyncButton>(R.id.map_center_on_track) ?: return
		hudLayout = hud
		hudButtonContainer = container
		bindButton(hudButton, null)
		updateMapHudButton()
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
		if (sync.isShown(this)) {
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
		reportedRects = null
		unbindButton()
		removeMapHudButton()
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
		if (rects != reportedRects) {
			reportedRects = rects
			sync.onVisibleAreaChanged(this)
		}
	}

	private fun setShown(shown: Boolean) {
		if (sync.isShown(this) == shown) {
			return
		}
		sync.setShown(this, shown)
		if (shown) {
			positionManager.registerCoveredScreenRectProvider(this)
			reportedRects = null
			sync.onVisibleAreaLost(this)
		} else {
			positionManager.unregisterCoveredScreenRectProvider(this)
			positionManager.updateMapDisplayPosition(true)
		}
		updateMapHudButton()
		updateButtonVisibility()
	}

	private fun bindButton(button: TrackMapSyncButton, available: BooleanSupplier?) {
		this.button = button
		buttonAvailable = available
		button.contentDescription = app.getString(R.string.track_map_sync)
		button.setOnClickListener { sync.turnOn(this) }
		mapControlsLayer()?.addCustomizedDefaultMapButton(button)
		sync.addStateListener(stateListener)
		updateButtonVisibility()
	}

	private fun unbindButton() {
		sync.removeStateListener(stateListener)
		button?.let {
			it.setOnClickListener(null)
			mapControlsLayer()?.removeCustomMapButtons(listOf(it))
		}
		button = null
		buttonAvailable = null
	}

	private fun mapControlsLayer(): MapControlsLayer? {
		return (fragment?.activity as? MapActivity)?.mapLayers?.mapControlsLayer
	}

	private fun updateButtonVisibility() {
		val button = button ?: return
		AndroidUiHelper.updateVisibility(button, sync.isShown(this) && sync.hasTarget(this) && buttonAvailable?.asBoolean != false)
	}

	companion object {

		private const val SAVED_STATE_KEY = "track_map_sync"
		private const val START_KEY = "start"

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
