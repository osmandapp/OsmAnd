package net.osmand.plus.views.corenative

import android.graphics.drawable.LayerDrawable
import android.os.Handler
import android.os.Looper
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.drawable.DrawableCompat
import net.osmand.Location
import net.osmand.core.android.MapRendererView
import net.osmand.core.jni.AnimatedValue
import net.osmand.core.jni.MapMarker
import net.osmand.core.jni.MapMarkersCollection
import net.osmand.core.jni.Model3D
import net.osmand.core.jni.PointI
import net.osmand.core.jni.SWIGTYPE_p_void
import net.osmand.core.jni.SwigUtilities
import net.osmand.core.jni.TimingFunction
import net.osmand.core.jni.Utilities
import net.osmand.data.RotatedTileBox
import net.osmand.data.RotatedTileBox.RotatedTileBoxBuilder
import net.osmand.plus.OsmandApplication
import net.osmand.plus.profiles.LocationIcon
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.AnimateDraggingMapThread
import net.osmand.plus.views.layers.PointLocationLayer
import net.osmand.plus.views.layers.RouteRenderState
import net.osmand.plus.views.layers.core.FavoritesTileProvider
import net.osmand.plus.views.layers.geometry.RouteGeometryWay
import net.osmand.plus.views.layers.geometry.RouteGeometryWayContext
import net.osmand.util.MapUtils

/**
 * What a [SecondaryMap] shows and how its camera moves. Each screen, such as the car's instrument cluster or a
 * watch, has overlays of its own that decide where my location is kept and how the camera follows it. This class
 * has what every one of them needs: my location drawn like on the main map, the route drawn by the route layer
 * of the main map, the tilt and the camera helpers. The map layers of the app are bound to the renderer of the
 * main map and can't draw here. All calls come on the main thread.
 */
abstract class SecondaryMapOverlays(protected val map: SecondaryMap) {

	protected val app: OsmandApplication = map.app
	protected val view: MapRendererView = map.renderer
	protected val animationKey: SWIGTYPE_p_void = SwigUtilities.getOnSurfaceIconKey(1)

	private val handler = Handler(Looper.getMainLooper())
	private val markers = MapMarkersCollection()
	private val routeGeometry = RouteGeometryWay(object : RouteGeometryWayContext(app, map.density) {
		override fun getMapRenderer(): MapRendererView = view
	})
	private val routeRenderState = RouteRenderState()
	private var elevationAngle: Float? = null

	private var myLocationMarker: MapMarker? = null
	private var myLocationIconKey: SWIGTYPE_p_void? = null
	private var profileKey: List<Any>? = null
	private var markerLocation: Location? = null
	private var markerLocation31: PointI? = null
	private var brokenModelName: String? = null
	private var targetPointsMarkers: MapMarkersCollection? = null
	private var targetPointsKey: List<Any>? = null
	private var favorites: FavoritesTileProvider? = null
	private var favoritesKey: List<Any>? = null
	private var mapMarkers: MapMarkersCollection? = null
	private var mapMarkersKey: List<Any>? = null

	/**
	 * How much larger than on the main map icons are drawn, as the screens differ in density.
	 */
	private val iconScale: Float
		get() = map.density / app.resources.displayMetrics.density

	/**
	 * The most frames per second the map draws: the screen shows each one as a copied bitmap.
	 */
	open val maxFrameRate: Int
		get() = 20

	init {
		view.addSymbolsProvider(markers)
	}

	/**
	 * Called when the map starts, after the renderer has drawn its first frame, when the visible area changes and
	 * on each location fix. [location] is the last known one, null before the first fix.
	 */
	abstract fun update(location: Location?)

	/**
	 * A scale gesture sent by the screen.
	 */
	open fun onScale(scaleFactor: Float) {}

	/**
	 * Removes everything the overlays added to the renderer, before the renderer is released.
	 */
	open fun release() {
		view.removeSymbolsProvider(markers)
		markers.removeAllMarkers()
		routeGeometry.clearRoute()
		routeGeometry.resetSymbolProviders()
		myLocationMarker = null
		profileKey = null
		removeTargetPoints()
		removeFavorites()
		removeMapMarkers()
	}

	/**
	 * Draws the flags of the start, the intermediate points and the destination as the main map draws them.
	 * They are built again only when the points or the way the main map shows them change.
	 */
	protected fun updateTargetPoints() {
		val layer = app.osmandMap.mapLayers.navigationLayer
		val points = app.targetPointsHelper.allPoints.map { it.latLon }
		val key = listOf(points, layer.textScale, map.isNightMode)
		if (key == targetPointsKey) {
			return
		}
		removeTargetPoints()
		targetPointsKey = key
		if (points.isNotEmpty()) {
			val collection = MapMarkersCollection()
			layer.addTargetPoints(collection, map.isNightMode, iconScale)
			view.addSymbolsProvider(collection)
			targetPointsMarkers = collection
		}
	}

	private fun removeTargetPoints() {
		targetPointsMarkers?.let {
			view.removeSymbolsProvider(it)
			it.removeAllMarkers()
		}
		targetPointsMarkers = null
		targetPointsKey = null
	}

	/**
	 * Draws the favorites as the main map draws them. They are built again only when they or the way the main
	 * map shows them change.
	 */
	protected fun updateFavorites() {
		val layer = app.osmandMap.mapLayers.favouritesLayer
		val key = listOf(app.favoritesHelper.lastModifiedTime, app.settings.SHOW_FAVORITES.get(),
			app.mapMarkersHelper.markersVersion, layer.textScale, layer.isTextVisible, map.isNightMode)
		if (key != favoritesKey) {
			removeFavorites()
			favoritesKey = key
			favorites = layer.createFavoritesProvider(map.isNightMode, iconScale)?.also { it.drawSymbols(view) }
		}
	}

	private fun removeFavorites() {
		favorites?.clearSymbols(view)
		favorites = null
		favoritesKey = null
	}

	/**
	 * Draws the map markers as the main map draws them, without the lines and arrows to them. They are built
	 * again only when they or the way the main map shows them change.
	 */
	protected fun updateMapMarkers() {
		val layer = app.osmandMap.mapLayers.mapMarkersLayer
		val markersHelper = app.mapMarkersHelper
		val show = app.settings.SHOW_MAP_MARKERS.get()
		val key = listOf(show, markersHelper.markersVersion, markersHelper.mapMarkers.size, layer.textScale,
			app.targetPointsHelper.allPoints.map { it.latLon })
		if (key != mapMarkersKey) {
			removeMapMarkers()
			mapMarkersKey = key
			if (show) {
				val collection = MapMarkersCollection()
				layer.addMapMarkers(collection, iconScale)
				view.addSymbolsProvider(collection)
				mapMarkers = collection
			}
		}
	}

	private fun removeMapMarkers() {
		mapMarkers?.let {
			view.removeSymbolsProvider(it)
			it.removeAllMarkers()
		}
		mapMarkers = null
		mapMarkersKey = null
	}

	/**
	 * Draws the route like the main map does, in the night mode of this map, for the part of the map [tileBox] covers.
	 */
	protected fun updateRoute(tileBox: RotatedTileBox) {
		app.osmandMap.mapLayers.routeLayer.drawRoute(routeGeometry, routeRenderState, tileBox, map.isNightMode)
	}

	/**
	 * The view of this map for the code of the main map that works with tile boxes, such as the route layer:
	 * [target31] at [pixel], seen at [zoom] and turned to [azimuth].
	 */
	protected fun getTileBox(target31: PointI, pixel: PointI, zoom: Float, azimuth: Float): RotatedTileBox {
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

	/**
	 * Tilts the map, 90 degrees shows it flat, animating a change. The renderer drops a tilt set before its
	 * first frame, so it is set again then without animation.
	 */
	protected fun updateElevationAngle(elevationAngle: Float) {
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

	protected fun getMainMapZoom(): Float {
		val mapView = app.osmandMap.mapView
		return mapView.mapRenderer?.zoom ?: (mapView.zoom + mapView.zoomFloatPart)
	}

	/**
	 * Whether the camera keeps the target at [pixel]. A renderer that hasn't drawn its first frame
	 * yet drops the pixel, so this is checked against the renderer and not remembered.
	 */
	protected fun isAt(pixel: PointI): Boolean {
		val fixedPixel = view.targetScreenPosition
		return fixedPixel.x == pixel.x && fixedPixel.y == pixel.y
	}

	protected fun cancelCameraAnimations() {
		val animator = view.mapAnimator
		for (value in arrayOf(AnimatedValue.Target, AnimatedValue.Azimuth, AnimatedValue.Zoom)) {
			animator.cancelCurrentAnimation(animationKey, value)
		}
	}

	/**
	 * Moves my location to [location31], gliding there over [animationSeconds] or jumping when it is 0.
	 */
	protected fun updateMyLocation(location: Location, location31: PointI, animationSeconds: Float) {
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
		return listOf(appMode, appMode.navigationIcon, appMode.getProfileColor(map.isNightMode))
	}

	/**
	 * Draws my location like the main map does while navigating: as the 3D model of the profile's navigation
	 * icon, which keeps its shape on a tilted map, or as its flat icon.
	 */
	private fun recreateMyLocationMarker() {
		myLocationMarker?.let { markers.removeMarker(it) }
		myLocationMarker = null
		myLocationIconKey = null
		val appMode = app.settings.applicationMode
		val profileColor = appMode.getProfileColor(map.isNightMode)
		val iconName = PointLocationLayer.getIconName(appMode.navigationIcon, LocationIcon.MOVEMENT_DEFAULT,
			true, brokenModelName)
		var model: Model3D? = null
		var icon: LayerDrawable? = null
		if (LocationIcon.isModel(iconName)) {
			model = loadModel(iconName)?.also { it.setMainColor(NativeUtilities.createFColorARGB(profileColor)) }
		} else {
			icon = AppCompatResources.getDrawable(app, LocationIcon.fromName(iconName, false).iconId) as? LayerDrawable
			icon?.let { DrawableCompat.setTint(it.getDrawable(1), profileColor) }
		}
		val marker = PointLocationLayer.CoreMapMarker.createAndAddToCollection(app, markers, MY_LOCATION_MARKER_ID,
			app.osmandMap.mapLayers.locationLayer.pointsOrder, icon, model, 0, iconScale, profileColor, false)
			?: return
		// The accuracy circle and the heading are of the main map only
		marker.marker.setIsAccuracyCircleVisible(false)
		myLocationMarker = marker.marker
		myLocationIconKey = marker.onSurfaceIconKey
	}

	/**
	 * The model, or null while it loads: my location is drawn again when it is loaded or found broken.
	 */
	private fun loadModel(modelName: String): Model3D? {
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
		if (location != null && location31 != null) {
			recreateMyLocationMarker()
			updateMyLocation(location, location31, 0f)
		}
	}

	companion object {
		private const val MY_LOCATION_MARKER_ID = 1
	}
}
