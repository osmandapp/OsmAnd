package net.osmand.plus.views.secondarymap

import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import net.osmand.Location
import net.osmand.data.RotatedTileBox
import net.osmand.data.RotatedTileBox.RotatedTileBoxBuilder
import net.osmand.core.android.AtlasMapRendererView
import net.osmand.core.android.MapRendererContext
import net.osmand.core.android.MapRendererView
import net.osmand.core.jni.AnimatedValue
import net.osmand.core.jni.PointI
import net.osmand.core.jni.SwigUtilities
import net.osmand.core.jni.TimingFunction
import net.osmand.core.jni.ZoomLevel
import net.osmand.plus.OsmAndLocationProvider.OsmAndLocationListener
import net.osmand.plus.OsmandApplication
import net.osmand.plus.base.MapViewTrackingUtilities
import net.osmand.plus.routing.RoutingHelperUtils
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.AnimateDraggingMapThread
import net.osmand.plus.views.AutoZoomBySpeedHelper
import net.osmand.plus.views.Zoom.ComplexZoom
import net.osmand.plus.views.corenative.NativeCoreContext
import net.osmand.util.MapUtils
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.log2
import kotlin.math.max

/**
 * A map with a renderer of its own for another screen, such as the car's instrument cluster. It keeps its own
 * size, zoom and heading and follows my location and the route while the main map is browsed. It reads the map
 * files of the main map and gets the style and map settings with it; the zoom by speed, the location prediction
 * and the camera timing are those of the main map. What it shows its own way comes from [Settings],
 * which the screen gives on each update. The screen takes the drawn frames from [bitmap] when [onFrameReady]
 * says one is there.
 */
class SecondaryMap private constructor(
	private val app: OsmandApplication,
	private val rendererContext: MapRendererContext,
	private val view: AtlasMapRendererView,
	private val width: Int,
	private val height: Int,
	private val density: Float,
	private val getSettings: () -> Settings,
	private val onFrameReady: () -> Unit
) {

	private val settings = app.settings
	private val overlays = SecondaryMapOverlays(app, view, density)
	// A speed filter of its own: the main map feeds the same fixes into its own one
	private val autoZoom = AutoZoomBySpeedHelper(app)
	private val handler = Handler(Looper.getMainLooper())
	private val animationKey = SwigUtilities.getOnSurfaceIconKey(1)
	private val firstFrameDrawn = AtomicBoolean()
	private var visibleArea = Rect(0, 0, width, height)
	private var mapSettings: Settings? = null
	private var lastLocation: Location? = null
	private var lastFollowTime = 0L
	private var lastManualZoomTime = 0L
	// A new renderer starts with the whole world: the first jump takes the zoom of the main map
	private var zoomSet = false
	private var released = false

	private val renderAnimationFrame = object : Runnable {
		override fun run() {
			view.requestRender()
			if (!view.isMapAnimationFinished || !view.isMapMarkersAnimationFinished) {
				handler.postDelayed(this, FRAME_INTERVAL_MS)
			}
		}
	}

	// The provider reports null when the GPS signal is lost: the map keeps the last position then
	private val locationListener = OsmAndLocationListener { location: Location? ->
		if (location != null) {
			handler.post { if (!released) follow(location) }
		}
	}

	private val frameListener = object : MapRendererView.MapRendererViewListener {
		override fun onUpdateFrame(mapRenderer: MapRendererView) {}

		override fun onFrameReady(mapRenderer: MapRendererView) {
			if (firstFrameDrawn.compareAndSet(false, true)) {
				// Placing my location and the tilt needs the renderer to have drawn once
				handler.post { if (!released) onFirstFrame() }
			}
			onFrameReady()
		}
	}

	val bitmap: Bitmap?
		get() = view.bitmap

	private fun start() {
		view.addListener(frameListener)
		app.locationProvider.addLocationListener(locationListener)
		followLastLocation()
	}

	fun release() {
		released = true
		app.locationProvider.removeLocationListener(locationListener)
		handler.removeCallbacks(renderAnimationFrame)
		view.removeListener(frameListener)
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
	 * The part of the screen not covered by the host, where my location is kept.
	 */
	fun setVisibleArea(visibleArea: Rect) {
		this.visibleArea = if (visibleArea.isEmpty) Rect(0, 0, width, height) else Rect(visibleArea)
		followLastLocation()
	}

	/**
	 * Zooms in or out for a scale gesture sent by the screen; the zoom by speed waits then, as on the main map.
	 */
	fun scaleBy(scaleFactor: Float) {
		if (scaleFactor > 0) {
			val mapView = app.osmandMap.mapView
			val zoom = (view.zoom + log2(scaleFactor)).coerceIn(mapView.minZoom.toFloat(), mapView.maxZoom.toFloat())
			cancelCameraAnimations()
			view.setZoom(zoom)
			overlays.updateRoute(getTileBox(view.target, zoom, view.azimuth))
			view.requestRender()
			lastManualZoomTime = SystemClock.uptimeMillis()
		}
	}

	private fun onFirstFrame() {
		// The renderer drops a tilt set before its first frame
		mapSettings?.let { view.setElevationAngle(it.elevationAngle) }
		followLastLocation()
	}

	/**
	 * Changes what differs from the settings shown now, like the layers of the main map do on each draw.
	 */
	private fun updateSettings() {
		val newSettings = getSettings()
		val oldSettings = mapSettings
		if (newSettings == oldSettings) {
			return
		}
		mapSettings = newSettings
		if (oldSettings?.nightMode != newSettings.nightMode) {
			rendererContext.setNightMode(newSettings.nightMode)
		}
		if (oldSettings?.elevationAngle != newSettings.elevationAngle) {
			setElevationAngle(newSettings.elevationAngle, oldSettings != null)
		}
		overlays.updateSettings(newSettings)
	}

	/**
	 * Tilts the map, 90 degrees shows it flat.
	 */
	private fun setElevationAngle(elevationAngle: Float, animate: Boolean) {
		val animator = view.mapAnimator
		animator.cancelCurrentAnimation(animationKey, AnimatedValue.ElevationAngle)
		if (animate && firstFrameDrawn.get()) {
			animator.animateElevationAngleTo(elevationAngle, AnimateDraggingMapThread.TILT_ANIMATION_TIME / 1000f,
				TimingFunction.Linear, animationKey)
			view.resumeMapAnimation()
			renderAnimationFrames()
		} else {
			view.setElevationAngle(elevationAngle)
			view.requestRender()
		}
	}

	private fun followLastLocation() {
		updateSettings()
		val location = app.locationProvider.lastKnownLocation
		if (location != null) {
			follow(location)
		} else {
			// No fix yet: show where the main map is, instead of the whole world a new renderer starts with
			val mapView = app.osmandMap.mapView
			cancelCameraAnimations()
			view.setZoom(getMainMapZoom())
			zoomSet = true
			val target31 = NativeUtilities.getPoint31FromLatLon(mapView.latitude, mapView.longitude)
			view.setMapTarget(getMyLocationPixel(), target31)
			overlays.updateRoute(getTileBox(target31, view.zoom, view.azimuth))
			view.requestRender()
		}
	}

	/**
	 * Keeps my location at its place on the screen, heading up while moving. Like the main map, the camera glides
	 * to each new fix, or to where the route says the car is by now, over the time since the previous fix, and
	 * the zoom follows the speed and the next turn.
	 */
	private fun follow(location: Location) {
		updateSettings()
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
			overlays.updateMyLocation(target, target31, 0f)
			overlays.updateRoute(getTileBox(target31, view.zoom, view.azimuth))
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
		// Where the camera goes: the route is simplified and cut for that view
		overlays.updateRoute(getTileBox(target31, zoom?.fullZoom() ?: view.zoom, azimuth ?: view.azimuth))
		renderAnimationFrames()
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
		return PointF(
			(visibleArea.left + visibleArea.width() * ratio.x) / width,
			(visibleArea.top + visibleArea.height() * ratio.y) / height
		)
	}

	/**
	 * The view of this map for the code of the main map that works with tile boxes, such as the route layer.
	 */
	private fun getTileBox(target31: PointI, zoom: Float, azimuth: Float): RotatedTileBox {
		val pixel = getMyLocationPixel()
		val baseZoom = zoom.toInt()
		return RotatedTileBoxBuilder()
			.setLocation(MapUtils.get31LatitudeY(target31.y), MapUtils.get31LongitudeX(target31.x))
			.setZoom(baseZoom)
			.setZoomFloatPart((zoom - baseZoom).toDouble())
			.setRotate(-azimuth)
			.setPixelDimensions(width, height, pixel.x.toFloat() / width, pixel.y.toFloat() / height)
			.density(density)
			.build()
	}

	private fun getMainMapZoom(): Float {
		val mapView = app.osmandMap.mapView
		return mapView.mapRenderer?.zoom ?: (mapView.zoom + mapView.zoomFloatPart)
	}

	private fun getMyLocationPixel(): PointI {
		val ratioY = mapSettings?.myLocationRatioY ?: 0.5f
		return PointI(visibleArea.centerX(), visibleArea.top + (visibleArea.height() * ratioY).toInt())
	}

	/**
	 * Whether the camera keeps my location at [pixel]. A renderer that hasn't drawn its first frame
	 * yet drops the pixel, so this is checked against the renderer and not remembered.
	 */
	private fun isAt(pixel: PointI): Boolean {
		val fixedPixel = view.targetScreenPosition
		return fixedPixel.x == pixel.x && fixedPixel.y == pixel.y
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

	/**
	 * Everything the [SecondaryMap] shows its own way, in one place. Users can't choose these for a secondary map
	 * yet: the screen that shows the map fills them with fixed values or with those of the main map. The map
	 * compares them with the ones it shows on every update and changes only what differs.
	 *
	 * The map style, its settings, my location icon and the route look are always those of the main map. Of the
	 * map layers only my location and the route are drawn: no destination and intermediate points, tracks,
	 * favorites, POI or other layers of the main map.
	 */
	data class Settings(
		val nightMode: Boolean,
		/** Where my location is kept, as a ratio of the visible area height. */
		val myLocationRatioY: Float,
		/** The tilt of the map, 90 degrees shows it flat. */
		val elevationAngle: Float
	)

	companion object {

		private const val MAX_FRAME_RATE = 20
		private const val FRAME_INTERVAL_MS = 1000L / MAX_FRAME_RATE
		private const val MIN_PREDICTION_TIME_MS = 100L

		/**
		 * Creates the map at the size and density of its screen and starts following my location,
		 * or returns null while the OpenGL core is not up. [onFrameReady] is called on the renderer's thread.
		 */
		fun create(app: OsmandApplication, width: Int, height: Int, density: Float,
		           getSettings: () -> Settings, onFrameReady: () -> Unit): SecondaryMap? {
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
			return SecondaryMap(app, rendererContext, view, width, height, density, getSettings, onFrameReady).also { it.start() }
		}
	}
}
