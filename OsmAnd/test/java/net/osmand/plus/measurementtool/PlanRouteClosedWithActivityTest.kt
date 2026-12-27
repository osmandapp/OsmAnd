package net.osmand.plus.measurementtool

import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.test.common.AndroidTest
import net.osmand.test.common.EspressoUtils.waitForView
import net.osmand.test.common.OsmAndDialogInteractions.skipAppStartDialogs
import org.hamcrest.Matchers.allOf
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Plan a route keeps its mode in the map layer, which outlives MapActivity. When the activity was
 * destroyed with Plan a route open and not restored, the next map screen kept the widgets and the
 * route button hidden, as if Plan a route were still open.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class PlanRouteClosedWithActivityTest : AndroidTest() {

	private var followTheRouteBefore = false

	@Before
	override fun setup() {
		super.setup()
		followTheRouteBefore = settings.FOLLOW_THE_ROUTE.get()
		settings.FOLLOW_THE_ROUTE.set(false)
		val routingHelper = app.routingHelper
		if (routingHelper.isFollowingMode || routingHelper.isRoutePlanningMode
			|| routingHelper.isRouteCalculated || routingHelper.isRouteBeingCalculated
		) {
			app.stopNavigation()
		}
	}

	@After
	override fun cleanUp() {
		settings.FOLLOW_THE_ROUTE.set(followTheRouteBefore)
		super.cleanUp()
	}

	@Test
	fun nextMapShowsRouteButton() {
		val measurementLayer = app.osmandMap.mapLayers.measurementToolLayer
		ActivityScenario.launch(MapActivity::class.java).use { scenario ->
			scenario.onActivity { activity ->
				MeasurementToolFragment.showInstance(activity.supportFragmentManager)
				activity.supportFragmentManager.executePendingTransactions()
				assertTrue(
					"Plan a route did not enter measurement mode",
					measurementLayer.isInMeasurementMode
				)
			}
		}
		assertFalse(
			"Plan a route stayed in measurement mode after MapActivity was destroyed",
			measurementLayer.isInMeasurementMode
		)
		ActivityScenario.launch(MapActivity::class.java).use {
			skipAppStartDialogs(app)
			waitForView(allOf(withId(R.id.map_route_info_button), isDisplayed()))
		}
	}
}
