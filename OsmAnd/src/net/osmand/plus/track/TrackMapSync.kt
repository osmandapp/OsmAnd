package net.osmand.plus.track

import android.graphics.Rect
import android.os.Looper
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.OsmandMapTileView
import net.osmand.plus.views.controls.maphudbuttons.TrackMapSyncButton
import net.osmand.shared.data.KQuadRect

class TrackMapSync(private val app: OsmandApplication) :
	OsmandMapTileView.ManualMapMoveListener, OsmandMapTileView.ViewportListener {

	private class Screen(val client: TrackMapSyncClient, var savedSync: Boolean?) {
		var shown = false
		var areaKnown = false
		var positionPending = false
		var syncPending = false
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
	private val buttons = mutableListOf<TrackMapSyncButton>()
	private var lastFit: Fit? = null
	private var forceFit = false
	private var updatePending = false
	private var chartPoint: LatLon? = null
	private val updateRunnable = Runnable {
		updatePending = false
		update()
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

	fun open(client: TrackMapSyncClient, start: TrackMapSyncStart, restoredSync: Boolean?) {
		screens.removeAll { it.client === client }
		val continueSync = restoredSync == null
				&& (start == TrackMapSyncStart.CONTINUE || (start == TrackMapSyncStart.SYNC && screens.isNotEmpty()))
		val savedSync = if (continueSync) null else isInSync
		val screen = Screen(client, savedSync)
		screen.target = readTarget(client)
		screens.add(screen)
		val linkedToLocation = app.mapViewTrackingUtilities.isMapLinkedToLocation
		if (restoredSync != null) {
			setInSync(restoredSync && !linkedToLocation)
		} else if (!continueSync) {
			val sync = start == TrackMapSyncStart.SYNC && !linkedToLocation
			screen.syncPending = sync && screen.target == null
			setInSync(sync && !screen.syncPending)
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
			if (!shown && lastFit?.client === client) {
				lastFit = null
			}
			requestUpdate()
		}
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
		val fitted = mapView.fitRectToVisibleMap(range.left, range.right, range.top, range.bottom)
		val target = findScreen(client)?.target
		val area = mapView.calculateFitArea()
		if (fitted && inSync && target != null && area != null && !area.isEmpty) {
			lastFit = Fit(client, target, area)
		}
	}

	fun onTargetChanged(client: TrackMapSyncClient) {
		val screen = findScreen(client) ?: return
		val target = readTarget(client)
		screen.target = target
		if (target == null) {
			if (isInSync && getActiveScreen() === screen) {
				setInSync(false)
			}
		} else {
			if (screen.syncPending) {
				startPendingSync(screen)
			} else if (isInSync && getActiveScreen() === screen) {
				forceFit = true
			}
		}
		requestUpdate()
	}

	fun onTrackOpened(client: TrackMapSyncClient) {
		onTargetChanged(client)
		val screen = findScreen(client)
		if (screen?.target != null) {
			screen.positionPending = true
		}
	}

	fun captureMissingTarget(client: TrackMapSyncClient) {
		val screen = findScreen(client)
		if (screen == null || screen.target != null) {
			return
		}
		val target = readTarget(client) ?: return
		screen.target = target
		if (screen.syncPending) {
			startPendingSync(screen)
		}
		requestUpdate()
	}

	fun onVisibleAreaChanged(client: TrackMapSyncClient) {
		val screen = findScreen(client)
		if (screen != null) {
			screen.areaKnown = true
			requestUpdate()
		}
	}

	fun onVisibleAreaLost(client: TrackMapSyncClient) {
		val screen = findScreen(client)
		if (screen != null) {
			screen.areaKnown = false
		}
		if (lastFit?.client === client) {
			lastFit = null
		}
	}

	fun turnOn() {
		val screen = getActiveScreen() ?: return
		val target = readTarget(screen.client)
		screen.target = target
		if (target == null) {
			return
		}
		for (other in screens) {
			other.syncPending = false
		}
		app.mapViewTrackingUtilities.setMapLinkedToLocation(false)
		setInSync(true)
		forceFit = true
		requestUpdate()
	}

	fun onExplicitMapMove() {
		for (screen in screens) {
			screen.positionPending = false
			screen.syncPending = false
		}
		setInSync(false)
	}

	fun getSyncToSave(client: TrackMapSyncClient): Boolean {
		val index = screens.indexOfFirst { it.client === client }
		if (index >= 0) {
			for (i in index + 1 until screens.size) {
				val savedSync = screens[i].savedSync
				if (savedSync != null) {
					return savedSync
				}
			}
		}
		return isInSync || findScreen(client)?.syncPending == true
	}

	fun isContinued(client: TrackMapSyncClient): Boolean {
		val screen = findScreen(client)
		return screen != null && screen.savedSync == null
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

	fun bindButton(button: TrackMapSyncButton) {
		button.contentDescription = app.getString(R.string.track_map_sync)
		button.setOnClickListener { turnOn() }
		mapView?.mapActivity?.mapLayers?.mapControlsLayer?.addCustomizedDefaultMapButton(button)
		if (!buttons.contains(button)) {
			buttons.add(button)
		}
		button.setInSync(isInSync)
	}

	fun unbindButton(button: TrackMapSyncButton) {
		if (buttons.remove(button)) {
			button.setOnClickListener(null)
			mapView?.mapActivity?.mapLayers?.mapControlsLayer?.removeCustomMapButtons(listOf(button))
		}
	}

	private fun startPendingSync(screen: Screen) {
		screen.syncPending = false
		if (!app.mapViewTrackingUtilities.isMapLinkedToLocation) {
			setInSync(true)
			forceFit = true
		}
	}

	private fun invalidateSync() {
		for (screen in screens) {
			screen.positionPending = false
			screen.syncPending = false
			if (screen.savedSync != null) {
				screen.savedSync = false
			}
		}
		setInSync(false)
	}

	private fun setInSync(inSync: Boolean) {
		if (isInSync != inSync) {
			isInSync = inSync
			for (button in buttons) {
				button.setInSync(inSync)
			}
		}
		if (inSync) {
			requestUpdate()
		} else {
			lastFit = null
			forceFit = false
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

	private fun update() {
		val screen = getActiveScreen() ?: screens.lastOrNull()?.takeIf { it.positionPending } ?: return
		val mapView = mapView ?: return
		if (!screen.areaKnown || (!screen.positionPending && !isInSync)) {
			return
		}
		val captured = screen.target
		if (captured == null) {
			screen.positionPending = false
			return
		}
		app.mapViewTrackingUtilities.mapDisplayPositionManager.updateMapDisplayPosition(true)
		val area = mapView.calculateFitArea()
		if (area == null || area.isEmpty) {
			lastFit = null
			return
		}
		val fit = lastFit
		if (screen.positionPending || forceFit || fit == null || !fit.matches(screen.client, captured, area)) {
			val target = readTarget(screen.client)
			screen.target = target
			if (target == null) {
				screen.positionPending = false
				return
			}
			if (mapView.fitRectToVisibleMap(target.left, target.right, target.top, target.bottom)) {
				screen.positionPending = false
				forceFit = false
				lastFit = Fit(screen.client, target, area)
			}
		}
	}
}
