package net.osmand.plus.views.secondarymap

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.LayerDrawable
import android.os.Handler
import android.os.Looper
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.drawable.DrawableCompat
import net.osmand.Location
import net.osmand.core.android.MapRendererView
import net.osmand.core.jni.MapMarker
import net.osmand.core.jni.MapMarkerBuilder
import net.osmand.core.jni.MapMarkersCollection
import net.osmand.core.jni.Model3D
import net.osmand.core.jni.PointI
import net.osmand.core.jni.QVectorPointI
import net.osmand.core.jni.SWIGTYPE_p_void
import net.osmand.core.jni.SwigUtilities
import net.osmand.core.jni.TimingFunction
import net.osmand.core.jni.Utilities
import net.osmand.core.jni.VectorLine
import net.osmand.core.jni.VectorLineBuilder
import net.osmand.core.jni.VectorLinesCollection
import net.osmand.plus.OsmandApplication
import net.osmand.plus.profiles.LocationIcon
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.views.layers.geometry.GeometryWayDrawer
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.NativeUtilities

/**
 * My location and the route ahead, drawn by the renderer of a [SecondaryMap].
 * The map layers of the app are bound to the renderer of the main map and can't draw here.
 */
class SecondaryMapOverlays(
	private val app: OsmandApplication,
	private val view: MapRendererView,
	private val density: Float
) {

	private val markers = MapMarkersCollection()
	private val lines = VectorLinesCollection()
	private var myLocationMarker: MapMarker? = null
	private var myLocationIconKey: SWIGTYPE_p_void? = null
	private var routeLine: VectorLine? = null
	private var route: RouteCalculationResult? = null
	private var routeStartIndex = -1
	private var settings: SecondaryMap.Settings? = null
	private var profileKey: List<Any>? = null
	private var lastLocation: Location? = null
	private var lastLocation31: PointI? = null
	private var brokenModelName: String? = null
	private val handler = Handler(Looper.getMainLooper())

	init {
		view.addSymbolsProvider(lines)
		view.addSymbolsProvider(markers)
	}

	fun updateSettings(settings: SecondaryMap.Settings) {
		val oldSettings = this.settings
		this.settings = settings
		val line = routeLine
		if (line != null && oldSettings != null) {
			if (oldSettings.routeColor != settings.routeColor) {
				line.setFillColor(NativeUtilities.createFColorARGB(settings.routeColor))
			}
			if (oldSettings.routeWidthDp != settings.routeWidthDp) {
				line.setLineWidth(getRouteLineWidth(settings))
			}
		}
	}

	/**
	 * Moves my location to [location31], gliding there over [animationSeconds] or jumping when it is 0.
	 */
	fun updateMyLocation(location: Location, location31: PointI, animationSeconds: Float) {
		lastLocation = location
		lastLocation31 = location31
		updateRoute()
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

	fun release() {
		view.removeSymbolsProvider(markers)
		view.removeSymbolsProvider(lines)
		markers.removeAllMarkers()
		lines.removeAllLines()
		myLocationMarker = null
		routeLine = null
		route = null
		profileKey = null
	}

	/**
	 * Shows the route from the current position on, so the passed part disappears behind the car.
	 */
	private fun updateRoute() {
		val settings = settings ?: return
		val routingHelper = app.routingHelper
		val route = routingHelper.route
		val locations = route.immutableAllLocations
		val startIndex = route.currentRoute
		if (!routingHelper.isRouteCalculated || startIndex < 0 || locations.size - startIndex < 2) {
			routeLine?.setIsHidden(true)
			this.route = null
			routeStartIndex = -1
			return
		}
		if (route === this.route && startIndex == routeStartIndex) {
			return
		}
		this.route = route
		routeStartIndex = startIndex
		val points = QVectorPointI()
		for (i in startIndex until locations.size) {
			val location = locations[i]
			points.add(NativeUtilities.getPoint31FromLatLon(location.latitude, location.longitude))
		}
		val line = routeLine ?: createRouteLine(points, settings)
		line.setPoints(points)
		line.setIsHidden(false)
	}

	private fun createRouteLine(points: QVectorPointI, settings: SecondaryMap.Settings): VectorLine {
		val line = VectorLineBuilder()
			.setBaseOrder(app.osmandMap.mapLayers.routeLayer.baseOrder)
			.setLineId(ROUTE_LINE_ID)
			.setLineWidth(getRouteLineWidth(settings))
			.setFillColor(NativeUtilities.createFColorARGB(settings.routeColor))
			.setPoints(points)
			.buildAndAddToCollection(lines)
		routeLine = line
		return line
	}

	/**
	 * Vector lines are drawn at the scale the main map's geometry ways use.
	 */
	private fun getRouteLineWidth(settings: SecondaryMap.Settings): Double {
		return (settings.routeWidthDp * density * GeometryWayDrawer.VECTOR_LINE_SCALE_COEF).toDouble()
	}

	/**
	 * What my location is drawn from: a change of any of these redraws it.
	 */
	private fun getProfileKey(): List<Any> {
		val appMode = app.settings.applicationMode
		return listOf(appMode, appMode.navigationIcon, appMode.getProfileColor(settings?.nightMode ?: false))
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
		val profileColor = appMode.getProfileColor(settings?.nightMode ?: false)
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
			builder.setModel3DMaxSizeInPixels((MODEL_3D_MAX_SIZE_DP * density).toInt())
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
		val location = lastLocation
		val location31 = lastLocation31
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
		val scale = density / app.resources.displayMetrics.density
		val width = (drawable.intrinsicWidth * scale).toInt().coerceAtLeast(1)
		val height = (drawable.intrinsicHeight * scale).toInt().coerceAtLeast(1)
		val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
		AndroidUtils.drawScaledLayerDrawable(Canvas(bitmap), drawable, width / 2, height / 2, scale)
		return bitmap
	}

	companion object {
		private const val MY_LOCATION_MARKER_ID = 1
		private const val ROUTE_LINE_ID = 1
		private const val MODEL_3D_MAX_SIZE_DP = 6f
	}
}