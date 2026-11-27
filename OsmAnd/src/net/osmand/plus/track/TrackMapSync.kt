package net.osmand.plus.track

import android.view.MotionEvent
import android.widget.ImageButton
import java.util.function.BooleanSupplier
import java.util.function.Supplier
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.track.helpers.SelectedGpxFile
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.views.OsmandMapTileView

class TrackMapSync @JvmOverloads constructor(
	private val app: OsmandApplication,
	private val fitTrack: Runnable,
	syncOnStart: Boolean,
	private val hasTrack: BooleanSupplier = BooleanSupplier { true }
) : OsmandMapTileView.TouchListener, OsmandMapTileView.ManualMapMoveListener {

	constructor(app: OsmandApplication, fitTrack: Runnable, owner: Any?, selectedGpxFile: Supplier<SelectedGpxFile?>) : this(
		app, fitTrack, owner !is TrackMapSyncOwner || owner.isMapInSync(),
		BooleanSupplier { selectedGpxFile.get()?.gpxFileToDisplay?.isEmpty() == false }
	)

	private val mapView: OsmandMapTileView = app.osmandMap.mapView

	private val linkedListener = Runnable { disable() }

	private val viewportListener = OsmandMapTileView.ViewportListener {
		if (isInSync) {
			app.runInUIThread { fitIfInSync() }
		}
	}

	private var button: ImageButton? = null
	private var nightMode = false

	var isInSync = syncOnStart
		private set

	fun attach(button: ImageButton, nightMode: Boolean) {
		detach()
		this.button = button
		this.nightMode = nightMode
		val background = if (nightMode) {
			R.drawable.btn_circle_night
		} else {
			R.drawable.btn_circle
		}
		button.setBackgroundResource(background)
		button.contentDescription = app.getString(R.string.track_map_sync)
		button.setOnClickListener { enable() }
		updateButton()
		mapView.addTouchListener(this)
		mapView.addManualMapMoveListener(this)
		mapView.addViewportListener(viewportListener)
		app.mapViewTrackingUtilities.addMapLinkedToLocationListener(linkedListener)
	}

	fun detach() {
		if (button != null) {
			button = null
			mapView.removeTouchListener(this)
			mapView.removeManualMapMoveListener(this)
			mapView.removeViewportListener(viewportListener)
			app.mapViewTrackingUtilities.removeMapLinkedToLocationListener(linkedListener)
		}
	}

	fun detach(owner: Any?) {
		detach()
		if (owner is TrackMapSyncOwner) {
			owner.setMapInSync(isInSync)
		}
	}

	fun setInSync(inSync: Boolean) {
		if (isInSync != inSync) {
			isInSync = inSync
			updateButton()
		}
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
			fitTrack.run()
		}
	}

	private fun disable() {
		setInSync(false)
	}

	private fun updateButton() {
		val button = button ?: return
		val iconColorId = if (isInSync) {
			R.color.color_myloc_distance
		} else {
			ColorUtilities.getMapButtonIconColorId(nightMode)
		}
		val icon = app.uiUtilities.getIcon(R.drawable.ic_action_center_on_track, iconColorId)
		button.setImageDrawable(AndroidUtils.getDrawableForDirection(app, icon))
		button.isSelected = isInSync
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
