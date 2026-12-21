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
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import net.osmand.PlatformUtil
import net.osmand.plus.R
import net.osmand.plus.OsmandApplication
import net.osmand.plus.views.corenative.SecondaryMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The Android Auto session of the instrument cluster: shows a [SecondaryMap] with [ClusterMapOverlays] on its surface,
 * or a [ClusterCanvasMap] when maps are drawn without OpenGL.
 */
class ClusterSession : Session(), DefaultLifecycleObserver {

	private val app: OsmandApplication
		get() = carContext.applicationContext as OsmandApplication
	private val handler = Handler(Looper.getMainLooper())
	private val framePending = AtomicBoolean()

	private var surface: Surface? = null
	private var surfaceContainer: SurfaceContainer? = null
	private var map: SecondaryMap? = null
	private var canvasMap: ClusterCanvasMap? = null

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
			canvasMap?.setVisibleArea(visibleArea)
		}

		override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
			map?.scaleBy(scaleFactor)
			canvasMap?.scaleBy(scaleFactor)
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
		val density = container.dpi.toFloat() / DisplayMetrics.DENSITY_DEFAULT * ClusterMapOverlays.MAP_SCALE
		val map = SecondaryMap.create(app, container.width, container.height, density,
			::ClusterMapOverlays, ::requestFrame)
		if (map != null) {
			this.map = map
		} else if (app.appInitializer.isAppInitializing) {
			// The OpenGL core and the map files are not ready yet
			app.appInitializer.addOnFinishListener {
				if (surfaceContainer === container && this.map == null && canvasMap == null) {
					createMap(container)
				}
			}
		} else {
			canvasMap = ClusterCanvasMap(app, container.width, container.height, density, ::requestFrame)
		}
	}

	private fun releaseMap() {
		handler.removeCallbacks(drawFrame)
		framePending.set(false)
		map?.release()
		map = null
		canvasMap?.release()
		canvasMap = null
	}

	/**
	 * Called on the renderer's thread for every frame of the OpenGL map, on the main thread for the canvas map;
	 * frames that come faster than they are drawn are skipped.
	 */
	private fun requestFrame() {
		if (framePending.compareAndSet(false, true)) {
			handler.post(drawFrame)
		}
	}

	private fun drawFrame() {
		val surface = surface?.takeIf { it.isValid } ?: return
		val bitmap = map?.bitmap
		val canvasMap = canvasMap
		if (bitmap == null && canvasMap == null) {
			return
		}
		// A hardware canvas aborts the process when the host takes the surface away, this one throws
		val canvas = try {
			surface.lockCanvas(null)
		} catch (e: RuntimeException) {
			// The host may still hold the surface for a process that died, e.g. after a crash or a reinstall.
			// It stays broken, so the map stops drawing until the host gives a new one
			LOG.error("Cluster surface can't be drawn", e)
			releaseMap()
			this.surface = null
			return
		}
		try {
			canvas.drawColor(Color.BLACK)
			if (bitmap != null) {
				canvas.drawBitmap(bitmap, 0f, 0f, null)
			} else {
				canvasMap?.draw(canvas)
			}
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
