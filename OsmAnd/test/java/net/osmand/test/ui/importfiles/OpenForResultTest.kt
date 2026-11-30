package net.osmand.test.ui.importfiles

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.plugins.development.LogcatActivity
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.FileUtils
import net.osmand.test.common.AndroidTest
import net.osmand.test.common.AssetUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@LargeTest
@RunWith(AndroidJUnit4::class)
class OpenForResultTest : AndroidTest() {

	private val instrumentation = InstrumentationRegistry.getInstrumentation()

	@Test
	fun fileOpenedForResultShowsMapInItsOwnTask() {
		openFromOtherTask(gpxFileIntent())
	}

	@Test
	fun linkOpenedForResultShowsMapInItsOwnTask() {
		openFromOtherTask(Intent(Intent.ACTION_VIEW, Uri.parse(MAP_LINK)).setPackage(app.packageName))
	}

	@Test
	fun fileOpenedForResultThroughChooserShowsMapInItsOwnTask() {
		openFromOtherTask(gpxFileIntent()) { caller, intent ->
			// Like the system chooser, an activity started for result passes the result on to the app it opens
			val monitor = instrumentation.addMonitor(LogcatActivity::class.java.name, null, false)
			startForResult(caller, Intent(app, LogcatActivity::class.java))
			val chooser = instrumentation.waitForMonitorWithTimeout(monitor, TIMEOUT_MS)
			instrumentation.removeMonitor(monitor)
			instrumentation.runOnMainSync { chooser.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_FORWARD_RESULT)) }
		}
	}

	@Test
	fun fileOpenedForResultInOsmAndsTaskWithoutMapShowsMap() {
		// OsmAnd's task holds another screen and no map, and a file picker in it opens a file with OsmAnd for result
		val caller = instrumentation.startActivitySync(Intent(app, LogcatActivity::class.java)
			.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
		try {
			startForResult(caller, gpxFileIntent())
			assertEquals("Map opened in another task", caller.taskId, waitForResumedMapActivity().taskId)
		} finally {
			instrumentation.runOnMainSync { caller.finishAndRemoveTask() }
		}
	}

	@Test
	fun apiMapOpenedForResultStaysWithItsCallerWhenRecreated() {
		// osmand.api answers through setResult(), so its map stays in the caller's task, also after a rotation
		val caller = startCallerInOtherTask()
		try {
			startForResult(caller, Intent(Intent.ACTION_VIEW, Uri.parse(API_SHOW_LOCATION)).setPackage(app.packageName))
			val apiMap = waitForResumedMapActivity()
			assertEquals(caller.taskId, apiMap.taskId)

			instrumentation.runOnMainSync { apiMap.recreate() }
			assertEquals(caller.taskId, waitForResumedMapActivity { it !== apiMap }.taskId)
		} finally {
			instrumentation.runOnMainSync { caller.finishAndRemoveTask() }
		}
	}

	private fun openFromOtherTask(intent: Intent, open: (caller: Activity, intent: Intent) -> Unit = ::startForResult) {
		// The map in OsmAnd's own task, as after a start from the launcher
		app.startActivity(Intent(app, MapActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
		val mapTaskId = waitForResumedMapActivity().taskId

		val caller = startCallerInOtherTask()
		try {
			assertNotEquals(mapTaskId, caller.taskId)
			open(caller, intent)
			assertEquals("Map opened in the caller's task", mapTaskId, waitForResumedMapActivity().taskId)
		} finally {
			instrumentation.runOnMainSync { caller.finishAndRemoveTask() }
		}
	}

	// An activity in another task stands in for a file manager or a messenger
	private fun startCallerInOtherTask(): Activity = instrumentation.startActivitySync(
		Intent(app, LogcatActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK))

	private fun gpxFileIntent(): Intent {
		val file = File(FileUtils.getTempDir(app), GPX_NAME)
		AssetUtils.copyAssetToFile(testContext, GPX_NAME, file)
		return Intent(Intent.ACTION_VIEW)
			.setDataAndType(AndroidUtils.getUriForFile(app, file), "application/gpx+xml")
			.setPackage(app.packageName)
	}

	private fun startForResult(caller: Activity, intent: Intent) {
		instrumentation.runOnMainSync { caller.startActivityForResult(intent, 1) }
	}

	private fun waitForResumedMapActivity(accept: (MapActivity) -> Boolean = { true }): MapActivity {
		val deadline = SystemClock.uptimeMillis() + TIMEOUT_MS
		while (SystemClock.uptimeMillis() < deadline) {
			var mapActivity: MapActivity? = null
			instrumentation.runOnMainSync {
				mapActivity = ActivityLifecycleMonitorRegistry.getInstance()
					.getActivitiesInStage(Stage.RESUMED).filterIsInstance<MapActivity>().firstOrNull(accept)
			}
			mapActivity?.let { return it }
			SystemClock.sleep(100)
		}
		throw AssertionError("Map was not shown")
	}

	companion object {
		private const val MAP_LINK = "https://osmand.net/map?pin=52.3702,4.8952#15/52.3702/4.8952"
		private const val API_SHOW_LOCATION = "osmand.api://show_location?lat=52.3702&lon=4.8952"
		private const val GPX_NAME = "gpx_recalc_test.gpx"
		private const val TIMEOUT_MS = 10_000L
	}
}
