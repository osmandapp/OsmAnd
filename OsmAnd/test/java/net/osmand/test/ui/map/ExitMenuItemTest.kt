package net.osmand.test.ui.map

import android.os.AsyncTask
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onData
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.BoundedMatcher
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import net.osmand.IndexConstants.GPX_FILE_EXT
import net.osmand.aidlapi.OsmAndCustomizationConstants.DRAWER_EXIT_ID
import net.osmand.plus.OsmAndTaskManager
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.plugins.monitoring.OsmandMonitoringPlugin
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.menuitems.ContextMenuItemsSettings
import net.osmand.plus.settings.backend.menuitems.DrawerMenuItemsSettings
import net.osmand.plus.shared.SharedUtil
import net.osmand.plus.widgets.ctxmenu.data.ContextMenuItem
import net.osmand.test.common.AndroidTest
import net.osmand.test.common.OsmAndDialogInteractions.skipAppStartDialogs
import org.hamcrest.Description
import org.hamcrest.Matcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@LargeTest
@RunWith(AndroidJUnit4::class)
class ExitMenuItemTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	private lateinit var recordingPlugin: OsmandMonitoringPlugin
	private lateinit var appMode: ApplicationMode
	private lateinit var existingTracks: Set<File>
	private var drawerItems: ContextMenuItemsSettings? = null
	private var recordingPluginActive = false
	private var initialMapZoom = 0
	private val processHold = CountDownLatch(1)
	private val holdExecutor: ExecutorService = Executors.newSingleThreadExecutor()
	private var setupDone = false

	@Before
	override fun setup() {
		super.setup()
		recordingPlugin = PluginsHelper.getPlugin(OsmandMonitoringPlugin::class.java)!!
		assumeTrue("A route is set", app.targetPointsHelper.pointToNavigate == null)
		assumeFalse("A trip is not saved yet", recordingPlugin.isRecordingTrack || recordingPlugin.hasDataToSave())
		recordingPluginActive = recordingPlugin.isActive
		initialMapZoom = settings.lastKnownMapZoom
		appMode = settings.applicationMode
		drawerItems = if (settings.DRAWER_ITEMS.isSetForMode(appMode)) settings.DRAWER_ITEMS.getModeValue(appMode) else null
		existingTracks = findTracks()
		OsmAndTaskManager.executeTask(HoldTask(processHold), holdExecutor)
		setupDone = true

		skipAppStartDialogs(app)
		settings.DRAWER_ITEMS.setModeValue(appMode, DrawerMenuItemsSettings(ArrayList(), arrayListOf(DRAWER_EXIT_ID)))
	}

	@After
	override fun cleanUp() {
		try {
			if (setupDone) {
				getInstrumentation().runOnMainSync { app.locationProvider.resumeAllUpdates() }
				settings.FOLLOW_THE_ROUTE.set(false)
				recordingPlugin.stopRecording(true)
				PluginsHelper.enablePluginIfNeeded(null, app, recordingPlugin, recordingPluginActive)
				settings.applicationMode = appMode
				settings.lastKnownMapZoom = initialMapZoom
				drawerItems?.let { settings.DRAWER_ITEMS.setModeValue(appMode, it) }
					?: settings.DRAWER_ITEMS.resetModeToDefault(appMode)
				(findTracks() - existingTracks).filter { POINT_NAME in it.readText() }.forEach {
					app.gpxDbHelper.remove(SharedUtil.kFile(it))
					it.delete()
				}
				scenarioRule.scenario.close()
				ActivityScenario.launch(MapActivity::class.java).use {
					SystemClock.sleep(NEXT_EXIT_CHECK_MS)
					getInstrumentation().runOnMainSync {}
				}
			}
		} finally {
			processHold.countDown()
			holdExecutor.shutdown()
			holdExecutor.awaitTermination(5, TimeUnit.SECONDS)
			super.cleanUp()
		}
	}

	@Test
	fun exitStopsNavigationAndSavesRecordedTrack() {
		getInstrumentation().runOnMainSync {
			app.locationProvider.pauseAllUpdates()
			PluginsHelper.enablePluginIfNeeded(null, app, recordingPlugin, true)
			recordingPlugin.isRecordingTrack = true
			settings.FOLLOW_THE_ROUTE.set(true)
			app.savingTrackHelper.insertPointData(52.5163, 13.3777, null, POINT_NAME, null, 0)
		}
		lateinit var map: MapActivity
		scenarioRule.scenario.onActivity { map = it }
		val expectedZoom = map.mapView.zoom
		assertNotEquals("Initial map zoom must differ from sentinel", 1, expectedZoom)
		settings.lastKnownMapZoom = 1

		openExitDialog()
		onView(withText(R.string.shared_string_cancel)).perform(click())
		assertTrue("Navigation stays on after Cancel", settings.FOLLOW_THE_ROUTE.get())
		assertTrue("Recording stays on after Cancel", recordingPlugin.isRecordingTrack)

		openExitDialog()
		onView(withId(android.R.id.button1)).perform(click())
		waitFor("The map is closed") { map.isDestroyed }
		assertEquals("Saved map zoom", expectedZoom, settings.lastKnownMapZoom)
		assertFalse("Navigation is on after Exit", settings.FOLLOW_THE_ROUTE.get())
		assertFalse("Recording is on after Exit", recordingPlugin.isRecordingTrack)

		waitFor("The recorded points are saved") { !recordingPlugin.hasDataToSave() }
		assertTrue("The point is in the saved track", (findTracks() - existingTracks).any { POINT_NAME in it.readText() })
	}

	private fun findTracks(): Set<File> {
		return app.appCustomization.tracksDir.walk().filter { it.name.endsWith(GPX_FILE_EXT) }.toSet()
	}

	private fun waitFor(what: String, condition: () -> Boolean) {
		val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS
		while (!condition()) {
			assertTrue("Timed out: $what", SystemClock.elapsedRealtime() < deadline)
			SystemClock.sleep(50)
		}
	}

	private fun openExitDialog() {
		scenarioRule.scenario.onActivity { it.openDrawer() }
		onData(exitItem()).inAdapterView(withId(R.id.menuItems)).perform(click())
		onView(withText(R.string.exit_app_running_work_warning)).check(matches(isDisplayed()))
	}

	private fun exitItem(): Matcher<Any> = object : BoundedMatcher<Any, ContextMenuItem>(ContextMenuItem::class.java) {
		override fun matchesSafely(item: ContextMenuItem): Boolean = item.id == DRAWER_EXIT_ID

		override fun describeTo(description: Description) {
			description.appendText("Exit item of the main menu")
		}
	}

	private class HoldTask(private val hold: CountDownLatch) : AsyncTask<Void, Void, Void>() {
		override fun doInBackground(vararg params: Void): Void? {
			hold.await()
			return null
		}
	}

	private companion object {
		const val POINT_NAME = "ExitMenuItemTest"
		const val TIMEOUT_MS = 30_000L
		const val NEXT_EXIT_CHECK_MS = 1_500L
	}
}
