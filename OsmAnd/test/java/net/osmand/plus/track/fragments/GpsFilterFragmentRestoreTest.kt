package net.osmand.plus.track.fragments

import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.viewpager.widget.ViewPager
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.shared.SharedUtil
import net.osmand.plus.track.GpxSelectionParams
import net.osmand.plus.track.helpers.SelectedGpxFile
import net.osmand.shared.gpx.GpxFile
import net.osmand.shared.gpx.primitives.Track
import net.osmand.shared.gpx.primitives.TrkSegment
import net.osmand.shared.gpx.primitives.WptPt
import net.osmand.test.common.AndroidTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * After process death the GPS filter gets back only the path of its track and loads the track in
 * the background, and it has no track until the load ends:
 * - saving its state again in that time (the app sent to the background right after it was
 *   reopened) threw a NullPointerException in onSaveInstanceState(); it must save the path again,
 *   so that the next restore still finds the track;
 * - a filter destroyed in that time ("Don't keep activities") must not build its views when the
 *   track arrives: requireMapActivity() threw an IllegalStateException there;
 * - Back in that time (possible after a rotation, which removes the loading dialog) threw a
 *   NullPointerException in dismiss(); it must close the filter.
 *
 * The filter is restored from the saved state of a shown one while its track is not on the map, so
 * it has to load the file, as after process death. Each case runs in one block on the main thread,
 * so the loader cannot deliver the track before the step under test.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class GpsFilterFragmentRestoreTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	private lateinit var gpxFile: GpxFile

	@Test
	fun restoredFilterSavedAndClosedWhileTrackLoads() {
		gpxFile = createTrack()
		try {
			scenarioRule.scenario.onActivity { activity ->
				val manager = activity.supportFragmentManager
				val restored = restore(manager, saveShownFilter(manager))
				assertNull("The restored filter did not have to load its track", restored.selectedGpxFile)
				val stateWhileLoading = manager.saveFragmentInstanceState(restored)
				restore(manager, stateWhileLoading)
			}
		} finally {
			// let the loaders deliver the track, to the destroyed filter as well
			Espresso.onIdle()
		}
		scenarioRule.scenario.onActivity { activity ->
			val restored = activity.supportFragmentManager.findFragmentByTag(GpsFilterFragment.TAG) as GpsFilterFragment
			assertEquals("The track path was not saved while the track loaded",
				gpxFile.path, restored.selectedGpxFile?.gpxFile?.path)
			assertNotNull("The restored filter did not show its track",
				restored.requireView().findViewById<ViewPager>(R.id.pager).adapter)
		}
	}

	@Test
	fun backClosesRestoredFilterWhileTrackLoads() {
		gpxFile = createTrack()
		try {
			scenarioRule.scenario.onActivity { activity ->
				val manager = activity.supportFragmentManager
				val restored = GpsFilterFragment()
				restored.setInitialSavedState(saveShownFilter(manager))
				manager.beginTransaction()
					.replace(R.id.fragmentContainer, restored, GpsFilterFragment.TAG)
					.addToBackStack(GpsFilterFragment.TAG)
					.commit()
				manager.executePendingTransactions()
				assertNull("The restored filter did not have to load its track", restored.selectedGpxFile)

				activity.onBackPressedDispatcher.onBackPressed()
				manager.executePendingTransactions()
				assertNull("Back did not close the filter", manager.findFragmentByTag(GpsFilterFragment.TAG))
			}
		} finally {
			Espresso.onIdle()
		}
	}

	@After
	fun tearDown() {
		if (::gpxFile.isInitialized) {
			app.selectedGpxHelper.selectGpxFile(gpxFile, GpxSelectionParams.newInstance().hideFromMap().saveSelection())
			File(gpxFile.path).delete()
		}
	}

	private fun saveShownFilter(manager: FragmentManager): Fragment.SavedState? {
		val target = Fragment()
		manager.beginTransaction().add(target, TARGET_TAG).commitNow()
		val selectedGpxFile = SelectedGpxFile().also { it.setGpxFile(gpxFile, app) }
		GpsFilterFragment.showInstance(manager, selectedGpxFile, target)
		manager.executePendingTransactions()
		val state = manager.saveFragmentInstanceState(manager.findFragmentByTag(GpsFilterFragment.TAG)!!)
		manager.popBackStackImmediate(GpsFilterFragment.TAG, FragmentManager.POP_BACK_STACK_INCLUSIVE)
		return state
	}

	private fun restore(manager: FragmentManager, state: Fragment.SavedState?): GpsFilterFragment {
		val fragment = GpsFilterFragment()
		fragment.setInitialSavedState(state)
		manager.beginTransaction().replace(R.id.fragmentContainer, fragment, GpsFilterFragment.TAG).commitNow()
		return fragment
	}

	private fun createTrack(): GpxFile {
		val segment = TrkSegment()
		for (i in 0 until 10) {
			segment.points.add(WptPt(50.45 + i * 0.001, 30.52 + i * 0.001))
		}
		val track = Track()
		track.segments.add(segment)
		val file = File(app.cacheDir, "gps-filter-restore.gpx")
		val gpx = GpxFile("test")
		gpx.tracks.add(track)
		gpx.path = file.absolutePath
		SharedUtil.writeGpxFile(file, gpx)
		app.selectedGpxHelper.selectGpxFile(gpx, GpxSelectionParams.newInstance().hideFromMap())
		return gpx
	}

	companion object {
		private const val TARGET_TAG = "gps_filter_target"
	}
}
