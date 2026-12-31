package net.osmand.test.junit

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.Location
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.settings.enums.DrivingRegion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * With the automatic driving region, units follow the device location, not the last calculated
 * route (#27464).
 */
@RunWith(AndroidJUnit4::class)
class AutomaticDrivingRegionTest {

	private val instrumentation = InstrumentationRegistry.getInstrumentation()
	private val app = instrumentation.targetContext.applicationContext as OsmandApplication
	private val settings = app.settings

	private val bratislava = LatLon(48.148, 17.107)
	private val newYork = LatLon(40.713, -74.006)

	private var savedAutomatic = true
	private lateinit var savedRegion: DrivingRegion
	private var savedStartPoint: LatLon? = null

	@Before
	fun setUp() {
		await("app initialization") { !app.isApplicationInitializing }
		savedAutomatic = settings.DRIVING_REGION_AUTOMATIC.get()
		savedRegion = settings.DRIVING_REGION.get()
		savedStartPoint = settings.lastStartPoint
		settings.DRIVING_REGION_AUTOMATIC.set(true)
		instrumentation.runOnMainSync { app.mapViewTrackingUtilities.resetDrivingRegionUpdate() }
	}

	@After
	fun tearDown() {
		instrumentation.runOnMainSync {
			app.routingHelper.clearCurrentRoute(null, ArrayList())
		}
		settings.DRIVING_REGION_AUTOMATIC.set(savedAutomatic)
		settings.DRIVING_REGION.set(savedRegion)
		settings.setLastStartPoint(savedStartPoint)
	}

	@Test
	fun regionFollowsDeviceLocation() {
		moveTo(bratislava)
		awaitRegion(DrivingRegion.EUROPE_ASIA)
		moveTo(newYork)
		awaitRegion(DrivingRegion.US)
		moveTo(bratislava)
		awaitRegion(DrivingRegion.EUROPE_ASIA)
	}

	@Test
	fun routeStartingElsewhereKeepsRegionOfDevice() {
		moveTo(bratislava)
		awaitRegion(DrivingRegion.EUROPE_ASIA)

		val destination = LatLon(40.730, -73.990)
		instrumentation.runOnMainSync {
			app.routingHelper.setFinalAndCurrentLocation(destination, ArrayList(), location(newYork))
		}

		// the detection point is stored synchronously when a detection is started
		assertEquals(bratislava, settings.lastStartPoint)
		assertEquals(DrivingRegion.EUROPE_ASIA, settings.DRIVING_REGION.get())
	}

	private fun moveTo(point: LatLon) {
		instrumentation.runOnMainSync { app.mapViewTrackingUtilities.updateLocation(location(point)) }
	}

	private fun location(point: LatLon) = Location("test", point.latitude, point.longitude)

	private fun awaitRegion(region: DrivingRegion) {
		await("driving region $region") { settings.DRIVING_REGION.get() == region }
	}

	private fun await(what: String, condition: () -> Boolean) {
		val deadline = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(1)
		while (!condition()) {
			check(System.currentTimeMillis() < deadline) { "Timed out waiting for $what" }
			Thread.sleep(100)
		}
	}
}
