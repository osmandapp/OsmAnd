package net.osmand.plus.auto

import android.annotation.SuppressLint
import android.graphics.Rect
import androidx.car.app.SurfaceContainer
import androidx.car.app.testing.TestCarContext
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.plus.OsmandApplication
import net.osmand.plus.helpers.MapDisplayPositionManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SuppressLint("RestrictedApi")
class SurfaceRendererTest {

	private val card = Rect(792, 84, 1178, 392)

	@Test
	fun detachWithoutSurfaceDestroyedRestoresPhonePosition() {
		withCarMap { renderer, position ->
			renderer.setMapView(null)
			assertFalse(position.hasCustomMapRatio())

			renderer.mSurfaceCallback.onVisibleAreaChanged(card)
			assertFalse(position.hasCustomMapRatio())
		}
	}

	@Test
	fun detachPreservesNewerPhonePosition() {
		withCarMap { renderer, position ->
			position.setCustomMapRatio(0.5f, 0.6f)
			renderer.setMapView(null)
			assertTrue(position.hasCustomMapRatio())
		}
	}

	private fun withCarMap(check: (SurfaceRenderer, MapDisplayPositionManager) -> Unit) {
		val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication
		CarTestUtils.waitForAppInitialization(app)
		CarTestUtils.onMain {
			val position = app.mapViewTrackingUtilities.mapDisplayPositionManager
			assumeTrue(app.carNavigationSession == null && !position.hasCustomMapRatio())
			val context = TestCarContext.createCarContext(app)
			val renderer = SurfaceRenderer(context, context.lifecycleOwner.lifecycle)
			// Only the car geometry is needed. Leave the phone's GL renderer alone.
			renderer.mSurfaceCallback.onSurfaceAvailable(SurfaceContainer(null, 1190, 480, 160))
			try {
				renderer.setMapView(app.osmandMap.mapView)
				renderer.mSurfaceCallback.onVisibleAreaChanged(card)
				assertTrue(position.hasCustomMapRatio())
				check(renderer, position)
			} finally {
				renderer.setMapView(null)
				position.restoreMapRatio()
			}
		}
	}
}
