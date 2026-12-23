package net.osmand.plus.auto.cluster

import android.graphics.Canvas
import android.graphics.PointF
import android.graphics.Rect
import android.os.SystemClock
import net.osmand.Location
import net.osmand.core.jni.PointI
import net.osmand.core.jni.TimingFunction
import net.osmand.data.RotatedTileBox
import net.osmand.plus.base.MapViewTrackingUtilities
import net.osmand.plus.routing.RoutingHelperUtils
import net.osmand.plus.settings.enums.MapPosition
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.AnimateDraggingMapThread
import net.osmand.plus.views.AutoZoomBySpeedHelper
import net.osmand.plus.views.Zoom.ComplexZoom
import net.osmand.plus.views.corenative.SecondaryMap
import net.osmand.plus.views.corenative.SecondaryMapOverlays
import net.osmand.util.MapUtils
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min

/**
 * The map on the car's instrument cluster: it follows my location heading up, with the zoom by speed, the
 * location prediction and the camera timing of the main map, and draws my location and the route.
 *
 * Users can't change the cluster map yet, so [Settings] holds fixed values. The map style, its settings,
 * my location icon and the route look are those of the main map. Of the map layers only my location, the route
 * with its intermediate points and destination, the favorites and the map markers are drawn: no tracks or POI.
 */
class ClusterMapOverlays(map: SecondaryMap) : SecondaryMapOverlays(map) {

	/**
	 * What the cluster map shows its own way. It is compared with the values shown on every update and only
	 * what differs is changed, like the map layers do on each draw.
	 */
	private data class Settings(
		val nightMode: Boolean,
		/** Where my location is kept, as a ratio of the visible area height. */
		val myLocationRatioY: Float,
		/** The tilt of the map, 90 degrees shows it flat. */
		val elevationAngle: Float
	)

	private val settings = app.settings
	// A speed filter of its own: the main map feeds the same fixes into its own one
	private val autoZoom = AutoZoomBySpeedHelper(app)
	private val widgets = ClusterWidgets(app, map.density)

	private var mapSettings = getSettings()
	private var lastLocation: Location? = null
	private var lastFollowTime = 0L
	private var lastManualZoomTime = 0L
	// A new renderer starts with the whole world: the first jump takes the zoom of the main map
	private var zoomSet = false

	/**
	 * The fixed values, whatever the main map shows:
	 * - always night, like the instruments around it;
	 * - my location at the bottom, as the cluster map always turns with the heading;
	 * - always in 3D, tilted like the 3D button of the main map tilts it at the zoom of the cluster map.
	 * The map is also drawn larger than the screen density asks, see [MAP_SCALE].
	 */
	private fun getSettings(): Settings {
		return Settings(
			nightMode = true,
			myLocationRatioY = MapPosition.BOTTOM.ratioY,
			elevationAngle = app.osmandMap.mapView.getAdjustedTiltAngle(view.zoomLevel.swigValue(), true).toFloat()
		)
	}

	override fun update(location: Location?) {
		mapSettings = getSettings()
		widgets.update()
		map.setNightMode(mapSettings.nightMode)
		updateElevationAngle(mapSettings.elevationAngle)
		updateTargetPoints()
		updateFavorites()
		updateMapMarkers()
		if (location != null) {
			follow(location)
		} else {
			showMainMapPosition()
		}
	}

	override fun refreshWidgets() {
		val wasVisible = widgets.isVisible
		widgets.update()
		if (wasVisible != widgets.isVisible) {
			lastFollowTime = 0
			update(app.locationProvider.lastKnownLocation)
		}
	}

	override fun drawWidgets(canvas: Canvas, area: Rect) {
		widgets.draw(canvas, area)
	}

	/**
	 * Zooms in or out; the zoom by speed waits then, as on the main map.
	 */
	override fun onScale(scaleFactor: Float) {
		if (scaleFactor > 0) {
			val mapView = app.osmandMap.mapView
			val zoom = (view.zoom + log2(scaleFactor)).coerceIn(mapView.minZoom.toFloat(), mapView.maxZoom.toFloat())
			cancelCameraAnimations()
			view.setZoom(zoom)
			updateRoute(getTileBox(view.target, getMyLocationPixel(), zoom, view.azimuth))
			view.requestRender()
			lastManualZoomTime = SystemClock.uptimeMillis()
		}
	}

	/**
	 * No fix yet: shows where the main map is, instead of the whole world a new renderer starts with.
	 */
	private fun showMainMapPosition() {
		val mapView = app.osmandMap.mapView
		cancelCameraAnimations()
		view.setZoom(getMainMapZoom())
		zoomSet = true
		val target31 = NativeUtilities.getPoint31FromLatLon(mapView.latitude, mapView.longitude)
		view.setMapTarget(getMyLocationPixel(), target31)
		updateRoute(getTileBox(target31, getMyLocationPixel(), view.zoom, view.azimuth))
		view.requestRender()
	}

	/**
	 * Keeps my location at its place on the screen, heading up while moving. Like the main map, the camera glides
	 * to each new fix, or to where the route says the car is by now, over the time since the previous fix, and
	 * the zoom follows the speed and the next turn.
	 */
	private fun follow(location: Location) {
		val now = SystemClock.uptimeMillis()
		val movingTime = if (lastFollowTime > 0) now - lastFollowTime else 0L
		val previousLocation = lastLocation
		lastFollowTime = now
		lastLocation = location

		val target = predictLocation(previousLocation, location, movingTime) ?: location
		val target31 = NativeUtilities.getPoint31FromLatLon(target.latitude, target.longitude)
		val pixel = getMyLocationPixel()
		val azimuth = if (isMoving(location)) location.bearing else null
		val zoom = getZoomBySpeed(location, azimuth ?: view.azimuth)

		cancelCameraAnimations()
		val animate = settings.ANIMATE_MY_LOCATION.get() && isAt(pixel)
				&& movingTime > 0 && movingTime <= AnimateDraggingMapThread.SKIP_ANIMATION_TIMEOUT
		if (!animate) {
			azimuth?.let { view.setAzimuth(it) }
			view.setZoom(zoom?.fullZoom() ?: if (zoomSet) view.zoom else getMainMapZoom())
			zoomSet = true
			view.setMapTarget(pixel, target31)
			updateMyLocation(target, target31, 0f)
			updateRoute(getTileBox(target31, pixel, view.zoom, view.azimuth))
			view.requestRender()
			return
		}
		val seconds = max(movingTime.toFloat(), AnimateDraggingMapThread.NAV_ANIMATION_TIME / 4) / 1000f
		val animator = view.mapAnimator
		animator.animateTargetTo(target31, seconds, TimingFunction.Linear, animationKey)
		if (azimuth != null) {
			val toAzimuth = view.azimuth + MapUtils.unifyRotationDiff(view.azimuth, azimuth)
			val rotationSeconds = max(seconds, AnimateDraggingMapThread.ROTATION_MOVE_ANIMATION_TIME / 1000f)
			animator.animateAzimuthTo(toAzimuth, rotationSeconds, TimingFunction.Linear, animationKey)
		}
		if (zoom != null) {
			val zoomParams = autoZoom.getAutoZoomParams(view.zoom, zoom, -1f)
			if (zoomParams != null) {
				animator.animateZoomTo(zoom.fullZoom(), zoomParams.second / 1000f, TimingFunction.EaseOutQuadratic, animationKey)
			}
		}
		view.resumeMapAnimation()
		updateMyLocation(target, target31, seconds)
		// Where the camera goes: the route is simplified and cut for that view
		updateRoute(getTileBox(target31, pixel, zoom?.fullZoom() ?: view.zoom, azimuth ?: view.azimuth))
		map.renderAnimationFrames()
	}

	/**
	 * Where the route says the car is by now, as the main map shows it with snapping to roads.
	 */
	private fun predictLocation(previousLocation: Location?, location: Location, movingTime: Long): Location? {
		val routingHelper = app.routingHelper
		val interpolationPercent = settings.LOCATION_INTERPOLATION_PERCENT.get()
		if (previousLocation == null || movingTime <= MIN_PREDICTION_TIME_MS || !settings.ANIMATE_MY_LOCATION.get()
			|| !settings.SNAP_TO_ROAD.get() || !routingHelper.isRouteCalculated || !routingHelper.isFollowingMode
			|| interpolationPercent <= 0
		) {
			return null
		}
		return RoutingHelperUtils.predictLocations(previousLocation, location, movingTime / 1000.0,
			routingHelper.route, interpolationPercent).firstOrNull()
	}

	private fun getZoomBySpeed(location: Location, azimuth: Float): ComplexZoom? {
		if (!settings.AUTO_ZOOM_MAP.get() || !location.hasSpeed()) {
			return null
		}
		val manualZoomPause = max(settings.AUTO_FOLLOW_ROUTE.get() * 1000L,
			MapViewTrackingUtilities.AUTO_ZOOM_DEFAULT_CHANGE_ZOOM.toLong())
		if (SystemClock.uptimeMillis() - lastManualZoomTime < manualZoomPause) {
			return null
		}
		val mapView = app.osmandMap.mapView
		return autoZoom.calculateZoomBySpeedToAnimate(view, location, -azimuth,
			app.mapViewTrackingUtilities.nextTurn, getFocusRatio(), mapView.minZoom, mapView.maxZoom,
			view.zoomLevel.swigValue())
	}

	/**
	 * The point the zoom by speed keeps the road ahead at, moved into the visible area.
	 */
	private fun getFocusRatio(): PointF {
		val ratio = autoZoom.defaultFocusRatio
		val area = map.visibleArea
		return PointF(
			(area.left + area.width() * ratio.x) / map.width,
			(area.top + area.height() * ratio.y) / map.height
		)
	}

	private fun getMyLocationPixel(): PointI {
		val area = map.visibleArea
		val y = area.top + (area.height() * mapSettings.myLocationRatioY).toInt()
		val inset = widgets.getBottomInset(area)
		val maxY = if (inset > 0) area.bottom - inset - (MY_LOCATION_HALF_SIZE_DP * map.density).toInt() else y
		return PointI(area.centerX(), min(y, maxY))
	}

	private fun isMoving(location: Location): Boolean {
		return location.hasBearing() && !MapViewTrackingUtilities.isSmallSpeedForAnimation(location)
	}

	companion object {
		/**
		 * The cluster is read at a glance from farther away than the phone, so labels and icons are drawn larger.
		 */
		const val MAP_SCALE = 1.5f

		private const val MY_LOCATION_HALF_SIZE_DP = 24
		private const val MIN_PREDICTION_TIME_MS = 100L
	}
}
