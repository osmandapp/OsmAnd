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
import net.osmand.core.jni.SWIGTYPE_p_void
import net.osmand.core.jni.SwigUtilities
import net.osmand.core.jni.TimingFunction
import net.osmand.core.jni.Utilities
import net.osmand.plus.OsmandApplication
import net.osmand.plus.profiles.LocationIcon
import net.osmand.plus.utils.AndroidUtils
import net.osmand.data.RotatedTileBox
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.layers.RouteRenderState
import net.osmand.plus.views.layers.geometry.RouteGeometryWay
import net.osmand.plus.views.layers.geometry.RouteGeometryWayContext

/**
 * My location and the route, drawn by the renderer of a [SecondaryMap]. The map layers of the app are bound to
 * the renderer of the main map, so my location is drawn here, and the route layer draws the route into a route
 * geometry of this renderer.
 */
class SecondaryMapOverlays(
	private val app: OsmandApplication,
	private val view: MapRendererView,
	private val density: Float
) {

	private val markers = MapMarkersCollection()
	private val routeGeometry = RouteGeometryWay(object : RouteGeometryWayContext(app, density) {
		override fun getMapRenderer(): MapRendererView = view
	})
	private val routeRenderState = RouteRenderState()
	private var myLocationMarker: MapMarker? = null
	private var myLocationIconKey: SWIGTYPE_p_void? = null
	private var settings: SecondaryMap.Settings? = null
	private var profileKey: List<Any>? = null
	private var lastLocation: Location? = null
	private var lastLocation31: PointI? = null
	private var brokenModelName: String? = null
	private val handler = Handler(Looper.getMainLooper())

	init {
		view.addSymbolsProvider(markers)
	}

	fun updateSettings(settings: SecondaryMap.Settings) {
		this.settings = settings
	}

	/**
	 * Draws the route like the main map does, for the part of the map [tileBox] covers.
	 */
	fun updateRoute(tileBox: RotatedTileBox) {
		app.osmandMap.mapLayers.routeLayer.drawRoute(routeGeometry, routeRenderState, tileBox)
	}

	/**
	 * Moves my location to [location31], gliding there over [animationSeconds] or jumping when it is 0.
	 */
	fun updateMyLocation(location: Location, location31: PointI, animationSeconds: Float) {
		lastLocation = location
		lastLocation31 = location31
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
		markers.removeAllMarkers()
		routeGeometry.clearRoute()
		routeGeometry.resetSymbolProviders()
		myLocationMarker = null
		profileKey = null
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
		private const val MODEL_3D_MAX_SIZE_DP = 6f
	}
}