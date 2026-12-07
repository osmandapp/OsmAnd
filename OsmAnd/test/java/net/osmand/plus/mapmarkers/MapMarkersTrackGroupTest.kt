package net.osmand.plus.mapmarkers

import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.IndexConstants
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapmarkers.SyncGroupTask.OnGroupSyncedListener
import net.osmand.plus.shared.SharedUtil
import net.osmand.plus.track.GpxSelectionParams
import net.osmand.plus.track.SelectTrackTabsFragment
import net.osmand.shared.gpx.GpxDataItem
import net.osmand.shared.gpx.GpxFile
import net.osmand.shared.gpx.GpxUtilities
import net.osmand.shared.gpx.TrackItem
import net.osmand.shared.gpx.primitives.WptPt
import net.osmand.test.common.AndroidTest
import net.osmand.test.common.CustomMatchers.first
import net.osmand.test.common.EspressoUtils.onDialogView
import net.osmand.test.common.EspressoUtils.waitForView
import net.osmand.test.common.OsmAndDialogInteractions.clickViewWithText
import net.osmand.test.common.OsmAndDialogInteractions.skipAppStartDialogs
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.anyOf
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Markers groups of tracks in the root of the tracks folder: the folder path used to crash in
 * MapMarkersHelper.getMarkerGroupId.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class MapMarkersTrackGroupTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	private val instrumentation = InstrumentationRegistry.getInstrumentation()
	private val runningSyncs = AtomicInteger()
	private val syncListener = object : OnGroupSyncedListener {
		override fun onSyncStarted() {
			runningSyncs.incrementAndGet()
		}

		override fun onSyncDone() {
			runningSyncs.decrementAndGet()
		}
	}
	private var trackGpx: GpxFile? = null

	/**
	 * Map markers - Groups - Add group - Track waypoints - a track with waypoints in two categories - Add:
	 * the track is shown on the map and becomes a markers group. The dialog used to get the track's folder.
	 */
	@Test
	fun addTrackWithWaypointCategories() {
		skipAppStartDialogs(app)
		val tracksDir = app.getAppPath(IndexConstants.GPX_INDEX_DIR)
		val track = File(tracksDir, "map_markers_track_group_test_${System.currentTimeMillis()}.gpx")
		val gpx = GpxFile(null as String?)
		gpx.path = track.absolutePath
		gpx.addPoint(waypoint(50.45, 30.52, "Food"))
		gpx.addPoint(waypoint(50.46, 30.53, "Sights"))
		assertNull(GpxUtilities.writeGpxFile(SharedUtil.kFile(track), gpx))
		trackGpx = gpx
		val trackItem = TrackItem(SharedUtil.kFile(track))
		trackItem.dataItem = GpxDataItem(SharedUtil.kFile(track)).apply { setAnalysis(gpx.getAnalysis(0)) }
		instrumentation.runOnMainSync { app.mapMarkersHelper.addSyncListener(syncListener) }

		scenarioRule.scenario.onActivity { MapMarkersDialogFragment.showInstance(it) }
		onDialogView(withId(R.id.action_groups)).perform(click()) // the dialog window may not have focus yet
		val addGroup = anyOf(withId(R.id.add_group_fab), withId(R.id.import_button))
		waitForView(first(allOf(addGroup, isDisplayed()))).perform(click())
		clickViewWithText(R.string.shared_string_gpx_waypoints)
		instrumentation.waitForIdleSync()
		scenarioRule.scenario.onActivity {
			val trackPicker = it.supportFragmentManager.findFragmentByTag(SelectTrackTabsFragment.TAG)
			(trackPicker as SelectTrackTabsFragment).onTrackItemsSelected(setOf(trackItem), true) // a tap on the track
		}
		waitForView(first(allOf(withText(R.string.shared_string_select_all), isDisplayed()))) // the file is loaded
		clickViewWithText(R.string.shared_string_add)

		assertNotNull("The track is not on the map", app.selectedGpxHelper.getSelectedFileByPath(track.absolutePath))
		assertNotNull("The track is not a markers group", app.mapMarkersHelper.getMarkersGroup(gpx))
	}

	/**
	 * Configure map - Tracks - Recently visible - Apply, with the tracks folder that the dialog above saved
	 * as a shown track: it is loaded and shown the way SelectGpxTask does it.
	 */
	@Test
	fun showSavedTracksFolder() {
		val folder = SharedUtil.loadGpxFile(app.getAppPath(IndexConstants.GPX_INDEX_DIR))

		app.selectedGpxHelper.selectGpxFile(folder, GpxSelectionParams.getDefaultSelectionParams())

		assertNull("The tracks folder is a markers group", app.mapMarkersHelper.getMarkersGroup(folder))
	}

	private fun waypoint(lat: Double, lon: Double, category: String): WptPt {
		return WptPt(lat, lon).apply {
			name = category
			this.category = category
		}
	}

	@After
	fun removeShownTracks() {
		val selectionHelper = app.selectedGpxHelper
		val markersHelper = app.mapMarkersHelper
		val paths = listOfNotNull(trackGpx?.path, app.getAppPath(IndexConstants.GPX_INDEX_DIR).absolutePath)
		instrumentation.runOnMainSync {
			for (path in paths) {
				selectionHelper.getSelectedFileByPath(path)?.let {
					selectionHelper.selectGpxFile(it.gpxFile, GpxSelectionParams.newInstance().hideFromMap().saveSelection())
				}
			}
		}
		trackGpx?.let { gpx ->
			File(gpx.path).delete()
			// The group of a deleted track goes with its markers at its next sync, after the ones Add started
			markersHelper.getMarkersGroup(gpx)?.let { markersHelper.runSynchronization(it) }
			instrumentation.waitForIdleSync()
			val end = System.currentTimeMillis() + 10_000
			while ((runningSyncs.get() > 0 || markersHelper.getMarkersGroup(gpx) != null) && System.currentTimeMillis() < end) {
				Thread.sleep(100)
			}
			assertTrue("Markers sync did not finish", runningSyncs.get() <= 0)
			assertNull("The markers group of the deleted track stays", markersHelper.getMarkersGroup(gpx))
		}
		instrumentation.runOnMainSync { markersHelper.removeSyncListener(syncListener) }
	}
}
