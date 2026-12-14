package net.osmand.plus.auto.cluster

import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Surface
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.HostException
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import net.osmand.PlatformUtil
import net.osmand.plus.R
import net.osmand.plus.OsmandApplication
import net.osmand.plus.settings.enums.MapPosition
import net.osmand.plus.views.secondarymap.SecondaryMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The Android Auto session of the instrument cluster: shows a [SecondaryMap] on its surface.
 */
class ClusterSession : Session(), DefaultLifecycleObserver {

	private val app: OsmandApplication
		get() = carContext.applicationContext as OsmandApplication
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
			this@ClusterSession.surfaceContainer = surfaceContainer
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
			this@ClusterSession.surfaceContainer = null
		}
	}

	init {
		lifecycle.addObserver(this)
	}

	override fun onCreateScreen(intent: Intent): Screen {
		try {
			carContext.getCarService(AppManager::class.java).setSurfaceCallback(surfaceCallback)
		} catch (e: SecurityException) {
			LOG.error("Cluster surface is not available", e)
		} catch (e: HostException) {
			LOG.error("Cluster surface is not available", e)
		}
		return ClusterScreen(carContext)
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
	 * - my location: at the bottom, as the cluster map always turns with the heading;
	 * - tilt: that of the main map;
	 * - route color and width: those of the main map, from the route appearance of the profile.
	 */
	private fun getMapSettings(): SecondaryMap.Settings {
		val mapView = app.osmandMap.mapView
		val routeLayer = app.osmandMap.mapLayers.routeLayer
		val routeColor = routeLayer.routeLineColor
		return SecondaryMap.Settings(
			nightMode = carContext.isDarkMode,
			myLocationRatioY = MapPosition.BOTTOM.ratioY,
			elevationAngle = mapView.elevationAngle,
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

	/**
	 * The cluster accepts only a NavigationTemplate and ignores its actions,
	 * but the template can't be built without an action strip.
	 */
	private class ClusterScreen(carContext: CarContext) : Screen(carContext) {

		override fun onGetTemplate(): Template {
			val action = Action.Builder()
				.setTitle(carContext.getString(R.string.app_name))
				.build()
			return NavigationTemplate.Builder()
				.setActionStrip(ActionStrip.Builder().addAction(action).build())
				.build()
		}
	}

	companion object {
		private val LOG = PlatformUtil.getLog(ClusterSession::class.java)
	}
}
