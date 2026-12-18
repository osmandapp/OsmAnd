package net.osmand.plus.plugins.tides

import android.view.View
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings
import net.osmand.plus.views.mapwidgets.WidgetType
import net.osmand.plus.views.mapwidgets.WidgetsPanel
import net.osmand.plus.views.mapwidgets.widgets.SimpleWidget

/** Height and direction of the tide at the nearest gauge, with a tide clock as the icon; a tap opens that gauge. */
class TideWidget(
	mapActivity: MapActivity,
	private val tideStations: TideStations,
	customId: String?,
	panel: WidgetsPanel?
) : SimpleWidget(mapActivity, WidgetType.TIDE, customId, panel) {

	private val format = TideFormat(mapActivity)
	private var station: TideStation? = null
	private var lastUpdate = 0L
	private var clockAngle: Float? = null
	private var queryLatLon: LatLon? = null
	private var queryNearest: TideStation? = null

	override fun setupView(view: View) {
		super.setupView(view)
		setIcons(WidgetType.TIDE)
		setText(NO_VALUE, null)
	}

	/**
	 * The gauge follows my location while the map is linked to it, otherwise the map center,
	 * so panning the map picks the gauge there. The value itself is recomputed once a minute.
	 */
	override fun updateSimpleWidgetInfo(drawSettings: DrawSettings?) {
		val now = System.currentTimeMillis()
		val location = app.locationProvider.lastKnownLocation
		val latLon = if (location != null && mapActivity.mapViewTrackingUtilities.isMapLinkedToLocation) {
			LatLon(location.latitude, location.longitude)
		} else {
			mapActivity.mapView.currentRotatedTileBox.centerLatLon
		}
		if (latLon != queryLatLon) {
			queryLatLon = latLon
			queryNearest = tideStations.findNearest(latLon.latitude, latLon.longitude, MAX_DISTANCE_METERS)?.first
		}
		val nearest = queryNearest
		if (!isUpdateNeeded && nearest == station && now - lastUpdate < UPDATE_INTERVAL_MILLIS) {
			return
		}
		lastUpdate = now
		station = nearest
		if (nearest == null) {
			setText(NO_VALUE, null)
			clockAngle = null
			updateIcon()
			return
		}
		val phase = tideStations.phase(nearest, now, tideStations.prediction.nodalFactors(now))
		setText(format.level(phase), null)
		clockAngle = phase.clockAngle()
		updateIcon()
	}

	/** The icon is a tide clock with the hand at the current phase; the static icon until the first value. */
	override fun updateIcon() {
		val angle = clockAngle
		if (angle == null) {
			super.updateIcon()
		} else {
			setImageDrawable(TideClockDrawable(angle, isNightMode, app.resources.getDimensionPixelSize(R.dimen.standard_icon_size)))
		}
	}

	override fun getOnClickListener(): View.OnClickListener = View.OnClickListener {
		station?.let {
			mapActivity.contextMenu.show(LatLon(it.latitude, it.longitude),
				PointDescription(TideStationsLayer.POINT_TYPE, app.getString(R.string.tide_gauge)), it)
			app.osmandMap.setMapLocation(it.latitude, it.longitude)
		}
	}

	companion object {
		private const val NO_VALUE = "—"
		private const val UPDATE_INTERVAL_MILLIS = 60_000L
		private const val MAX_DISTANCE_METERS = 50_000.0
	}
}
