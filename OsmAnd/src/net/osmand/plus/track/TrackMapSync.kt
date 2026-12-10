package net.osmand.plus.track

import android.graphics.Rect
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.OsmandMapTileView
import net.osmand.plus.views.controls.maphudbuttons.TrackMapSyncButton
import net.osmand.shared.data.KQuadRect

class TrackMapSync(private val app: OsmandApplication) :
	OsmandMapTileView.ManualMapMoveListener, OsmandMapTileView.ViewportListener {

	private class Screen(val client: TrackMapSyncClient, var savedSync: Boolean?, val fitOnce: Boolean) {
		var shown = false
		var areaKnown = false
		var positionPending = false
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
		val fitOnce = start == TrackMapSyncStart.FIT_ONCE
		val screen = Screen(client, savedSync, fitOnce)
		screens.add(screen)
		val linkedToLocation = app.mapViewTrackingUtilities.isMapLinkedToLocation
		if (restoredSync != null) {
			setInSync(restoredSync && !linkedToLocation)
		} else if (!continueSync) {
			setInSync(start == TrackMapSyncStart.SYNC && !linkedToLocation)
			if (fitOnce) {
				screen.positionPending = true
				requestUpdate()
			}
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

	fun canFollowChart(client: TrackMapSyncClient): Boolean {
		return isInSync && getActiveScreen()?.client === client && getTarget(client) != null
	}

	fun followChartPoint(client: TrackMapSyncClient, lat: Double, lon: Double) {
		if (!canFollowChart(client)) {
			return
		}
		val mapView = mapView ?: return
		val tileBox = mapView.rotatedTileBox
		val visible = mapView.calculateFitArea()?.takeIf { !it.isEmpty }
			?: Rect(0, 0, tileBox.pixWidth, tileBox.pixHeight)
		visible.inset(visible.width() / 10, visible.height() / 10)
		val pixel = NativeUtilities.getPixelFromLatLon(mapView.mapRenderer, tileBox, lat, lon)
		if (visible.contains(pixel.x.toInt(), pixel.y.toInt())) {
			return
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

	fun onTargetChanged(client: TrackMapSyncClient) {
		val screen = findScreen(client) ?: return
		if (isInSync && getActiveScreen()?.client === client) {
			if (getTarget(client) == null) {
				setInSync(false)
			} else {
				forceFit = true
			}
		}
		if (screen.fitOnce) {
			screen.positionPending = true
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

	fun turnOn() {
		val client = getActiveScreen()?.client ?: return
		if (getTarget(client) == null) {
			return
		}
		app.mapViewTrackingUtilities.setMapLinkedToLocation(false)
		setInSync(true)
		forceFit = true
		requestUpdate()
	}

	fun onExplicitMapMove() {
		for (screen in screens) {
			screen.positionPending = false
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
		return isInSync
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

	fun bindButton(button: TrackMapSyncButton, nightMode: Boolean) {
		button.setNightMode(nightMode)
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

	private fun getTarget(client: TrackMapSyncClient): KQuadRect? {
		val target = client.getMapSyncTarget()
		return if (target == null || target.hasInitialState()) null else target
	}

	private fun requestUpdate() {
		if (!updatePending) {
			updatePending = true
			app.runInUIThread {
				updatePending = false
				update()
			}
		}
	}

	private fun update() {
		val screen = getActiveScreen() ?: screens.lastOrNull()?.takeIf { it.positionPending } ?: return
		val mapView = mapView ?: return
		if (!screen.areaKnown || (!screen.positionPending && !isInSync)) {
			return
		}
		val target = getTarget(screen.client)
		if (target == null) {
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
		if (screen.positionPending || forceFit || fit == null || !fit.matches(screen.client, target, area)) {
			screen.positionPending = false
			forceFit = false
			lastFit = Fit(screen.client, KQuadRect(target), area)
			mapView.fitRectToVisibleMap(target.left, target.right, target.top, target.bottom)
		}
	}
}
