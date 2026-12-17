package net.osmand.plus.auto.cluster

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.LayerDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.drawable.DrawableCompat
import net.osmand.Location
import net.osmand.data.RotatedTileBox
import net.osmand.data.RotatedTileBox.RotatedTileBoxBuilder
import net.osmand.plus.OsmAndLocationProvider.OsmAndLocationListener
import net.osmand.plus.OsmandApplication
import net.osmand.plus.base.MapViewTrackingUtilities
import net.osmand.plus.profiles.LocationIcon
import net.osmand.plus.render.MapRenderRepositories
import net.osmand.plus.settings.enums.MapPosition
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.views.AutoZoomBySpeedHelper
import net.osmand.plus.views.OsmandMap
import net.osmand.plus.views.OsmandMapTileView
import net.osmand.plus.views.layers.MapVectorLayer
import net.osmand.plus.views.layers.PointLocationLayer
import net.osmand.plus.views.layers.PointNavigationLayer.TargetPointIcons
import net.osmand.plus.views.layers.RouteRenderState
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings
import net.osmand.plus.views.layers.geometry.RouteGeometryWay
import net.osmand.plus.views.layers.geometry.RouteGeometryWayContext
import net.osmand.util.MapUtils
import kotlin.math.log2
import kotlin.math.max

/**
 * The map on the car's instrument cluster when maps are drawn without OpenGL (the V1 rendering engine). The map is
 * rendered into bitmaps by a renderer of its own, on the thread of the main map's renderer, and drawn on the
 * cluster's canvas with the route, the target flags and my location, like the main map draws them in V1.
 * It follows my location heading up, as the OpenGL cluster map does, but stays flat. All calls come on the main
 * thread; [onFrameReady] asks the session to draw a frame.
 */
class ClusterCanvasMap(
	private val app: OsmandApplication,
	private val width: Int,
	private val height: Int,
	private val density: Float,
	private val onFrameReady: () -> Unit
) {

	private val handler = Handler(Looper.getMainLooper())
	private val settings = app.settings
	private val renderer: MapRenderRepositories = app.resourceManager.renderer.createSecondaryRenderer()
	private val drawSettings = DrawSettings(NIGHT_MODE)
	private val mapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
	private val mapRect = RectF()
	private val routeGeometry = RouteGeometryWay(object : RouteGeometryWayContext(app, density) {
		override fun getMapRenderer() = null
	})
	private val routeRenderState = RouteRenderState()
	private val autoZoom = AutoZoomBySpeedHelper(app)

	// How much larger than on the phone icons are drawn
	private val iconScale = density / app.resources.displayMetrics.density

	private var visibleArea = Rect(0, 0, width, height)
	private var camera: Camera? = null
	private var cameraFrom: Camera? = null
	private var cameraTo: Camera? = null
	private var animationStart = 0L
	private var animationDuration = 0L
	private var lastFollowTime = 0L
	private var lastManualZoomTime = 0L
	private var location: Location? = null
	private var targetPointIcons: TargetPointIcons? = null
	private var targetPointIconsKey: List<Float>? = null
	private var myLocationIcon: LayerDrawable? = null
	private var myLocationIconKey: List<Any>? = null
	private var released = false

	/**
	 * Where the map looks: the point at my location's place on the screen, the zoom and the rotation of the map,
	 * minus the heading while moving.
	 */
	private data class Camera(val latitude: Double, val longitude: Double, val zoom: Float, val rotate: Float)

	private val locationListener = OsmAndLocationListener { location: Location? ->
		// The provider reports null when the GPS signal is lost: the map keeps the last position then
		if (location != null) {
			handler.post { if (!released) follow(location) }
		}
	}

	private val animationFrame = object : Runnable {
		override fun run() {
			if (released) {
				return
			}
			updateAnimation()
			onFrameReady()
			if (cameraTo != null) {
				handler.postDelayed(this, FRAME_INTERVAL_MS)
			}
		}
	}

	init {
		renderer.setNightMode(NIGHT_MODE)
		app.locationProvider.addLocationListener(locationListener)
		val lastLocation = app.locationProvider.lastKnownLocation
		if (lastLocation != null) {
			follow(lastLocation)
		} else {
			showMainMapPosition()
		}
	}

	fun release() {
		released = true
		app.locationProvider.removeLocationListener(locationListener)
		handler.removeCallbacksAndMessages(null)
		app.resourceManager.renderer.releaseSecondaryRenderer(renderer)
		routeGeometry.clearRoute()
	}

	fun setVisibleArea(visibleArea: Rect) {
		this.visibleArea = if (visibleArea.isEmpty) Rect(0, 0, width, height) else Rect(visibleArea)
		onFrameReady()
	}

	/**
	 * Zooms in or out; the zoom by speed waits then, as on the main map.
	 */
	fun scaleBy(scaleFactor: Float) {
		val camera = camera ?: return
		if (scaleFactor > 0) {
			val mapView = app.osmandMap.mapView
			val zoom = (camera.zoom + log2(scaleFactor)).coerceIn(mapView.minZoom.toFloat(), mapView.maxZoom.toFloat())
			this.camera = camera.copy(zoom = zoom)
			cameraTo = cameraTo?.copy(zoom = zoom)
			lastManualZoomTime = SystemClock.uptimeMillis()
			onFrameReady()
		}
	}

	/**
	 * Draws the map as it is rendered by now and asks for a new rendering when the view has left the rendered one.
	 */
	fun draw(canvas: Canvas) {
		val tileBox = createTileBox() ?: return
		requestRenderingIfNeeded(tileBox)
		canvas.drawColor(renderer.visibleRenderingContext?.defaultColor ?: OsmandMapTileView.MAP_DEFAULT_COLOR)
		val centerX = tileBox.centerPixelX.toFloat()
		val centerY = tileBox.centerPixelY.toFloat()
		canvas.save()
		// Like the main map draws its layers: rotated with the map, positions without rotation
		canvas.rotate(tileBox.rotate, centerX, centerY)
		MapVectorLayer.drawRenderedMap(canvas, renderer, tileBox, mapPaint, mapRect)
		app.osmandMap.mapLayers.routeLayer.drawRoute(routeGeometry, routeRenderState, tileBox, NIGHT_MODE, canvas)
		drawTargetPoints(canvas, tileBox)
		drawMyLocation(canvas, tileBox)
		canvas.restore()
	}

	private fun requestRenderingIfNeeded(tileBox: RotatedTileBox) {
		if (renderer.updateMapIsNeeded(tileBox, drawSettings)) {
			// A larger area, so that the map can move and turn a bit before it is rendered again
			val renderBox = tileBox.copy()
			renderBox.increasePixelDimensions(renderBox.pixWidth / 3, renderBox.pixHeight / 4)
			app.resourceManager.updateRendererMap(renderer, renderBox, { interrupted ->
				if (!interrupted) {
					handler.post { if (!released) onFrameReady() }
				}
			}, false)
		}
	}

	private fun drawTargetPoints(canvas: Canvas, tileBox: RotatedTileBox) {
		val layer = app.osmandMap.mapLayers.navigationLayer
		// The layer's icons follow its text scale; they are drawn larger by the density of this map
		val key = listOf(iconScale, layer.textScale)
		var icons = targetPointIcons
		if (icons == null || targetPointIconsKey != key) {
			icons = layer.createTargetPointIcons(iconScale)
			targetPointIcons = icons
			targetPointIconsKey = key
		}
		canvas.save()
		layer.drawTargetPoints(canvas, tileBox, icons)
		canvas.restore()
	}

	/**
	 * Draws my location as the main map draws it in V1: the flat navigation icon of the profile, turned with
	 * the heading.
	 */
	private fun drawMyLocation(canvas: Canvas, tileBox: RotatedTileBox) {
		val location = location ?: return
		val icon = getMyLocationIcon() ?: return
		val x = tileBox.centerPixelX.toFloat()
		val y = tileBox.centerPixelY.toFloat()
		canvas.save()
		if (location.hasBearing()) {
			// The icon points to the right
			canvas.rotate(location.bearing - 90f, x, y)
		}
		AndroidUtils.drawScaledLayerDrawable(canvas, icon, x.toInt(), y.toInt(), iconScale)
		canvas.restore()
	}

	private fun getMyLocationIcon(): LayerDrawable? {
		val appMode = settings.applicationMode
		val profileColor = appMode.getProfileColor(NIGHT_MODE)
		val key = listOf(appMode, appMode.navigationIcon, profileColor)
		if (key != myLocationIconKey) {
			myLocationIconKey = key
			val iconName = PointLocationLayer.getIconName(appMode.navigationIcon, LocationIcon.MOVEMENT_DEFAULT, false, null)
			val icon = AppCompatResources.getDrawable(app, LocationIcon.fromName(iconName, false).iconId) as? LayerDrawable
			icon?.let { DrawableCompat.setTint(it.getDrawable(1), profileColor) }
			myLocationIcon = icon
		}
		return myLocationIcon
	}

	/**
	 * No fix yet: shows where the main map is.
	 */
	private fun showMainMapPosition() {
		val mapView = app.osmandMap.mapView
		camera = Camera(mapView.latitude, mapView.longitude, mapView.zoom + mapView.zoomFloatPart, 0f)
		onFrameReady()
	}

	/**
	 * Keeps my location at its place on the screen, heading up while moving. The camera glides to each new fix
	 * over the time since the previous one, and the zoom follows the speed as on the main map in V1.
	 */
	private fun follow(location: Location) {
		this.location = location
		val now = SystemClock.uptimeMillis()
		val movingTime = if (lastFollowTime > 0) now - lastFollowTime else 0L
		lastFollowTime = now

		val current = camera
		val rotate = if (isMoving(location)) -location.bearing else current?.rotate ?: 0f
		val zoom = getZoom(current, location)
		val target = Camera(location.latitude, location.longitude, zoom, rotate)
		val animate = current != null && settings.ANIMATE_MY_LOCATION.get()
				&& movingTime in 1..MAX_ANIMATION_MS
		if (!animate) {
			camera = target
			cameraTo = null
			onFrameReady()
			return
		}
		cameraFrom = camera
		cameraTo = target
		animationStart = now
		animationDuration = max(movingTime, MIN_ANIMATION_MS)
		handler.removeCallbacks(animationFrame)
		handler.post(animationFrame)
	}

	private fun updateAnimation() {
		val from = cameraFrom ?: return
		val to = cameraTo ?: return
		val progress = ((SystemClock.uptimeMillis() - animationStart).toFloat() / animationDuration).coerceAtMost(1f)
		val rotateDelta = MapUtils.unifyRotationDiff(from.rotate, to.rotate)
		camera = Camera(
			from.latitude + (to.latitude - from.latitude) * progress,
			from.longitude + (to.longitude - from.longitude) * progress,
			from.zoom + (to.zoom - from.zoom) * progress,
			MapUtils.unifyRotationTo360(from.rotate + rotateDelta * progress)
		)
		if (progress >= 1f) {
			cameraTo = null
		}
	}

	private fun getZoom(camera: Camera?, location: Location): Float {
		if (camera == null) {
			val mapView = app.osmandMap.mapView
			return mapView.zoom + mapView.zoomFloatPart
		}
		val manualZoomPause = max(settings.AUTO_FOLLOW_ROUTE.get() * 1000L,
			MapViewTrackingUtilities.AUTO_ZOOM_DEFAULT_CHANGE_ZOOM.toLong())
		if (!settings.AUTO_ZOOM_MAP.get() || !location.hasSpeed()
			|| SystemClock.uptimeMillis() - lastManualZoomTime < manualZoomPause) {
			return camera.zoom
		}
		val tileBox = createTileBox(camera) ?: return camera.zoom
		return autoZoom.calculateAutoZoomBySpeedV1(tileBox, location.speed)?.fullZoom() ?: camera.zoom
	}

	private fun createTileBox(camera: Camera? = this.camera): RotatedTileBox? {
		camera ?: return null
		val area = visibleArea
		val pixelX = area.centerX().toFloat()
		val pixelY = area.top + area.height() * MapPosition.BOTTOM.ratioY
		val baseZoom = camera.zoom.toInt()
		return RotatedTileBoxBuilder()
			.setLocation(camera.latitude, camera.longitude)
			.setZoom(baseZoom)
			.setZoomFloatPart((camera.zoom - baseZoom).toDouble())
			.setRotate(camera.rotate)
			.setPixelDimensions(width, height, pixelX / width, pixelY / height)
			.density(density)
			.setMapDensity(OsmandMap.getMapDensitySettings(app) * max(1.0, density.toDouble()))
			.build()
	}

	private fun isMoving(location: Location): Boolean {
		return location.hasBearing() && !MapViewTrackingUtilities.isSmallSpeedForAnimation(location)
	}

	companion object {
		/** Always night, like the instruments around it, as the OpenGL cluster map. */
		private const val NIGHT_MODE = true
		private const val FRAME_INTERVAL_MS = 1000L / 15
		private const val MIN_ANIMATION_MS = 300L
		private const val MAX_ANIMATION_MS = 2000L
	}
}