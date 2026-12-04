package net.osmand.plus.measurementtool

import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import net.osmand.plus.activities.MapActivity
import net.osmand.shared.gpx.primitives.WptPt
import net.osmand.test.common.AndroidTest
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Plan a route keeps its points only in memory. After the process was killed in the background,
 * it comes back empty while the "Change route type after" sheet of a selected point is restored
 * too: the sheet built its texts from position -1 and threw an `IndexOutOfBoundsException` in
 * `getDescription()`. It must close instead, as the selected point menu does.
 *
 * The points are removed before the activity is recreated, so the sheet is restored over an empty
 * route, as after process death.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class RouteBetweenPointsRestoreTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	@Test
	fun restoredWithoutPointsCloses() {
		scenarioRule.scenario.onActivity { activity ->
			val manager = activity.supportFragmentManager
			MeasurementToolFragment.showInstance(manager)
			manager.executePendingTransactions()
			val planRoute = manager.findFragmentByTag(MeasurementToolFragment.TAG) as MeasurementToolFragment

			val editingCtx = app.measurementEditingContext
			editingCtx.addPoint(WptPt(50.4500, 30.5200))
			editingCtx.addPoint(WptPt(50.4510, 30.5220))
			editingCtx.addPoint(WptPt(50.4520, 30.5240))
			editingCtx.setSelectedPointPosition(0)
			planRoute.onChangeRouteTypeAfter()
			manager.executePendingTransactions()
			assertNotNull("The route type sheet is not shown", findSheet(activity))

			editingCtx.clearSegments()
			editingCtx.setSelectedPointPosition(-1)
		}
		scenarioRule.scenario.recreate()
		scenarioRule.scenario.onActivity { activity ->
			activity.supportFragmentManager.executePendingTransactions()
			assertNull("The route type sheet was restored without a selected point", findSheet(activity))
			assertNotNull("Plan a route is closed", activity.supportFragmentManager.findFragmentByTag(MeasurementToolFragment.TAG))
		}
	}

	private fun findSheet(activity: MapActivity): RouteBetweenPointsBottomSheetDialogFragment? =
		activity.supportFragmentManager.findFragmentByTag(RouteBetweenPointsBottomSheetDialogFragment.TAG)
				as? RouteBetweenPointsBottomSheetDialogFragment
}
