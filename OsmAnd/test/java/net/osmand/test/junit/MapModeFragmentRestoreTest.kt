package net.osmand.test.junit

import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.configmap.ConfigureMapOptionFragment
import net.osmand.plus.configmap.MapModeController
import net.osmand.plus.configmap.MapModeFragment
import net.osmand.test.common.AndroidTest
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The "Map mode" panel of Configure map keeps its controller only in memory (`DialogManager`).
 * After process death, or with "Don't keep activities" (`onDestroy()` unregisters it), the restored
 * panel has none: it went on building its view and threw a `NullPointerException` in
 * `setupToggleButton()`. It must close instead, as the other Configure map panels do.
 *
 * The activity is recreated after the controller is removed, so the `FragmentManager` restores the
 * panel from its saved state, as it does after process death.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class MapModeFragmentRestoreTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	@Test
	fun restoredWithoutControllerCloses() {
		scenarioRule.scenario.onActivity { activity ->
			MapModeController.showDialog(activity)
			activity.supportFragmentManager.executePendingTransactions()
			assertNotNull("Map mode is not shown", findPanel(activity))
			app.dialogManager.unregister(MapModeController.PROCESS_ID)
		}
		scenarioRule.scenario.recreate()
		scenarioRule.scenario.onActivity { activity ->
			assertNull("Map mode was restored without its controller", findPanel(activity))
		}
	}

	private fun findPanel(activity: MapActivity): MapModeFragment? =
		activity.supportFragmentManager.findFragmentByTag(ConfigureMapOptionFragment.TAG) as? MapModeFragment
}
