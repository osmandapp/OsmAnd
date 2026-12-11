package net.osmand.plus.auto

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import androidx.car.app.HandshakeInfo
import androidx.car.app.SurfaceContainer
import androidx.car.app.testing.SessionController
import androidx.car.app.testing.TestCarContext
import androidx.car.app.versioning.CarAppApiLevels
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.Location
import net.osmand.core.jni.PointI
import net.osmand.plus.OsmandApplication
import net.osmand.plus.Version
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.views.corenative.NativeCoreContext
import net.osmand.util.MapUtils
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * #26589: in 3D the road straight ahead must leave the position arrow vertically in every car layout, also when
 * the arrow is far off the screen center (secondary card). Drives the visible area of [SurfaceRenderer] the way
 * the car host does.
 *
 * #27260: a new surface of another size must resize the map, not keep the first surface's size.
 *
 * Writes PNGs and a summary to files/car_perspective/ of the external storage.
 */
@RunWith(AndroidJUnit4::class)
@SuppressLint("RestrictedApi")
class CarPerspectiveCenterTest {

	companion object {
		private const val TAG = "CarPerspective"
		private const val W = 1280
		private const val H = 500
		private const val DPI = 160
		private const val TILT = 45f
		private const val ZOOM = 16
		private const val LAT = 43.9360
		private const val LON = 12.4470
		private const val SETTLE_MS = 6000L
		private const val CUSTOM_LOCATION_MS = 300_000L
		private const val PIXEL_DIFF_THRESHOLD = 40
		private const val MAX_ANGLE_DEG = 0.5
		// labels are placed per visible area, so a few percent of the pixels differ even with the same projection
		private const val MAX_SHIFTED_DIFF = 0.03
	}

	private lateinit var app: OsmandApplication
	private lateinit var carContext: TestCarContext
	private lateinit var session: NavigationSession
	private lateinit var controller: SessionController
	private var imageReader: ImageReader? = null
	// closed only after the frame thread stops: closing a reader while it copies a frame crashes the process
	private val readers = mutableListOf<ImageReader>()
	private val readerThread = HandlerThread("CarPerspectiveFrames").also { it.start() }
	@Volatile
	private var lastFrame: Bitmap? = null

	private val mode = ApplicationMode.CAR
	private var savedMode: ApplicationMode? = null
	private var savedTilt = 0f
	private var savedOpenGl = false
	private var savedOpenGlFallback = false
	private val outDir: File by lazy {
		File(app.getExternalFilesDir(null), "car_perspective").also {
			it.deleteRecursively()
			it.mkdirs()
		}
	}

	@Before
	fun setup() {
		app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication
		CarTestUtils.waitForAppInitialization(app)
		assumeTrue("Car navigation session must not be active", app.carNavigationSession == null)

		val settings = app.settings
		savedMode = settings.applicationMode
		savedOpenGl = settings.isOpenGlRendererEnabled()
		savedOpenGlFallback = settings.OPENGL_RENDER_AUTO_DISABLED.get()
		val openGlExists = Version::class.java.getDeclaredField("openGlExists")
		openGlExists.isAccessible = true
		openGlExists.set(null, true)
		NativeCoreContext.init(app)

		CarTestUtils.onMain {
			settings.setOpenGlRendererEnabled(true)
			settings.setApplicationMode(mode, false)
			val location = Location("test", LAT, LON)
			location.accuracy = 5f
			location.time = System.currentTimeMillis()
			app.locationProvider.setCustomLocation(location, CUSTOM_LOCATION_MS)

			carContext = TestCarContext.createCarContext(app)
			carContext.updateHandshakeInfo(HandshakeInfo(CarTestUtils.TEST_HOST_PACKAGE, CarAppApiLevels.LEVEL_5))
			session = NavigationSession()
			controller = SessionController(session, carContext, Intent())
			controller.moveToState(Lifecycle.State.RESUMED)
			carContext.lifecycleOwner.registry.currentState = Lifecycle.State.RESUMED

			val callback = session.navigationCarSurface.mSurfaceCallback
			callback.onSurfaceAvailable(SurfaceContainer(newReader(W, H).surface, W, H, DPI))
			callback.onVisibleAreaChanged(Rect(0, 0, W, H))
			callback.onStableAreaChanged(Rect(0, 0, W, H))
			session.setMapView(app.osmandMap.mapView)

			savedTilt = settings.getLastKnownMapElevation(mode)
			settings.setLastKnownMapElevation(mode, TILT)
			val mapView = app.osmandMap.mapView
			mapView.setElevationAngle(TILT)
			mapView.setRotate(0f, true)
			mapView.setIntZoom(ZOOM)
			app.mapViewTrackingUtilities.backToLocationImpl()
		}
		assumeTrue("Needs the OpenGL renderer of the car map", CarTestUtils.onMain {
			session.navigationCarSurface.hasOffscreenRenderer()
		})
	}

	@After
	fun tearDown() {
		val instrumentation = InstrumentationRegistry.getInstrumentation()
		if (::controller.isInitialized) {
			instrumentation.runOnMainSync {
				session.stopCarNavigation()
				app.settings.setLastKnownMapElevation(mode, savedTilt)
				controller.moveToState(Lifecycle.State.DESTROYED)
			}
		}
		readerThread.quitSafely()
		readerThread.join()
		readers.forEach { it.close() }
		instrumentation.runOnMainSync {
			app.settings.setOpenGlRendererEnabled(savedOpenGl || savedOpenGlFallback)
			app.settings.OPENGL_RENDER_AUTO_DISABLED.set(savedOpenGlFallback)
			savedMode?.let { app.settings.setApplicationMode(it, false) }
			app.locationProvider.setCustomLocation(null, 0)
		}
	}

	/** A car surface backed by an ImageReader; its frames land in [lastFrame]. Replaces the previous reader. */
	private fun newReader(width: Int, height: Int): ImageReader {
		val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
		reader.setOnImageAvailableListener({ source ->
			source.acquireLatestImage()?.use { image ->
				val plane = image.planes[0]
				val full = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, image.height, Bitmap.Config.ARGB_8888)
				full.copyPixelsFromBuffer(plane.buffer)
				lastFrame = Bitmap.createBitmap(full, 0, 0, width, height)
			}
		}, Handler(readerThread.looper))
		imageReader = reader
		readers.add(reader)
		return reader
	}

	private class Shot(val name: String, val area: Rect, val angle: Double, val arrowX: Int, val frame: Bitmap)

	@Test
	fun roadAheadLeavesArrowVertically() {
		val full = shoot("full", Rect(0, 0, W, H))
		val split = shoot("split_main", Rect(0, 0, 800, H))
		// secondary card: arrow at 0.84 W, beyond the 0.75 W the 1.5x surface can reach
		val card = shoot("card", Rect(870, 0, W, H))
		val cardLeft = shoot("card_left", Rect(0, 0, 410, H))
		val shots = listOf(full, split, card, cardLeft)

		// card arrow is s px right of the full-screen arrow: the card frame must be the full frame moved by s
		val s = card.arrowX - full.arrowX
		val diff = overlapDiff(full.frame, card.frame, s)
		val sLeft = cardLeft.arrowX - full.arrowX
		val diffLeft = overlapDiff(full.frame, cardLeft.frame, sLeft)

		val summary = StringBuilder()
		for (shot in shots) {
			summary.append("%-11s area=%-22s arrowX=%4d (%.3f W) road angle=%6.2f deg\n".format(
				shot.name, shot.area.toShortString(), shot.arrowX, shot.arrowX / W.toDouble(), shot.angle))
		}
		summary.append("card vs full moved by %d px: %.2f%% pixels differ\n".format(s, diff * 100))
		summary.append("card_left vs full moved by %d px: %.2f%% pixels differ\n".format(sLeft, diffLeft * 100))
		Log.i(TAG, "\n" + summary)
		File(outDir, "summary.txt").writeText(summary.toString())

		for (shot in shots) {
			assertTrue("${shot.name}: road leaves the arrow at ${shot.angle} deg", Math.abs(shot.angle) < MAX_ANGLE_DEG)
			val expectedX = shot.area.centerX()
			assertTrue("${shot.name}: arrow at ${shot.arrowX}, expected $expectedX", Math.abs(shot.arrowX - expectedX) <= 2)
		}
		assertTrue("card differs from the shifted full frame by $diff", diff < MAX_SHIFTED_DIFF)
		assertTrue("left card differs from the shifted full frame by $diffLeft", diffLeft < MAX_SHIFTED_DIFF)
	}

	@Test
	fun newSurfaceOfAnotherSizeResizesMap() {
		// larger than the first surface, as when a host opens the map card full screen
		val width = 1600
		val height = 700
		val renderer = CarTestUtils.onMain {
			val surface = session.navigationCarSurface
			val callback = surface.mSurfaceCallback
			val old = imageReader!!
			callback.onSurfaceDestroyed(SurfaceContainer(old.surface, W, H, DPI))
			lastFrame = null
			callback.onSurfaceAvailable(SurfaceContainer(newReader(width, height).surface, width, height, DPI))
			callback.onVisibleAreaChanged(Rect(0, 0, width, height))
			app.osmandMap.mapView.mapRenderer!!
		}
		Thread.sleep(SETTLE_MS)
		CarTestUtils.onMain { app.osmandMap.mapView.refreshMap() }
		Thread.sleep(1000)
		assertEquals(width, CarTestUtils.onMain { renderer.getWindowWidth() })
		assertEquals(height, CarTestUtils.onMain { renderer.getWindowHeight() })
		val frame = lastFrame
		assertNotNull("no frame on the new surface", frame)
		val resizeDir = File(app.getExternalFilesDir(null), "car_resize").also { it.mkdirs() }
		File(resizeDir, "resized.png").outputStream().use { frame!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
		// SurfaceRenderer clears the surface with light gray: a renderer of the old size leaves the part of the new
		// surface beyond the old W x H in that color
		val beyondOld = grayShare(frame!!, Rect(W, 0, width, height)) to grayShare(frame, Rect(0, H, width, height))
		assertTrue("map does not cover the new surface: background share $beyondOld",
			beyondOld.first < 0.5 && beyondOld.second < 0.5)
	}

	private fun shoot(name: String, area: Rect): Shot {
		CarTestUtils.onMain {
			session.navigationCarSurface.mSurfaceCallback.onVisibleAreaChanged(area)
			app.mapViewTrackingUtilities.backToLocationImpl()
			app.osmandMap.mapView.setLatLon(LAT, LON)
		}
		Thread.sleep(SETTLE_MS)
		CarTestUtils.onMain { app.osmandMap.mapView.refreshMap() }
		Thread.sleep(1000)
		val geometry = CarTestUtils.onMain { roadGeometry() }
		val frame = lastFrame!!.copy(Bitmap.Config.ARGB_8888, false)
		File(outDir, "$name.png").outputStream().use { frame.compress(Bitmap.CompressFormat.PNG, 100, it) }
		return Shot(name, area, geometry.first, geometry.second, frame)
	}

	/**
	 * Angle between the vertical and the line from the location to a point 300 m north of it (map is north up),
	 * in the renderer's own screen coordinates, plus the arrow x on the car screen.
	 */
	private fun roadGeometry(): Pair<Double, Int> {
		val renderer = app.osmandMap.mapView.mapRenderer!!
		val here = PointI(MapUtils.get31TileNumberX(LON), MapUtils.get31TileNumberY(LAT))
		val north = PointI(MapUtils.get31TileNumberX(LON), MapUtils.get31TileNumberY(LAT + 0.0027))
		val p0 = PointI()
		val p1 = PointI()
		val ok0 = renderer.getScreenPointFromLocation(here, p0, false)
		val ok1 = renderer.getScreenPointFromLocation(north, p1, false)
		assertTrue("location is off the renderer", ok0 && ok1)
		assertEquals(W, renderer.getWindowWidth())
		val angle = Math.toDegrees(Math.atan2((p1.x - p0.x).toDouble(), (p0.y - p1.y).toDouble()))
		return Pair(angle, p0.x)
	}

	private fun grayShare(frame: Bitmap, area: Rect): Double {
		var gray = 0
		var total = 0
		for (y in area.top until area.bottom step 4) {
			for (x in area.left until area.right step 4) {
				if (frame.getPixel(x, y) == android.graphics.Color.LTGRAY) {
					gray++
				}
				total++
			}
		}
		return gray.toDouble() / total
	}

	/** Share of differing pixels between a[x] and b[x + s] over the common columns, map part only (y < 90% H). */
	private fun overlapDiff(a: Bitmap, b: Bitmap, s: Int): Double {
		var differ = 0L
		var total = 0L
		val x0 = maxOf(0, -s)
		val x1 = minOf(W, W - s)
		for (y in 0 until (H * 9 / 10) step 2) {
			for (x in x0 until x1 step 2) {
				val ca = a.getPixel(x, y)
				val cb = b.getPixel(x + s, y)
				val d = maxOf(
					Math.abs((ca shr 16 and 0xff) - (cb shr 16 and 0xff)),
					Math.abs((ca shr 8 and 0xff) - (cb shr 8 and 0xff)),
					Math.abs((ca and 0xff) - (cb and 0xff)))
				if (d > PIXEL_DIFF_THRESHOLD) {
					differ++
				}
				total++
			}
		}
		return if (total == 0L) 0.0 else differ.toDouble() / total
	}
}
