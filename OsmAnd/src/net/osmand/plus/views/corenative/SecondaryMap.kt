package net.osmand.plus.views.corenative

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import net.osmand.Location
import net.osmand.core.android.AtlasMapRendererView
import net.osmand.core.android.MapRendererContext
import net.osmand.core.android.MapRendererView
import net.osmand.core.jni.ZoomLevel
import net.osmand.plus.OsmAndLocationProvider.OsmAndLocationListener
import net.osmand.plus.OsmandApplication
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A map with a renderer of its own for another screen, such as the car's instrument cluster or a watch.
 * It reads the map files of the main map and gets the style and map settings with it, and draws offscreen:
 * the screen takes the frames from [bitmap] when [onFrameReady] says one is there. What it shows and how
 * its camera follows my location is up to the [SecondaryMapOverlays] of the screen.
 */
class SecondaryMap private constructor(
	val app: OsmandApplication,
	private val rendererContext: MapRendererContext,
	private val view: AtlasMapRendererView,
	val width: Int,
	val height: Int,
	val density: Float,
	createOverlays: (SecondaryMap) -> SecondaryMapOverlays,
	private val onFrameReady: () -> Unit
) {

	private val handler = Handler(Looper.getMainLooper())
	private val firstFrameDrawn = AtomicBoolean()
	private var nightMode: Boolean? = null
	private var released = false
	private val overlays = createOverlays(this)

	private val renderAnimationFrame = object : Runnable {
		override fun run() {
			view.requestRender()
			if (!view.isMapAnimationFinished || !view.isMapMarkersAnimationFinished) {
				handler.postDelayed(this, 1000L / overlays.maxFrameRate)
			}
		}
	}

	// The provider reports null when the GPS signal is lost: the map keeps the last position then
	private val locationListener = OsmAndLocationListener { location: Location? ->
		if (location != null) {
			handler.post { if (!released) overlays.update(location) }
		}
	}

	private val frameListener = object : MapRendererView.MapRendererViewListener {
		override fun onUpdateFrame(mapRenderer: MapRendererView) {}

		override fun onFrameReady(mapRenderer: MapRendererView) {
			if (firstFrameDrawn.compareAndSet(false, true)) {
				// The renderer drops the screen position and the tilt set before its first frame
				handler.post { if (!released) update() }
			}
			onFrameReady()
		}
	}

	val renderer: MapRendererView
		get() = view

	val bitmap: Bitmap?
		get() = view.bitmap

	val isFirstFrameDrawn: Boolean
		get() = firstFrameDrawn.get()

	val isNightMode: Boolean
		get() = nightMode ?: false

	/**
	 * The part of the screen not covered by the host.
	 */
	var visibleArea = Rect(0, 0, width, height)
		private set

	private fun start() {
		view.setMaximumFrameRate(overlays.maxFrameRate)
		view.addListener(frameListener)
		app.locationProvider.addLocationListener(locationListener)
		update()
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

	fun setVisibleArea(visibleArea: Rect) {
		this.visibleArea = if (visibleArea.isEmpty) Rect(0, 0, width, height) else Rect(visibleArea)
		update()
	}

	fun refreshWidgets() {
		overlays.refreshWidgets()
	}

	fun drawWidgets(canvas: Canvas) {
		overlays.drawWidgets(canvas, visibleArea)
	}

	fun scaleBy(scaleFactor: Float) {
		overlays.onScale(scaleFactor)
	}

	fun setNightMode(nightMode: Boolean) {
		if (this.nightMode != nightMode) {
			this.nightMode = nightMode
			rendererContext.setNightMode(nightMode)
		}
	}

	/**
	 * Draws frames while the camera or the markers animate: an offscreen renderer draws only when asked.
	 */
	fun renderAnimationFrames() {
		handler.removeCallbacks(renderAnimationFrame)
		handler.post(renderAnimationFrame)
	}

	private fun update() {
		overlays.update(app.locationProvider.lastKnownLocation)
	}

	companion object {
		/**
		 * Creates the map at the size and density of its screen with the overlays of that screen,
		 * or returns null while the OpenGL core is not up. [onFrameReady] is called on the renderer's thread.
		 */
		fun create(app: OsmandApplication, width: Int, height: Int, density: Float,
		           createOverlays: (SecondaryMap) -> SecondaryMapOverlays, onFrameReady: () -> Unit): SecondaryMap? {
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
			rendererContext.setMapRendererView(view)
			return SecondaryMap(app, rendererContext, view, width, height, density, createOverlays, onFrameReady)
				.also { it.start() }
		}
	}
}
