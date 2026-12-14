package net.osmand.plus.auto.cluster

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PointF
import android.graphics.drawable.LayerDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.appcompat.content.res.AppCompatResources
import androidx.car.app.CarContext
import androidx.core.graphics.drawable.DrawableCompat
import net.osmand.Location
import net.osmand.core.android.MapRendererView
import net.osmand.core.jni.AnimatedValue
import net.osmand.core.jni.MapMarker
import net.osmand.core.jni.MapMarkerBuilder
import net.osmand.core.jni.MapMarkersCollection
import net.osmand.core.jni.Model3D
import net.osmand.core.jni.PointI
import net.osmand.core.jni.SWIGTYPE_p_void
import net.osmand.core.jni.SwigUtilities
import net.osmand.core.jni.TimingFunction
import net.osmand.core.jni.Utilities
import net.osmand.data.RotatedTileBox
import net.osmand.data.RotatedTileBox.RotatedTileBoxBuilder
import net.osmand.plus.base.MapViewTrackingUtilities
import net.osmand.plus.profiles.LocationIcon
import net.osmand.plus.routing.RoutingHelperUtils
import net.osmand.plus.settings.enums.MapPosition
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.AnimateDraggingMapThread
import net.osmand.plus.views.AutoZoomBySpeedHelper
import net.osmand.plus.views.Zoom.ComplexZoom
import net.osmand.plus.views.corenative.SecondaryMap
import net.osmand.plus.views.corenative.SecondaryMapOverlays
import net.osmand.plus.views.layers.RouteRenderState
import net.osmand.plus.views.layers.geometry.RouteGeometryWay
import net.osmand.plus.views.layers.geometry.RouteGeometryWayContext
import net.osmand.util.MapUtils
import kotlin.math.log2
import kotlin.math.max

/**
 * The map on the car's instrument cluster: it follows my location heading up, with the zoom by speed, the
 * location prediction and the camera timing of the main map, and draws my location and the route.
 *
 * Users can't change the cluster map yet, so [Settings] holds fixed values or those of the main map. The map
 * style, its settings, my location icon and the route look are those of the main map. Of the map layers only
 * my location and the route are drawn: the route by the route layer itself, my location here, as the layers
 * are bound to the renderer of the main map. No destination and intermediate points, tracks, favorites or POI.
 */
class ClusterMapOverlays(
	private val map: SecondaryMap,
	private val carContext: CarContext
) : SecondaryMapOverlays {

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

	private val app = map.app
	private val view = map.renderer
	private val settings = app.settings
	// A speed filter of its own: the main map feeds the same fixes into its own one
	private val autoZoom = AutoZoomBySpeedHelper(app)
	private val handler = Handler(Looper.getMainLooper())
	private val animationKey = SwigUtilities.getOnSurfaceIconKey(1)
	private val markers = MapMarkersCollection()
	private val routeGeometry = RouteGeometryWay(object : RouteGeometryWayContext(app, map.density) {
		override fun getMapRenderer(): MapRendererView = view
	})
	private val routeRenderState = RouteRenderState()

	private var mapSettings = getSettings()
	private var elevationAngle: Float? = null
	private var lastLocation: Location? = null
	private var lastFollowTime = 0L
	private var lastManualZoomTime = 0L
	// A new renderer starts with the whole world: the first jump takes the zoom of the main map
	private var zoomSet = false

	private var myLocationMarker: MapMarker? = null
	private var myLocationIconKey: SWIGTYPE_p_void? = null
	private var profileKey: List<Any>? = null
	private var markerLocation: Location? = null
	private var markerLocation31: PointI? = null
	private var brokenModelName: String? = null

	private val nightMode: Boolean
		get() = mapSettings.nightMode

	init {
		view.addSymbolsProvider(markers)
	}

	/**
	 * The fixed values and those taken from the main map:
	 * - day or night: as the car says;
	 * - my location: at the bottom, as the cluster map always turns with the heading;
	 * - tilt: that of the main map.
	 */
	private fun getSettings(): Settings {
		return Settings(
			nightMode = carContext.isDarkMode,
			myLocationRatioY = MapPosition.BOTTOM.ratioY,
			elevationAngle = app.osmandMap.mapView.elevationAngle
		)
	}

	override fun update(location: Location?) {
		mapSettings = getSettings()
		map.setNightMode(mapSettings.nightMode)
		updateElevationAngle()
		if (location != null) {
			follow(location)
		} else {
			showMainMapPosition()
		}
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
			updateRoute(getTileBox(view.target, zoom, view.azimuth))
			view.requestRender()
			lastManualZoomTime = SystemClock.uptimeMillis()
		}
	}

	override fun release() {
		view.removeSymbolsProvider(markers)
		markers.removeAllMarkers()
		routeGeometry.clearRoute()
		routeGeometry.resetSymbolProviders()
		myLocationMarker = null
		profileKey = null
	}

	/**
	 * The renderer drops a tilt set before its first frame, so it is set again then without animation.
	 */
	private fun updateElevationAngle() {
		val elevationAngle = mapSettings.elevationAngle
		if (!map.isFirstFrameDrawn) {
			view.setElevationAngle(elevationAngle)
			return
		}
		val oldElevationAngle = this.elevationAngle
		if (oldElevationAngle == elevationAngle) {
			return
		}
		this.elevationAngle = elevationAngle
		val animator = view.mapAnimator
		animator.cancelCurrentAnimation(animationKey, AnimatedValue.ElevationAngle)
		if (oldElevationAngle != null) {
			animator.animateElevationAngleTo(elevationAngle, AnimateDraggingMapThread.TILT_ANIMATION_TIME / 1000f,
				TimingFunction.Linear, animationKey)
			view.resumeMapAnimation()
			map.renderAnimationFrames()
		} else {
			view.setElevationAngle(elevationAngle)
			view.requestRender()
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
		updateRoute(getTileBox(target31, view.zoom, view.azimuth))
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
			updateRoute(getTileBox(target31, view.zoom, view.azimuth))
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
		updateRoute(getTileBox(target31, zoom?.fullZoom() ?: view.zoom, azimuth ?: view.azimuth))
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

	/**
	 * Draws the route like the main map does, for the part of the map [tileBox] covers.
	 */
	private fun updateRoute(tileBox: RotatedTileBox) {
		app.osmandMap.mapLayers.routeLayer.drawRoute(routeGeometry, routeRenderState, tileBox)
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
			.setPixelDimensions(map.width, map.height, pixel.x.toFloat() / map.width, pixel.y.toFloat() / map.height)
			.density(map.density)
			.build()
	}

	private fun getMainMapZoom(): Float {
		val mapView = app.osmandMap.mapView
		return mapView.mapRenderer?.zoom ?: (mapView.zoom + mapView.zoomFloatPart)
	}

	private fun getMyLocationPixel(): PointI {
		val area = map.visibleArea
		return PointI(area.centerX(), area.top + (area.height() * mapSettings.myLocationRatioY).toInt())
	}

	/**
	 * Whether the camera keeps my location at [pixel]. A renderer that hasn't drawn its first frame
	 * yet drops the pixel, so this is checked against the renderer and not remembered.
	 */
	private fun isAt(pixel: PointI): Boolean {
		val fixedPixel = view.targetScreenPosition
		return fixedPixel.x == pixel.x && fixedPixel.y == pixel.y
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
	 * Moves my location to [location31], gliding there over [animationSeconds] or jumping when it is 0.
	 */
	private fun updateMyLocation(location: Location, location31: PointI, animationSeconds: Float) {
		markerLocation = location
		markerLocation31 = location31
		val profileKey = getProfileKey()
		if (this.profileKey != profileKey) {
			this.profileKey = profileKey
			recreateMyLocationMarker()
		}
		val marker = myLocationMarker ?: return
		val animator = view.mapMarkersAnimator
		animator.cancelAnimations(marker)
		// The icon and the model point to the right, like on the main map
		val direction = if (location.hasBearing()) location.bearing - 90f else null
		val hasModel = marker.model3D != null
		if (animationSeconds > 0) {
			animator.animatePositionTo(marker, location31, animationSeconds, TimingFunction.Linear)
			if (direction != null) {
				val normalized = Utilities.normalizedAngleDegrees(direction.toDouble()).toFloat()
				if (hasModel) {
					animator.animateModel3DDirectionTo(marker, normalized, animationSeconds, TimingFunction.Linear)
				} else {
					animator.animateDirectionTo(marker, myLocationIconKey, normalized, animationSeconds, TimingFunction.Linear)
				}
			}
			view.resumeMapMarkersAnimation()
		} else {
			marker.setPosition(location31)
			if (direction != null) {
				if (hasModel) {
					marker.setModel3DDirection(direction)
				} else {
					marker.setOnMapSurfaceIconDirection(myLocationIconKey, direction)
				}
			}
		}
		marker.setIsHidden(false)
	}

	/**
	 * What my location is drawn from: a change of any of these redraws it.
	 */
	private fun getProfileKey(): List<Any> {
		val appMode = app.settings.applicationMode
		return listOf(appMode, appMode.navigationIcon, appMode.getProfileColor(nightMode))
	}

	/**
	 * Draws my location like the main map does: as the 3D model of the profile's navigation icon,
	 * which keeps its shape on a tilted map, or as a flat icon when the model can't be loaded.
	 */
	private fun recreateMyLocationMarker(): MapMarker? {
		myLocationMarker?.let { markers.removeMarker(it) }
		myLocationMarker = null
		myLocationIconKey = null
		val appMode = app.settings.applicationMode
		val profileColor = appMode.getProfileColor(nightMode)
		val builder = MapMarkerBuilder()
			.setMarkerId(MY_LOCATION_MARKER_ID)
			.setBaseOrder(app.osmandMap.mapLayers.locationLayer.pointsOrder)
			.setPinIconVerticalAlignment(MapMarker.PinIconVerticalAlignment.CenterVertical)
			.setPinIconHorisontalAlignment(MapMarker.PinIconHorisontalAlignment.CenterHorizontal)
			.setIsHidden(true)

		val model = getNavigationModel()
		if (model != null) {
			model.setMainColor(NativeUtilities.createFColorARGB(profileColor))
			builder.setModel3D(model)
			builder.setModel3DMaxSizeInPixels((MODEL_3D_MAX_SIZE_DP * map.density).toInt())
		} else {
			val icon = createMyLocationIcon(profileColor) ?: return null
			val iconKey = SwigUtilities.getOnSurfaceIconKey(1)
			builder.addOnMapSurfaceIcon(iconKey, NativeUtilities.createSkImageFromBitmap(icon))
			myLocationIconKey = iconKey
		}
		val marker = builder.buildAndAddToCollection(markers)
		myLocationMarker = marker
		return marker
	}

	private fun getNavigationModel(): Model3D? {
		var iconName = app.settings.applicationMode.navigationIcon
		if (LocationIcon.isModelRepresented(iconName)) {
			iconName = LocationIcon.fromName(iconName, false).represented3DModelKey
		}
		if (!LocationIcon.isModel(iconName) || iconName == brokenModelName) {
			return null
		}
		val modelName = iconName
		return app.model3dHelper.getModel(modelName) { model ->
			handler.post {
				if (model == null) {
					brokenModelName = modelName
				}
				redrawMyLocation()
			}
			true
		}
	}

	private fun redrawMyLocation() {
		val location = markerLocation
		val location31 = markerLocation31
		if (myLocationMarker != null && location != null && location31 != null) {
			recreateMyLocationMarker()
			updateMyLocation(location, location31, 0f)
		}
	}

	/**
	 * The flat icon in the map's own density: the drawable comes in the phone's.
	 */
	private fun createMyLocationIcon(profileColor: Int): Bitmap? {
		val iconName = app.settings.applicationMode.navigationIcon
		val locationIcon = if (LocationIcon.isModel(iconName)) {
			LocationIcon.MOVEMENT_DEFAULT
		} else {
			LocationIcon.fromName(iconName, false)
		}
		val drawable = AppCompatResources.getDrawable(app, locationIcon.iconId) as? LayerDrawable ?: return null
		DrawableCompat.setTint(drawable.getDrawable(1), profileColor)
		val scale = map.density / app.resources.displayMetrics.density
		val width = (drawable.intrinsicWidth * scale).toInt().coerceAtLeast(1)
		val height = (drawable.intrinsicHeight * scale).toInt().coerceAtLeast(1)
		val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
		AndroidUtils.drawScaledLayerDrawable(Canvas(bitmap), drawable, width / 2, height / 2, scale)
		return bitmap
	}

	companion object {
		private const val MIN_PREDICTION_TIME_MS = 100L
		private const val MY_LOCATION_MARKER_ID = 1
		private const val MODEL_3D_MAX_SIZE_DP = 6f
	}
}
