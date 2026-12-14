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
import androidx.core.content.ContextCompat
import net.osmand.PlatformUtil
import net.osmand.plus.R
import net.osmand.plus.OsmandApplication
import net.osmand.plus.settings.backend.OsmandSettings
import net.osmand.plus.settings.enums.MapPosition
import net.osmand.plus.views.secondarymap.SecondaryMap
import net.osmand.plus.views.secondarymap.SecondaryMapSettings
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Shows a [SecondaryMap] on the instrument cluster surface, with the cluster's own tilt and position of my location.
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
	private var map: SecondaryMap? = null

	private val drawFrame = Runnable {
		framePending.set(false)
		drawFrame()
	}

	private val surfaceCallback = object : SurfaceCallback {
		override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
			releaseMap()
			this@ClusterRenderer.surfaceContainer = surfaceContainer
			surface = surfaceContainer.surface
			createMap(surfaceContainer)
		}

		override fun onVisibleAreaChanged(visibleArea: Rect) {
			map?.setVisibleArea(visibleArea)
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
		val map = SecondaryMap.create(app, container.width, container.height, density, ::getMapSettings, ::requestFrame)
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
		this.map = map
	}

	private fun releaseMap() {
		val map = map ?: return
		this.map = null
		handler.removeCallbacks(drawFrame)
		framePending.set(false)
		map.release()
	}

	/**
	 * Users can't change the cluster map yet:
	 * - day or night: as the car says;
	 * - my location: at the bottom, as the cluster map always turns with the heading, or in the center when
	 *   [OsmandSettings.CLUSTER_POSITION_PLACEMENT_ON_MAP] says so (it follows the main map until it is set);
	 * - tilt: [OsmandSettings.CLUSTER_MAP_ELEVATION], the tilt of the Android Auto map until it is set;
	 * - route color and width: those of the main map, from the route appearance of the profile.
	 */
	private fun getMapSettings(): SecondaryMapSettings {
		val settings = app.settings
		val center = settings.CLUSTER_POSITION_PLACEMENT_ON_MAP.get() == OsmandSettings.POSITION_PLACEMENT_CENTER
		val routeLayer = app.osmandMap.mapLayers.routeLayer
		val routeColor = routeLayer.routeLineColor
		return SecondaryMapSettings(
			nightMode = carContext.isDarkMode,
			myLocationRatioY = (if (center) MapPosition.CENTER else MapPosition.BOTTOM).ratioY,
			elevationAngle = settings.CLUSTER_MAP_ELEVATION.get(),
			routeColor = if (routeColor != 0) routeColor else ContextCompat.getColor(app, R.color.nav_track),
			routeWidthDp = routeLayer.routeLineWidthDp
		)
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
	}

	companion object {
		private val LOG = PlatformUtil.getLog(ClusterRenderer::class.java)
	}
}
