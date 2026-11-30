package net.osmand.test.junit

import android.view.View
import androidx.fragment.app.Fragment
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.liveupdates.LiveUpdatesSettingsBottomSheet
import net.osmand.plus.liveupdates.LiveUpdatesSettingsBottomSheet.OnLiveUpdatesForLocalChange
import net.osmand.test.common.AndroidTest
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Turning live updates on in the live updates sheet of a map hands a callback to
 * `LiveUpdatesFragment.onUpdateLocalIndex()`, which passes it to `PerformLiveUpdateAsyncTask`: the
 * task runs it after its update check and server time requests. When the sheet was closed
 * meanwhile, the callback reached `getLastUpdateTimeInfo()` and threw
 * `IllegalStateException: Fragment LiveUpdatesSettingsBottomSheet{...} not attached to a context`.
 *
 * The target here keeps the callback instead of starting the network task, and the test runs it
 * after the sheet is closed.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class LiveUpdatesSettingsCallbackTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	class LiveUpdatesTarget : Fragment(), OnLiveUpdatesForLocalChange {

		var callback: Runnable? = null

		override fun onUpdateLocalIndex(fileName: String?, newValue: Boolean, callback: Runnable?): Boolean {
			this.callback = callback
			return true
		}

		override fun forceUpdateLocal(fileName: String?, userRequested: Boolean, callback: Runnable?) {
		}

		override fun runSort() {
		}

		override fun updateList() {
		}
	}

	@Test
	fun updateFinishedAfterSheetClosedIsIgnored() {
		val target = LiveUpdatesTarget()
		scenarioRule.scenario.onActivity { activity ->
			val manager = activity.supportFragmentManager
			manager.beginTransaction().add(target, "live_updates_target").commitNow()
			LiveUpdatesSettingsBottomSheet.showInstance(manager, target, "Live_updates_callback_test.obf")
			manager.executePendingTransactions()
		}
		InstrumentationRegistry.getInstrumentation().waitForIdleSync()

		scenarioRule.scenario.onActivity { activity ->
			val manager = activity.supportFragmentManager
			val sheet = manager.findFragmentByTag(LiveUpdatesSettingsBottomSheet.TAG) as LiveUpdatesSettingsBottomSheet
			var liveUpdatesSwitch: View? = sheet.requireView().findViewById(R.id.compound_button)
			while (liveUpdatesSwitch != null && !liveUpdatesSwitch.hasOnClickListeners()) {
				liveUpdatesSwitch = liveUpdatesSwitch.parent as? View
			}
			assertNotNull("No live updates switch in the sheet", liveUpdatesSwitch)
			liveUpdatesSwitch!!.performClick()
			assertNotNull("Turning live updates on passed no callback", target.callback)

			sheet.dismissNow()
			target.callback!!.run()
			manager.beginTransaction().remove(target).commitNow()
		}
	}
}
