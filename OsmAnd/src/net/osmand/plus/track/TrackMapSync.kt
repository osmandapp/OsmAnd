package net.osmand.plus.track

import android.graphics.Rect
import android.os.Looper
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.OsmandMapTileView
import net.osmand.shared.data.KQuadRect

class TrackMapSync(private val app: OsmandApplication) :
	OsmandMapTileView.ManualMapMoveListener, OsmandMapTileView.ViewportListener {

	private class Screen(val client: TrackMapSyncClient, var savedSync: Boolean?) {
		var shown = false
		var positionPending = false
		var target: KQuadRect? = null
	}

	private class Fit(val client: TrackMapSyncClient, val target: KQuadRect, val area: Rect) {

		fun matches(client: TrackMapSyncClient, target: KQuadRect, area: Rect): Boolean {
			return this.client === client && this.area == area
					&& this.target.left == target.left && this.target.top == target.top
					&& this.target.right == target.right && this.target.bottom == target.bottom
		}
	}

	private var mapView: OsmandMapTileView? = null
	private val screens = mutableListOf<Screen>()
	private val stateListeners = mutableListOf<(Boolean) -> Unit>()
	private var lastFit: Fit? = null
	private var updatePending = false
	private var chartPoint: LatLon? = null
	private val updateRunnable = Runnable {
		if (updatePending) {
			update()
		}
	}

	var isInSync = false
		private set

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

	fun open(client: TrackMapSyncClient, start: TrackMapSyncStart) {
		screens.removeAll { it.client === client }
		val continueSync = start == TrackMapSyncStart.CONTINUE
		val screen = Screen(client, if (continueSync) null else isInSync)
		screens.add(screen)
		if (!continueSync) {
			setInSync(start == TrackMapSyncStart.SYNC && !app.mapViewTrackingUtilities.isMapLinkedToLocation)
		}
	}

	fun close(client: TrackMapSyncClient) {
		val index = screens.indexOfFirst { it.client === client }
		if (index < 0) {
			return
		}
		val screen = screens.removeAt(index)
		if (lastFit?.client === client) {
			lastFit = null
		}
		val savedSync = screen.savedSync
		if (savedSync != null && index == screens.size && index > 0) {
			setInSync(savedSync && !app.mapViewTrackingUtilities.isMapLinkedToLocation)
		}
		requestUpdate()
	}

	fun setShown(client: TrackMapSyncClient, shown: Boolean) {
		val screen = findScreen(client)
		if (screen != null && screen.shown != shown) {
			screen.shown = shown
			if (shown) {
				if (!screen.positionPending) {
					refreshTarget(screen)
				}
			} else if (lastFit?.client === client) {
				lastFit = null
			}
			requestUpdate()
		}
	}

	fun isShown(client: TrackMapSyncClient): Boolean {
		return findScreen(client)?.shown == true
	}

	fun hasTarget(client: TrackMapSyncClient): Boolean {
		return findScreen(client)?.target != null
	}

	fun canFollowChart(client: TrackMapSyncClient): Boolean {
		val screen = getActiveScreen() ?: return false
		return isInSync && screen.client === client && screen.target != null
	}

	fun followChartPoint(client: TrackMapSyncClient, lat: Double, lon: Double, alwaysMove: Boolean = false) {
		if (!alwaysMove && !canFollowChart(client)) {
			return
		}
		val mapView = mapView ?: return
		val tileBox = mapView.rotatedTileBox
		val visible = mapView.calculateFitArea()?.takeIf { !it.isEmpty }
		if (visible != null) {
			visible.inset(visible.width() / 10, visible.height() / 10)
			val pixel = NativeUtilities.getPixelFromLatLon(mapView.mapRenderer, tileBox, lat, lon)
			if (visible.contains(pixel.x.toInt(), pixel.y.toInt())) {
				return
			}
		}
		val point = LatLon(lat, lon)
		val thread = mapView.animatedDraggingThread
		if (thread.isAnimating) {
			if (mapView.mapRenderer == null && point == chartPoint) {
				thread.stopAnimatingSync()
			}
			mapView.setLatLon(lat, lon)
		} else {
			thread.startMoving(lat, lon, mapView.zoom, mapView.zoomFloatPart)
		}
		chartPoint = point
	}

	fun fitChartRange(client: TrackMapSyncClient, range: KQuadRect, alwaysMove: Boolean) {
		val inSync = canFollowChart(client)
		if (!alwaysMove && !inSync) {
			return
		}
		val mapView = mapView ?: return
		val area = mapView.updatePositionAndCalculateFitArea()
		if (area == null || area.isEmpty) {
			return
		}
		mapView.fitRectToVisibleMap(range.left, range.right, range.top, range.bottom, area)
		val target = findScreen(client)?.target
		if (inSync && target != null) {
			lastFit = Fit(client, target, area)
		}
	}

	fun onTargetChanged(client: TrackMapSyncClient) {
		val screen: Screen = findScreen(client) ?: return
		if (!screen.shown && !screen.positionPending) {
			return
		}
		refreshTarget(screen)
		if (getActiveScreen() === screen) {
			lastFit = null
		}
		requestUpdate()
	}

	fun onTrackOpened(client: TrackMapSyncClient) {
		val screen: Screen = findScreen(client) ?: return
		screen.positionPending = true
		onTargetChanged(client)
		screen.positionPending = screen.target != null
	}

	fun captureMissingTarget(client: TrackMapSyncClient) {
		val screen = findScreen(client)
		if (screen == null || !screen.shown || screen.target != null) {
			return
		}
		val target = readTarget(client) ?: return
		screen.target = target
		requestUpdate()
	}

	fun onVisibleAreaChanged(client: TrackMapSyncClient) {
		val screen = findScreen(client)
		if (screen != null) {
			if (getActiveScreen() === screen) {
				update(mapView?.updatePositionAndCalculateFitArea() ?: Rect())
			} else {
				requestUpdate()
			}
		}
	}

	fun onVisibleAreaLost(client: TrackMapSyncClient) {
		if (lastFit?.client === client) {
			lastFit = null
		}
	}

	fun turnOn(client: TrackMapSyncClient) {
		val screen = getActiveScreen()?.takeIf { it.client === client } ?: return
		for (other in ArrayList(screens)) {
			other.client.onSyncRequested()
		}
		refreshTarget(screen)
		if (screen.target == null) {
			return
		}
		app.mapViewTrackingUtilities.setMapLinkedToLocation(false)
		setInSync(true)
		lastFit = null
		update()
	}

	fun onExplicitMapMove() {
		for (screen in screens) {
			screen.positionPending = false
		}
		setInSync(false)
	}

	fun getStartToSave(client: TrackMapSyncClient): TrackMapSyncStart {
		val index = screens.indexOfFirst { it.client === client }
		if (index < 0 || screens[index].savedSync == null) {
			return TrackMapSyncStart.CONTINUE
		}
		val sync = screens.drop(index + 1).firstNotNullOfOrNull { it.savedSync } ?: isInSync
		return if (sync) TrackMapSyncStart.SYNC else TrackMapSyncStart.OFF
	}

	fun onMapLinkedToLocation() {
		invalidateSync()
	}

	override fun onManualMapMove() {
		invalidateSync()
	}

	override fun onViewportChanged() {
		requestUpdate()
	}

	fun addStateListener(listener: (Boolean) -> Unit) {
		if (!stateListeners.contains(listener)) {
			stateListeners.add(listener)
		}
		listener(isInSync)
	}

	fun removeStateListener(listener: (Boolean) -> Unit) {
		stateListeners.remove(listener)
	}

	private fun invalidateSync() {
		for (screen in screens) {
			screen.positionPending = false
			if (screen.savedSync != null) {
				screen.savedSync = false
			}
		}
		setInSync(false)
	}

	private fun setInSync(inSync: Boolean) {
		if (isInSync != inSync) {
			isInSync = inSync
			for (listener in ArrayList(stateListeners)) {
				listener(inSync)
			}
		}
		if (inSync) {
			requestUpdate()
		} else {
			lastFit = null
		}
	}

	private fun findScreen(client: TrackMapSyncClient): Screen? {
		return screens.firstOrNull { it.client === client }
	}

	private fun getActiveScreen(): Screen? {
		return screens.lastOrNull { it.shown }
	}

	private fun readTarget(client: TrackMapSyncClient): KQuadRect? {
		val target = client.getMapSyncTarget()
		return if (target == null || target.hasInitialState()) null else KQuadRect(target)
	}

	private fun refreshTarget(screen: Screen) {
		val target: KQuadRect? = readTarget(screen.client)
		val targetLost: Boolean = screen.target != null && target == null
		screen.target = target
		if (targetLost && getActiveScreen() === screen) {
			setInSync(false)
		}
	}

	private fun requestUpdate() {
		if (Looper.myLooper() == Looper.getMainLooper()) {
			scheduleUpdate()
		} else {
			app.runInUIThread { scheduleUpdate() }
		}
	}

	private fun scheduleUpdate() {
		if (!updatePending) {
			updatePending = true
			app.runInUIThread(updateRunnable)
		}
	}

	private fun update(visibleArea: Rect? = null) {
		updatePending = false
		val screen = getActiveScreen() ?: screens.lastOrNull()?.takeIf { it.positionPending } ?: return
		val mapView = mapView ?: return
		if (!screen.client.isAreaKnown || (!screen.positionPending && !isInSync)) {
			return
		}
		val area: Rect = visibleArea ?: mapView.updatePositionAndCalculateFitArea() ?: Rect()
		val fit: Fit? = lastFit
		if (fit != null && fit.area != area && !area.isEmpty) {
			refreshTarget(screen)
		}
		val target = screen.target
		if (target == null) {
			screen.positionPending = false
			return
		}
		if (area.isEmpty) {
			lastFit = Fit(screen.client, target, area)
			return
		}
		if (screen.positionPending || fit == null || !fit.matches(screen.client, target, area)) {
			screen.positionPending = false
			lastFit = Fit(screen.client, target, area)
			mapView.fitRectToVisibleMap(target.left, target.right, target.top, target.bottom, area)
		}
	}
}
