package net.osmand.aidl

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import net.osmand.aidlapi.maplayer.AMapLayer
import net.osmand.aidlapi.mapwidget.AMapWidget
import net.osmand.plus.activities.MapActivity
import net.osmand.test.common.AndroidTest
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Map layers and widgets that a connected app adds or removes through AIDL must reach the open map.
 * MapActivity's AIDL receivers are not exported, and since Android 14 a broadcast sent without a
 * package does not reach them; on Android 13 and lower this test passes either way.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class ConnectedAppMapBroadcastsTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	@After
	fun removeTestObjects() {
		app.aidlApi.removeMapLayer(PACK, ID)
		app.aidlApi.removeMapWidget(PACK, ID)
	}

	@Test
	fun layerIsAddedToAndRemovedFromMap() {
		val connectedApp = app.aidlApi.getOrCreateConnectedApp(PACK)

		assertTrue(app.aidlApi.addMapLayer(PACK, AidlMapLayerWrapper(AMapLayer(ID, "Test layer", 5.5f, null))))
		assertTrue("The layer did not reach the map", waitFor { connectedApp.mapLayers.containsKey(ID) })

		assertTrue(app.aidlApi.removeMapLayer(PACK, ID))
		assertTrue("The layer stayed on the map", waitFor { !connectedApp.mapLayers.containsKey(ID) })
	}

	@Test
	fun widgetIsAddedToAndRemovedFromMap() {
		val connectedApp = app.aidlApi.getOrCreateConnectedApp(PACK)
		val widget = AMapWidget(ID, "ic_action_speed", "Test widget", "widget_speed_day",
			"widget_speed_night", "10", "km/h", 50, null)

		assertTrue(app.aidlApi.addMapWidget(PACK, AidlMapWidgetWrapper(widget)))
		assertTrue("The widget did not reach the map", waitFor { connectedApp.widgetControls.containsKey(ID) })

		assertTrue(app.aidlApi.removeMapWidget(PACK, ID))
		assertTrue("The widget stayed on the map", waitFor { !connectedApp.widgetControls.containsKey(ID) })
	}

	/**
	 * On Android 11 and lower Back finishes the map, and opening the app at once creates the next MapActivity
	 * before the old one gets onDestroy. The old one must unregister its own receivers, not the new one's, and
	 * leave the new one as the map AIDL works with. The map is replaced twice, so that the receivers of the second
	 * map, which the first one's onDestroy took away, have to be unregistered too, and then the last map is closed:
	 * a receiver left registered keeps its destroyed activity until the process dies.
	 */
	@Test
	fun replacedMapActivityUnregistersItsReceivers() {
		val instrumentation = InstrumentationRegistry.getInstrumentation()
		val maps = CopyOnWriteArrayList<WeakReference<MapActivity>>()
		val events = CopyOnWriteArrayList<String>()
		val callback = ActivityLifecycleCallback { activity, stage ->
			if (activity is MapActivity && (stage == Stage.CREATED || stage == Stage.DESTROYED)) {
				if (stage == Stage.CREATED) {
					maps += WeakReference(activity)
				}
				events += "$stage ${maps.indexOfFirst { it.get() === activity }}"
			}
		}
		var launched = 1
		scenarioRule.scenario.onActivity { maps += WeakReference(it) }
		ActivityLifecycleMonitorRegistry.getInstance().addLifecycleCallback(callback)
		try {
			for (old in 0..1) {
				launched++
				instrumentation.runOnMainSync {
					maps[old].get()?.let {
						it.finish()
						it.startActivity(Intent(it, MapActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
					}
				}
				assertTrue("Map $old was not destroyed: $events",
					waitFor(REPLACE_TIMEOUT_MS) { "DESTROYED $old" in events })
				assertTrue("Map ${old + 1} must be created before map $old is destroyed: $events",
					events.indexOf("CREATED ${old + 1}") in 0 until events.indexOf("DESTROYED $old"))
			}

			val failures = mutableListOf<String>()
			var mapKept = false
			var updateAllowed = false
			instrumentation.runOnMainSync {
				val listener = app.aidlApi.getAMapPointUpdateListener()
				mapKept = listener != null && listener === maps[2].get()
				updateAllowed = app.aidlApi.isUpdateAllowed
			}
			if (!mapKept) {
				failures += "AIDL lost the open map"
			}
			if (!updateAllowed) {
				failures += "AIDL updates are off while the map is open"
			}
			val registrations = refreshMapRegistrations()
			if (registrations != 1) {
				failures += "$registrations maps receive $AIDL_REFRESH_MAP"
			}
			instrumentation.runOnMainSync { maps[2].get()?.finish() }
			if (!waitFor(REPLACE_TIMEOUT_MS) { "DESTROYED 2" in events }) {
				failures += "the last map was not destroyed"
			} else {
				val left = refreshMapRegistrations()
				if (left != 0) {
					failures += "$left maps receive $AIDL_REFRESH_MAP after the last one was closed"
				}
			}
			assertTrue(failures.joinToString(), failures.isEmpty())
		} finally {
			// a map still on its way must not stay open for the next test
			waitFor(REPLACE_TIMEOUT_MS) { maps.size >= launched }
			instrumentation.runOnMainSync { maps.forEach { it.get()?.finish() } }
			ActivityLifecycleMonitorRegistry.getInstance().removeLifecycleCallback(callback)
		}
	}

	// the receivers of this process that the system has for one of MapActivity's AIDL actions
	private fun refreshMapRegistrations(): Int {
		val output = InstrumentationRegistry.getInstrumentation().uiAutomation
			.executeShellCommand("dumpsys activity broadcasts ${app.packageName}")
		// a list starts with "* ReceiverList{<hash> <pid> <process>/<uid>/<user> ...}"
		val pid = " ${Process.myPid()} "
		var mine = false
		return ParcelFileDescriptor.AutoCloseInputStream(output).bufferedReader().useLines { lines ->
			lines.count { line ->
				if (line.trimStart().startsWith("* ReceiverList{")) {
					mine = line.contains(pid)
				}
				mine && line.contains("Action: \"$AIDL_REFRESH_MAP\"")
			}
		}
	}

	// the broadcast is delivered asynchronously to MapActivity's receiver on the main thread
	private fun waitFor(timeoutMs: Long = TIMEOUT_MS, condition: () -> Boolean): Boolean {
		val deadline = System.currentTimeMillis() + timeoutMs
		while (!condition()) {
			if (System.currentTimeMillis() > deadline) {
				return false
			}
			Thread.sleep(50)
		}
		return true
	}

	companion object {
		private const val PACK = "net.osmand.test.connected_app"
		private const val ID = "connected_app_map_broadcasts_test"
		private const val TIMEOUT_MS = 5000L
		private const val REPLACE_TIMEOUT_MS = 30000L
		private const val AIDL_REFRESH_MAP = "aidl_refresh_map"
	}
}
