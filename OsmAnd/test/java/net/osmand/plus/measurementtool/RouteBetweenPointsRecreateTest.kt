package net.osmand.plus.measurementtool

import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import net.osmand.plus.activities.MapActivity
import net.osmand.shared.gpx.primitives.WptPt
import net.osmand.test.common.AndroidTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Plan a route: the "Change route type after" sheet of a selected point must survive a rotation.
 * The sheet being destroyed for the recreation cleared the selected point, so the restored sheet
 * built its texts from position -1 and threw an `IndexOutOfBoundsException` in `getDescription()`.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class RouteBetweenPointsRecreateTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	@Test
	fun changeRouteTypeAfterSurvivesRecreate() {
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
		}
		scenarioRule.scenario.recreate()
		scenarioRule.scenario.onActivity { activity ->
			assertNotNull("The route type sheet is not restored", findSheet(activity))
			assertEquals("The selected point is lost", 0, app.measurementEditingContext.selectedPointPosition)
		}
	}

	private fun findSheet(activity: MapActivity): RouteBetweenPointsBottomSheetDialogFragment? =
		activity.supportFragmentManager.findFragmentByTag(RouteBetweenPointsBottomSheetDialogFragment.TAG)
				as? RouteBetweenPointsBottomSheetDialogFragment
}
