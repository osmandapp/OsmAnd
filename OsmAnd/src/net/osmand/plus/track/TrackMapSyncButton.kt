package net.osmand.plus.track

import android.content.Context
import android.util.AttributeSet
import android.widget.ImageView.ScaleType
import net.osmand.plus.R
import net.osmand.plus.quickaction.ButtonAppearanceParams
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.views.controls.maphudbuttons.MapButton
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.plus.views.mapwidgets.configure.buttons.MapButtonState

/**
 * The "Keep track in sync with map" button of the track screens: a tap fits the track and turns the sync on,
 * the icon is coloured while the track screens may move the map by themselves. Like the other map buttons it is
 * refreshed by MapControlsLayer on every map redraw, and every change of the sync comes with one.
 */
class TrackMapSyncButton @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null
) : MapButton(context, attrs) {

	private val tracking = app.mapViewTrackingUtilities

	var fitTrack: Runnable? = null

	init {
		contentDescription = app.getString(R.string.show_track_on_map)
		setOnClickListener {
			tracking.setMapLinkedToLocation(false)
			tracking.isTrackMapInSync = true
			update()
			fitTrack?.run()
		}
	}

	override fun getButtonState(): MapButtonState? = null

	override fun shouldShow() = true

	override fun createDefaultAppearanceParams(): ButtonAppearanceParams {
		// the size, opacity and corners of the zoom buttons beside it
		val zoomIn = app.mapButtonsHelper.zoomInButtonState.createAppearanceParams(nightMode)
		return ButtonAppearanceParams(ICON_NAME, zoomIn.size, zoomIn.opacity, zoomIn.cornerRadius)
	}

	override fun updateColors(nightMode: Boolean) {
		val iconColor = if (tracking.isTrackMapInSync) {
			ColorUtilities.getColor(context, R.color.color_myloc_distance)
		} else {
			ColorUtilities.getMapButtonIconColor(context, nightMode)
		}
		setIconColor(iconColor)
		setBackgroundColors(ColorUtilities.getMapButtonBackgroundColor(context, nightMode),
			ColorUtilities.getMapButtonBackgroundPressedColor(context, nightMode))
	}

	override fun updateIcon() {
		val icon = uiUtilities.getPaintedIcon(R.drawable.ic_action_center_on_track, iconColor)
		OsmandMapLayer.setMapButtonIcon(imageView, icon?.let { AndroidUtils.getDrawableForDirection(app, it) }, ScaleType.CENTER)
	}

	companion object {
		private const val ICON_NAME = "ic_action_center_on_track"
	}
}
