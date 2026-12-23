package net.osmand.test.junit

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.plus.OsmandApplication
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * The background map update check asks the server for the index list (`/get_indexes`) at most once
 * every two days. Its interval was a constant in seconds compared with milliseconds, so every user
 * asked about every three minutes.
 */
@RunWith(AndroidJUnit4::class)
class MapUpdatesCheckIntervalTest {

	private val instrumentation = InstrumentationRegistry.getInstrumentation()
	private val app = instrumentation.targetContext.applicationContext as OsmandApplication
	private val lastChecked = app.settings.LAST_CHECKED_UPDATES
	private var savedLastChecked = 0L

	@Before
	fun setUp() {
		assumeTrue("offline: the update check never runs", app.settings.isInternetConnectionAvailable(true))
		savedLastChecked = lastChecked.get()
		awaitNoDownloadTask()
		// the first call after the app version changed opens What's New instead of the check
		lastChecked.set(System.currentTimeMillis())
		instrumentation.runOnMainSync { app.appInitializer.checkAppVersionChanged() }
	}

	@After
	fun tearDown() {
		awaitNoDownloadTask()
		lastChecked.set(savedLastChecked)
	}

	@Test
	fun indexListIsReloadedOnlyAfterTwoDays() {
		assertFalse("reload 10 minutes after the last check", reloadStartedAfterCheck(TimeUnit.MINUTES.toMillis(10)))
		assertTrue("no reload 3 days after the last check", reloadStartedAfterCheck(TimeUnit.DAYS.toMillis(3)))
	}

	private fun reloadStartedAfterCheck(ago: Long): Boolean {
		lastChecked.set(System.currentTimeMillis() - ago)
		var started = false
		// the reload task registers itself in onPreExecute, on this call, so it cannot finish unseen
		instrumentation.runOnMainSync {
			app.appInitializer.checkAppVersionChanged()
			started = app.downloadThread.currentRunningTask?.javaClass?.simpleName == "ReloadIndexesTask"
		}
		return started
	}

	private fun awaitNoDownloadTask() {
		val deadline = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(3)
		while (app.downloadThread.currentRunningTask != null && System.currentTimeMillis() < deadline) {
			Thread.sleep(200)
		}
	}
}
