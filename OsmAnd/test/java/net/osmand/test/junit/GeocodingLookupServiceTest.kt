package net.osmand.test.junit

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.Location
import net.osmand.plus.GeocodingLookupService.RoadsLookup.ADDRESS
import net.osmand.plus.OsmandApplication
import net.osmand.plus.auto.CarTestUtils.waitForAppInitialization
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class GeocodingLookupServiceTest {

	@Test
	fun independentPoiLookupDoesNotCancelAnAddressRequest() {
		assertEquals(emptyList<Int>(), cancelledRequests(true, false))
	}

	@Test
	fun replacingAnAddressRequestLeavesIndependentLookupAlone() {
		assertEquals(listOf(0), cancelledRequests(true, false, true))
	}

	private fun cancelledRequests(vararg cancelPrevious: Boolean): List<Int> {
		val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication
		waitForAppInitialization(app)
		val service = app.geocodingLookupService
		val location = Location("", 51.51484, -0.19566394)
		val cancelled = mutableListOf<Int>()
		val done = CountDownLatch(cancelPrevious.size)

		// Queue the whole sequence on the lookup thread before it can start the first request.
		service.findRoads(location, ADDRESS, false, null) {
			cancelPrevious.forEachIndexed { index, replace ->
				service.findRoads(location, ADDRESS, replace, null) { roads ->
					if (roads == null) cancelled.add(index)
					done.countDown()
				}
			}
		}
		assertTrue("Missing road lookup callback", done.await(30, TimeUnit.SECONDS))
		return cancelled
	}
}
