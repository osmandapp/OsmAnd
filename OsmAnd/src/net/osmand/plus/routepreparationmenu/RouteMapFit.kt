package net.osmand.plus.routepreparationmenu

import android.graphics.PointF
import android.os.Looper
import android.view.ViewTreeObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.data.ValueHolder
import net.osmand.plus.OsmandApplication
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.base.ContextMenuFragment
import net.osmand.plus.routing.IRouteInformationListener
import net.osmand.plus.views.OsmandMapTileView
import net.osmand.shared.gpx.GpxFile
import kotlin.math.max
import kotlin.math.min

class RouteMapFit(private val app: OsmandApplication) : OsmandMapTileView.ManualMapMoveListener,
	OsmandMapTileView.ViewportListener, IRouteInformationListener {

	private class Screen(val fragment: ContextMenuFragment, val fitsFollowedTrack: Boolean)

	private class Fit(val screen: Screen, val mapRatio: PointF)

	private var mapView: OsmandMapTileView? = null
	private val shownScreens = mutableListOf<Screen>()
	private var fitPending = false
	private var lastFit: Fit? = null
	private var updatePending = false
	private val updateRunnable = Runnable {
		updatePending = false
		update()
	}
	private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
		onViewportChanged()
	}

	init {
		app.routingHelper.addListener(this)
	}

	fun setMapView(mapView: OsmandMapTileView?) {
		this.mapView?.let {
			it.removeManualMapMoveListener(this)
			it.removeViewportListener(this)
		}
		this.mapView = mapView
		mapView?.let {
			it.addManualMapMoveListener(this)
			it.addViewportListener(this)
		}
	}

	fun attach(fragment: ContextMenuFragment, fitsFollowedTrack: Boolean) {
		val screen = Screen(fragment, fitsFollowedTrack)
		var treeObserver: ViewTreeObserver? = null
		fragment.lifecycle.addObserver(LifecycleEventObserver { _, event ->
			if (event == Lifecycle.Event.ON_RESUME) {
				shownScreens.remove(screen)
				shownScreens.add(screen)
				treeObserver = fragment.view?.viewTreeObserver?.also { it.addOnGlobalLayoutListener(layoutListener) }
				onViewportChanged()
			} else if (event == Lifecycle.Event.ON_PAUSE) {
				shownScreens.remove(screen)
				if (lastFit?.screen === screen) {
					lastFit = null
				}
				treeObserver?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(layoutListener)
				treeObserver = null
			}
		})
	}

	fun onScreenMoved(fragment: ContextMenuFragment) {
		if (mapView?.isCarView == false && (shownScreens.isEmpty() || shownScreens.last().fragment === fragment)) {
			requestFit()
		}
	}

	fun fitRoute() {
		app.runInUIThread {
			if (mapView?.isCarView == false && shownScreens.isNotEmpty() && app.routingHelper.isRoutePlanningMode) {
				requestFit()
			} else {
				app.osmandMap.fitCurrentRouteToMap()
			}
		}
	}

	fun onMapLinkedToLocation() {
		cancel()
	}

	override fun newRouteIsCalculated(newRoute: Boolean, showToast: ValueHolder<Boolean>?) {
		if (newRoute && app.routingHelper.isRoutePlanningMode && mapView?.isCarView == false) {
			requestFit()
		}
	}

	override fun routeWasCancelled() {
		cancel()
	}

	override fun routeWasFinished() {
	}

	override fun onManualMapMove() {
		cancel()
	}

	override fun onViewportChanged() {
		if (fitPending || lastFit != null) {
			scheduleUpdate()
		}
	}

	private fun cancel() {
		fitPending = false
		lastFit = null
	}

	private fun requestFit() {
		if (Looper.myLooper() == Looper.getMainLooper()) {
			fitPending = true
			scheduleUpdate()
		} else {
			app.runInUIThread { requestFit() }
		}
	}

	private fun scheduleUpdate() {
		if (!updatePending) {
			updatePending = true
			app.runInUIThread(updateRunnable)
		}
	}

	private fun update() {
		val mapView = mapView ?: return
		val mapActivity = mapView.mapActivity ?: return
		val screen = shownScreens.lastOrNull()
		val fit = lastFit
		if (!fitPending && (fit == null || fit.screen !== screen || fit.mapRatio == getMapRatio())) {
			return
		}
		val menu = mapActivity.mapRouteInfoMenu
		if (mapView.isCarView || menu.isSelectFromMap || !app.routingHelper.isRoutePlanningMode) {
			cancel()
		} else if (screen != null) {
			lastFit = null
			fitPending = !fitAboveScreen(mapView, mapActivity, menu, screen)
		}
	}

	private fun fitAboveScreen(mapView: OsmandMapTileView, mapActivity: MapActivity, menu: MapRouteInfoMenu,
	                           screen: Screen): Boolean {
		val followedTrack = if (screen.fitsFollowedTrack) app.routingHelper.currentGPXRoute?.file else null
		val rect = getFitRect(mapActivity, menu, followedTrack)
		if (rect.hasInitialState()) {
			return true
		}
		val screenRect = screen.fragment.settledMenuCardRect
		if (screenRect == null || screenRect.isEmpty) {
			return false
		}
		val fitted = mapView.fitRectToVisibleMap(rect.left, rect.right, rect.top, rect.bottom, listOf(screenRect)) {
			getFitPoints(mapActivity, menu, followedTrack)
		}
		if (fitted) {
			val mapRatio = getMapRatio()
			lastFit = Fit(screen, PointF(mapRatio.x, mapRatio.y))
		}
		return fitted
	}

	private fun getMapRatio(): PointF {
		return app.mapViewTrackingUtilities.mapDisplayPositionManager.mapRatio
	}

	private fun getFitRect(mapActivity: MapActivity, menu: MapRouteInfoMenu, followedTrack: GpxFile?): QuadRect {
		var rect = menu.getRouteRect(mapActivity)
		if (rect.hasInitialState()) {
			rect = app.osmandMap.currentRouteRect ?: rect
		}
		val trackRect = followedTrack?.getRect()
		if (trackRect != null && !trackRect.hasInitialState()) {
			if (rect.hasInitialState()) {
				rect = QuadRect(trackRect.left, trackRect.top, trackRect.right, trackRect.bottom)
			} else {
				rect.left = min(rect.left, trackRect.left)
				rect.right = max(rect.right, trackRect.right)
				rect.top = max(rect.top, trackRect.top)
				rect.bottom = min(rect.bottom, trackRect.bottom)
			}
		}
		return rect
	}

	private fun getFitPoints(mapActivity: MapActivity, menu: MapRouteInfoMenu, followedTrack: GpxFile?): List<LatLon> {
		val points = menu.getRoutePoints(mapActivity)?.toMutableList() ?: return emptyList()
		if (followedTrack != null) {
			val trackPoints = followedTrack.getAllSegmentsPoints() + followedTrack.getPointsList() + followedTrack.getRoutePoints()
			trackPoints.mapTo(points) { LatLon(it.lat, it.lon) }
		}
		return points
	}
}
