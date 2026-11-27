package net.osmand.plus.track

import android.view.MotionEvent
import java.util.function.BooleanSupplier
import java.util.function.Supplier
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.track.helpers.SelectedGpxFile
import net.osmand.plus.views.OsmandMapTileView
import net.osmand.plus.views.controls.maphudbuttons.TrackMapSyncButton

class TrackMapSync @JvmOverloads constructor(
	private val app: OsmandApplication,
	private val fitTrack: Runnable,
	private val hasTrack: BooleanSupplier = BooleanSupplier { true }
) : OsmandMapTileView.TouchListener, OsmandMapTileView.ManualMapMoveListener {

	constructor(app: OsmandApplication, fitTrack: Runnable, selectedGpxFile: Supplier<SelectedGpxFile?>) : this(
		app, fitTrack, BooleanSupplier { selectedGpxFile.get()?.gpxFileToDisplay?.isEmpty() == false }
	)

	private val mapView: OsmandMapTileView = app.osmandMap.mapView

	private val syncListener = Runnable { updateButton() }

	private val viewportListener = OsmandMapTileView.ViewportListener {
		if (isInSync) {
			app.runInUIThread { fitIfInSync() }
		}
	}

	private var button: TrackMapSyncButton? = null

	var rememberedSync: Boolean? = null

	val isInSync: Boolean
		get() = app.mapViewTrackingUtilities.isTrackMapInSync

	fun attach(button: TrackMapSyncButton, nightMode: Boolean) {
		detach()
		this.button = button
		button.setNightMode(nightMode)
		button.contentDescription = app.getString(R.string.track_map_sync)
		button.setOnClickListener { enable() }
		mapView.mapActivity?.mapLayers?.mapControlsLayer?.addCustomizedDefaultMapButton(button)
		updateButton()
		mapView.addTouchListener(this)
		mapView.addManualMapMoveListener(this)
		mapView.addViewportListener(viewportListener)
		app.mapViewTrackingUtilities.addTrackMapSyncListener(syncListener)
	}

	fun detach() {
		val syncButton = button
		if (syncButton != null) {
			button = null
			syncButton.setOnClickListener(null)
			mapView.mapActivity?.mapLayers?.mapControlsLayer?.removeCustomMapButtons(listOf(syncButton))
			mapView.removeTouchListener(this)
			mapView.removeManualMapMoveListener(this)
			mapView.removeViewportListener(viewportListener)
			app.mapViewTrackingUtilities.removeTrackMapSyncListener(syncListener)
		}
	}

	private fun setInSync(inSync: Boolean) {
		app.mapViewTrackingUtilities.isTrackMapInSync = inSync
	}

	private fun enable() {
		if (!hasTrack.asBoolean) {
			return
		}
		app.mapViewTrackingUtilities.setMapLinkedToLocation(false)
		setInSync(true)
		fitTrack.run()
	}

	fun fitIfInSync() {
		if (button?.isShown == true && isInSync && hasTrack.asBoolean) {
			app.mapViewTrackingUtilities.setMapLinkedToLocation(false)
			fitTrack.run()
		}
	}

	fun rememberSync() {
		rememberedSync = isInSync
	}

	fun restoreSync() {
		val inSync = rememberedSync ?: return
		rememberedSync = null
		setInSync(inSync && !app.mapViewTrackingUtilities.isMapLinkedToLocation)
	}

	private fun disable() {
		if (rememberedSync != null) {
			rememberedSync = false
		}
		setInSync(false)
	}

	private fun updateButton() {
		button?.setInSync(isInSync)
	}

	override fun onTouchEvent(event: MotionEvent) {
		if (event.actionMasked == MotionEvent.ACTION_DOWN && mapView.animatedDraggingThread.isTouchStoppedMove) {
			disable()
		}
	}

	override fun onManualMapMove() {
		disable()
	}
}
