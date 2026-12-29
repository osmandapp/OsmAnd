package net.osmand.test.ui.map

import android.os.Looper
import android.os.SystemClock
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.render.MapRenderRepositories
import net.osmand.test.common.AndroidTest
import net.osmand.test.common.OsmAndDialogInteractions.skipAppStartDialogs
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.concurrent.thread

/**
 * A rotation with OpenGL does not wait for a raster render: the recreated activity calls
 * OsmandMapTileView.setView() before it attaches its OpenGL renderer, and the raster cache clear
 * there waited for the MapRenderRepositories lock that a running loadMap() holds (since #25853).
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class MapRecreateWithOpenGlTest : AndroidTest() {

	companion object {
		private const val RECREATE_TIMEOUT_MS = 30_000L
	}

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	@Before
	fun requireOpenGl() {
		skipAppStartDialogs(app)
		assertTrue("The test needs the OpenGL renderer", app.useOpenGlRenderer())
	}

	@Test
	fun recreationDoesNotWaitForRasterRender() {
		lateinit var oldActivity: MapActivity
		scenarioRule.scenario.onActivity { oldActivity = it }
		val recreated = CountDownLatch(1)
		val callback = ActivityLifecycleCallback { activity, stage ->
			if (activity is MapActivity && activity !== oldActivity && stage == Stage.RESUMED) {
				recreated.countDown()
			}
		}
		val renderer = app.resourceManager.renderer
		val locked = CountDownLatch(1)
		val unlock = CountDownLatch(1)
		// Holds the lock as a raster loadMap() started just before the rotation does
		val loader = thread(name = "loadMap") {
			synchronized(renderer) {
				locked.countDown()
				unlock.await()
			}
		}
		val main = Looper.getMainLooper().thread
		ActivityLifecycleMonitorRegistry.getInstance().addLifecycleCallback(callback)
		try {
			assertTrue("The loader did not take the lock", locked.await(5, SECONDS))
			scenarioRule.scenario.onActivity { it.recreate() }
			val deadline = SystemClock.uptimeMillis() + RECREATE_TIMEOUT_MS
			while (!recreated.await(20, MILLISECONDS)) {
				val waitingIn = main.stackTrace.firstOrNull { it.className == MapRenderRepositories::class.java.name }
				if (main.state == Thread.State.BLOCKED && waitingIn != null) {
					fail("The main thread waits for the raster render in $waitingIn")
				}
				assertTrue("MapActivity was not recreated", SystemClock.uptimeMillis() < deadline)
			}
		} finally {
			unlock.countDown()
			loader.join()
			ActivityLifecycleMonitorRegistry.getInstance().removeLifecycleCallback(callback)
		}
	}
}
