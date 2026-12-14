package net.osmand.plus.views.secondarymap

import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import net.osmand.Location
import net.osmand.core.android.AtlasMapRendererView
import net.osmand.core.android.MapRendererContext
import net.osmand.core.android.MapRendererView
import net.osmand.core.jni.AnimatedValue
import net.osmand.core.jni.PointI
import net.osmand.core.jni.SwigUtilities
import net.osmand.core.jni.TimingFunction
import net.osmand.core.jni.ZoomLevel
import net.osmand.plus.OsmandApplication
import net.osmand.plus.base.MapViewTrackingUtilities
import net.osmand.plus.routing.RoutingHelperUtils
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.AnimateDraggingMapThread
import net.osmand.plus.views.AutoZoomBySpeedHelper
import net.osmand.plus.views.Zoom.ComplexZoom
import net.osmand.plus.views.corenative.NativeCoreContext
import net.osmand.util.MapUtils
import kotlin.math.log2
import kotlin.math.max

/**
 * A map with a renderer of its own for another screen, such as the car's instrument cluster: it keeps its own
 * size, zoom and heading and follows my location while the main map is browsed. It reads the map files of the
 * main map and gets the style and map settings with it; the zoom by speed, the location prediction and the
 * camera timing are those of the main map.
 */
class SecondaryMap private constructor(
	private val app: OsmandApplication,
	private val rendererContext: MapRendererContext,
	private val view: AtlasMapRendererView,
	private val width: Int,
	private val height: Int,
	density: Float
) {

	private val settings = app.settings
	private val overlays = SecondaryMapOverlays(app, view, density)
	// A speed filter of its own: the main map feeds the same fixes into its own one
	private val autoZoom = AutoZoomBySpeedHelper(app)
	private val handler = Handler(Looper.getMainLooper())
	private val animationKey = SwigUtilities.getOnSurfaceIconKey(1)
	private var lastLocation: Location? = null
	private var lastFollowTime = 0L
	private var lastManualZoomTime = 0L
	// A new renderer starts with the whole world: the first jump takes the zoom of the main map
	private var zoomSet = false

	private val renderAnimationFrame = object : Runnable {
		override fun run() {
			view.requestRender()
			if (!view.isMapAnimationFinished || !view.isMapMarkersAnimationFinished) {
				handler.postDelayed(this, FRAME_INTERVAL_MS)
			}
		}
	}

	val bitmap: Bitmap?
		get() = view.bitmap

	fun setNightMode(nightMode: Boolean) {
		rendererContext.setNightMode(nightMode)
		overlays.setNightMode(nightMode)
	}

	fun updateProfile() {
		overlays.updateProfile()
	}

	fun updateRoute() {
		overlays.updateRoute()
	}

	fun setFrameListener(onFrameReady: () -> Unit) {
		view.addListener(object : MapRendererView.MapRendererViewListener {
			override fun onUpdateFrame(mapRenderer: MapRendererView) {}

			override fun onFrameReady(mapRenderer: MapRendererView) {
				onFrameReady()
			}
		})
	}

	/**
	 * Tilts the map, 90 degrees shows it flat.
	 */
	fun setElevationAngle(elevationAngle: Float, animate: Boolean) {
		val animator = view.mapAnimator
		animator.cancelCurrentAnimation(animationKey, AnimatedValue.ElevationAngle)
		if (elevationAngle == view.elevationAngle) {
			return
		}
		if (animate) {
			animator.animateElevationAngleTo(elevationAngle, AnimateDraggingMapThread.TILT_ANIMATION_TIME / 1000f,
				TimingFunction.Linear, animationKey)
			view.resumeMapAnimation()
			renderAnimationFrames()
		} else {
			view.setElevationAngle(elevationAngle)
			view.requestRender()
		}
	}

	/**
	 * Shows [latitude], [longitude] while there is no location fix yet, at the zoom of the main map,
	 * instead of the whole world a new renderer starts with.
	 */
	fun showPosition(latitude: Double, longitude: Double, visibleArea: Rect, positionRatioY: Float) {
		cancelCameraAnimations()
		view.setZoom(getMainMapZoom())
		zoomSet = true
		view.setMapTarget(getScreenPoint(visibleArea, positionRatioY), NativeUtilities.getPoint31FromLatLon(latitude, longitude))
		view.requestRender()
	}

	/**
	 * Keeps my location at [positionRatioY] of the visible area height, heading up while moving. Like the main map,
	 * the camera glides to each new fix, or to where the route says the car is by now, over the time since the
	 * previous fix, and the zoom follows the speed and the next turn.
	 */
	fun follow(location: Location, visibleArea: Rect, positionRatioY: Float) {
		val now = SystemClock.uptimeMillis()
		val movingTime = if (lastFollowTime > 0) now - lastFollowTime else 0L
		val previousLocation = lastLocation
		lastFollowTime = now
		lastLocation = location

		val target = predictLocation(previousLocation, location, movingTime) ?: location
		val target31 = NativeUtilities.getPoint31FromLatLon(target.latitude, target.longitude)
		val point = getScreenPoint(visibleArea, positionRatioY)
		val azimuth = if (isMoving(location)) location.bearing else null
		val zoom = getZoomBySpeed(location, azimuth ?: view.azimuth, visibleArea)

		cancelCameraAnimations()
		val animate = settings.ANIMATE_MY_LOCATION.get() && isAt(point)
				&& movingTime > 0 && movingTime <= AnimateDraggingMapThread.SKIP_ANIMATION_TIMEOUT
		if (!animate) {
			azimuth?.let { view.setAzimuth(it) }
			view.setZoom(zoom?.fullZoom() ?: if (zoomSet) view.zoom else getMainMapZoom())
			zoomSet = true
			view.setMapTarget(point, target31)
			overlays.updateMyLocation(target, target31, 0f)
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
		overlays.updateMyLocation(target, target31, seconds)
		renderAnimationFrames()
	}

	/**
	 * Zooms in or out for a scale gesture sent by the car; the zoom by speed waits then, as on the main map.
	 */
	fun scaleBy(scaleFactor: Float) {
		if (scaleFactor > 0) {
			val mapView = app.osmandMap.mapView
			val zoom = (view.zoom + log2(scaleFactor)).coerceIn(mapView.minZoom.toFloat(), mapView.maxZoom.toFloat())
			cancelCameraAnimations()
			view.setZoom(zoom)
			view.requestRender()
			lastManualZoomTime = SystemClock.uptimeMillis()
		}
	}

	fun release() {
		handler.removeCallbacks(renderAnimationFrame)
		view.stopMapAnimation()
		overlays.release()
		val mainContext = NativeCoreContext.getMapRendererContext()
		if (mainContext != null) {
			mainContext.releaseSecondaryContext(rendererContext)
		} else {
			rendererContext.releaseMapRendererView(null)
		}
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

	private fun getZoomBySpeed(location: Location, azimuth: Float, visibleArea: Rect): ComplexZoom? {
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
			app.mapViewTrackingUtilities.nextTurn, getFocusRatio(visibleArea),
			mapView.minZoom, mapView.maxZoom, view.zoomLevel.swigValue())
	}

	/**
	 * The point the zoom by speed keeps the road ahead at, moved into the part of the screen the car leaves visible.
	 */
	private fun getFocusRatio(visibleArea: Rect): PointF {
		val ratio = autoZoom.defaultFocusRatio
		if (visibleArea.isEmpty || width <= 0 || height <= 0) {
			return ratio
		}
		return PointF(
			(visibleArea.left + visibleArea.width() * ratio.x) / width,
			(visibleArea.top + visibleArea.height() * ratio.y) / height
		)
	}

	private fun getMainMapZoom(): Float {
		val mapView = app.osmandMap.mapView
		return mapView.mapRenderer?.zoom ?: (mapView.zoom + mapView.zoomFloatPart)
	}

	private fun getScreenPoint(visibleArea: Rect, positionRatioY: Float): PointI {
		return PointI(visibleArea.centerX(), visibleArea.top + (visibleArea.height() * positionRatioY).toInt())
	}

	/**
	 * Whether the camera keeps my location at [point]. A renderer that hasn't drawn its first frame
	 * yet drops the pixel, so this is checked against the renderer and not remembered.
	 */
	private fun isAt(point: PointI): Boolean {
		val fixedPixel = view.targetScreenPosition
		return fixedPixel.x == point.x && fixedPixel.y == point.y
	}

	private fun renderAnimationFrames() {
		handler.removeCallbacks(renderAnimationFrame)
		handler.post(renderAnimationFrame)
	}

	private fun cancelCameraAnimations() {
		val animator = view.mapAnimator
		for (value in arrayOf(AnimatedValue.Target, AnimatedValue.Azimuth, AnimatedValue.Zoom)) {
			animator.cancelCurrentAnimation(animationKey, value)
		}
	}

	private fun isMoving(location: Location): Boolean {
		return location.hasBearing() && !MapViewTrackingUtilities.isSmallSpeedForAnimation(location)
	}

	companion object {

		private const val MAX_FRAME_RATE = 20
		private const val FRAME_INTERVAL_MS = 1000L / MAX_FRAME_RATE
		private const val MIN_PREDICTION_TIME_MS = 100L

		/**
		 * Creates the map at the size and density of its screen, or returns null while the OpenGL core is not up.
		 */
		fun create(app: OsmandApplication, width: Int, height: Int, density: Float): SecondaryMap? {
			val mainContext = NativeCoreContext.getMapRendererContext()
			if (!NativeCoreContext.isInit() || mainContext == null) {
				return null
			}
			val rendererContext = mainContext.createSecondaryContext(density)
			val mapView = app.osmandMap.mapView
			val view = AtlasMapRendererView(app)
			rendererContext.presetMapRendererOptions(view, false)
			view.setupRenderer(app, width, height, null)
			view.setMinZoomLevel(ZoomLevel.swigToEnum(mapView.minZoom))
			view.setMaxZoomLevel(ZoomLevel.swigToEnum(mapView.maxZoom))
			view.setFlatEarth(!app.settings.SPHERICAL_MAP.get())
			view.setMaximumFrameRate(MAX_FRAME_RATE)
			rendererContext.setMapRendererView(view)
			return SecondaryMap(app, rendererContext, view, width, height, density)
		}
	}
}
