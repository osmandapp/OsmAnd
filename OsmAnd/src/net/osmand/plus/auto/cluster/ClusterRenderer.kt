package net.osmand.plus.auto.cluster

import android.graphics.Color
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Surface
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.HostException
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.StateChangedListener
import net.osmand.data.ValueHolder
import net.osmand.plus.OsmAndLocationProvider.OsmAndLocationListener
import net.osmand.plus.OsmandApplication
import net.osmand.plus.profiles.ProfileIconColors
import net.osmand.plus.routing.IRouteInformationListener
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.OsmandSettings
import net.osmand.plus.settings.enums.MapPosition
import net.osmand.plus.views.secondarymap.SecondaryMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Shows a [SecondaryMap] on the instrument cluster surface.
 */
class ClusterRenderer(
	private val carContext: CarContext,
	lifecycle: Lifecycle
) : DefaultLifecycleObserver {

	private val app = carContext.applicationContext as OsmandApplication
	private val handler = Handler(Looper.getMainLooper())
	private val framePending = AtomicBoolean()

	private var surface: Surface? = null
	private var surfaceContainer: SurfaceContainer? = null
	private var visibleArea: Rect? = null
	private var map: SecondaryMap? = null
	private var firstFrameDrawn = false

	private val drawFrame = Runnable {
		framePending.set(false)
		drawFrame()
	}

	// The provider reports null when the GPS signal is lost: keep the last position then
	private val locationListener = OsmAndLocationListener { location: Location? ->
		if (location != null) {
			handler.post { follow(location) }
		}
	}

	// Preferences keep weak references to their listeners, so these live in fields
	private val appModeListener = StateChangedListener<ApplicationMode> { onProfileChanged() }
	private val navigationIconListener = StateChangedListener<String> { onProfileChanged() }
	private val iconColorListener = StateChangedListener<ProfileIconColors> { onProfileChanged() }
	private val customIconColorListener = StateChangedListener<String> { onProfileChanged() }
	private val positionPlacementListener = StateChangedListener<Int> { handler.post { followLastLocation() } }
	private val elevationListener = StateChangedListener<Float> { handler.post { updateElevationAngle() } }
	private val aaElevationListener = StateChangedListener<Float> { elevation ->
		handler.post { onMainMapTilted(elevation) }
	}

	private val routeListener = object : IRouteInformationListener {
		override fun newRouteIsCalculated(newRoute: Boolean, showToast: ValueHolder<Boolean>?) {
			handler.post { map?.updateRoute() }
		}

		override fun routeWasCancelled() {
			handler.post { map?.updateRoute() }
		}

		override fun routeWasFinished() {
			handler.post { map?.updateRoute() }
		}
	}

	private val surfaceCallback = object : SurfaceCallback {
		override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
			releaseMap()
			this@ClusterRenderer.surfaceContainer = surfaceContainer
			surface = surfaceContainer.surface
			createMap(surfaceContainer)
		}

		override fun onVisibleAreaChanged(visibleArea: Rect) {
			this@ClusterRenderer.visibleArea = visibleArea
			followLastLocation()
		}

		override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
			map?.scaleBy(scaleFactor)
		}

		override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
			releaseMap()
			surface = null
			this@ClusterRenderer.surfaceContainer = null
		}
	}

	init {
		lifecycle.addObserver(this)
	}

	override fun onCreate(owner: LifecycleOwner) {
		try {
			carContext.getCarService(AppManager::class.java).setSurfaceCallback(surfaceCallback)
		} catch (e: SecurityException) {
			LOG.error("Cluster surface is not available", e)
		} catch (e: HostException) {
			LOG.error("Cluster surface is not available", e)
		}
	}

	override fun onDestroy(owner: LifecycleOwner) {
		releaseMap()
	}

	private fun createMap(container: SurfaceContainer) {
		val density = container.dpi.toFloat() / DisplayMetrics.DENSITY_DEFAULT
		val map = SecondaryMap.create(app, container.width, container.height, density)
		if (map == null) {
			if (app.appInitializer.isAppInitializing) {
				app.appInitializer.addOnFinishListener {
					if (surfaceContainer === container && this.map == null) {
						createMap(container)
					}
				}
			}
			return
		}
		firstFrameDrawn = false
		map.setNightMode(carContext.isDarkMode)
		map.setFrameListener { requestFrame() }
		map.updateRoute()
		this.map = map
		app.locationProvider.addLocationListener(locationListener)
		app.routingHelper.addListener(routeListener)
		addSettingsListeners()
		followLastLocation()
	}

	private fun releaseMap() {
		val map = map ?: return
		this.map = null
		app.locationProvider.removeLocationListener(locationListener)
		app.routingHelper.removeListener(routeListener)
		removeSettingsListeners()
		handler.removeCallbacks(drawFrame)
		framePending.set(false)
		map.release()
	}

	private fun addSettingsListeners() {
		val settings = app.settings
		settings.APPLICATION_MODE.addListener(appModeListener)
		settings.NAVIGATION_ICON.addListener(navigationIconListener)
		settings.ICON_COLOR.addListener(iconColorListener)
		settings.CUSTOM_ICON_COLOR.addListener(customIconColorListener)
		settings.POSITION_PLACEMENT_ON_MAP.addListener(positionPlacementListener)
		settings.CLUSTER_POSITION_PLACEMENT_ON_MAP.addListener(positionPlacementListener)
		settings.LAST_KNOWN_AA_MAP_ELEVATION.addListener(aaElevationListener)
		settings.CLUSTER_MAP_ELEVATION.addListener(elevationListener)
	}

	private fun removeSettingsListeners() {
		val settings = app.settings
		settings.APPLICATION_MODE.removeListener(appModeListener)
		settings.NAVIGATION_ICON.removeListener(navigationIconListener)
		settings.ICON_COLOR.removeListener(iconColorListener)
		settings.CUSTOM_ICON_COLOR.removeListener(customIconColorListener)
		settings.POSITION_PLACEMENT_ON_MAP.removeListener(positionPlacementListener)
		settings.CLUSTER_POSITION_PLACEMENT_ON_MAP.removeListener(positionPlacementListener)
		settings.LAST_KNOWN_AA_MAP_ELEVATION.removeListener(aaElevationListener)
		settings.CLUSTER_MAP_ELEVATION.removeListener(elevationListener)
	}

	private fun updateElevationAngle() {
		map?.setElevationAngle(getClusterElevation(), true)
	}

	/**
	 * The main map stores the tilt it is animating to, before its own angle gets there.
	 */
	private fun onMainMapTilted(elevation: Float) {
		if (!hasOwnElevation()) {
			map?.setElevationAngle(elevation, true)
		}
	}

	/**
	 * The cluster's own tilt once it is set, the current tilt of the main car map until then.
	 */
	private fun getClusterElevation(): Float {
		return if (hasOwnElevation()) {
			app.settings.CLUSTER_MAP_ELEVATION.get()
		} else {
			app.osmandMap.mapView.elevationAngle
		}
	}

	private fun hasOwnElevation(): Boolean {
		return app.settings.CLUSTER_MAP_ELEVATION.isSetForMode(app.settings.applicationMode)
	}

	private fun onProfileChanged() {
		handler.post {
			map?.updateProfile()
			map?.updateRoute()
			followLastLocation()
		}
	}

	private fun followLastLocation() {
		val location = app.locationProvider.lastKnownLocation
		if (location != null) {
			follow(location)
		} else {
			val mapView = app.osmandMap.mapView
			map?.showPosition(mapView.latitude, mapView.longitude, getMapArea(), getMyLocationRatioY())
		}
	}

	private fun follow(location: Location) {
		val map = map ?: return
		map.setNightMode(carContext.isDarkMode)
		map.follow(location, getMapArea(), getMyLocationRatioY())
	}

	/**
	 * The cluster map always turns with the heading, so the automatic placement keeps my location at the bottom.
	 */
	private fun getMyLocationRatioY(): Float {
		val placement = app.settings.CLUSTER_POSITION_PLACEMENT_ON_MAP.get()
		val position = if (placement == OsmandSettings.POSITION_PLACEMENT_CENTER) MapPosition.CENTER else MapPosition.BOTTOM
		return position.ratioY
	}

	private fun getMapArea(): Rect {
		val area = visibleArea
		if (area != null && !area.isEmpty) {
			return area
		}
		val container = surfaceContainer
		return if (container != null) Rect(0, 0, container.width, container.height) else Rect()
	}

	/**
	 * Called on the renderer's thread for every frame; frames that come faster than they are drawn are skipped.
	 */
	private fun requestFrame() {
		if (framePending.compareAndSet(false, true)) {
			handler.post(drawFrame)
		}
	}

	private fun drawFrame() {
		val surface = surface?.takeIf { it.isValid } ?: return
		val bitmap = map?.bitmap ?: return
		val canvas = try {
			surface.lockHardwareCanvas()
		} catch (e: RuntimeException) {
			// The host may still hold the surface for a process that died, e.g. after a reinstall
			LOG.error("Cluster surface can't be drawn", e)
			return
		}
		try {
			canvas.drawColor(Color.BLACK)
			canvas.drawBitmap(bitmap, 0f, 0f, null)
		} finally {
			surface.unlockCanvasAndPost(canvas)
		}
		if (!firstFrameDrawn) {
			// Placing my location and the tilt needs the renderer to have drawn once
			firstFrameDrawn = true
			map?.setElevationAngle(getClusterElevation(), false)
			followLastLocation()
		}
	}

	companion object {
		private val LOG = PlatformUtil.getLog(ClusterRenderer::class.java)
	}
}
