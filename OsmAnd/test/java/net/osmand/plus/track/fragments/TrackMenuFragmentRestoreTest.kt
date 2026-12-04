package net.osmand.plus.track.fragments

import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.shared.SharedUtil
import net.osmand.plus.track.GpxSelectionParams
import net.osmand.shared.gpx.GpxFile
import net.osmand.shared.gpx.primitives.Track
import net.osmand.shared.gpx.primitives.TrkSegment
import net.osmand.shared.gpx.primitives.WptPt
import net.osmand.test.common.AndroidTest
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * After process death, or with "Don't keep activities", the track menu under the GPS filter is
 * restored in the back stack without its views, and its track may still be loading. When the filter
 * finished filtering, it passed the result to this menu, which threw a NullPointerException: in
 * onFinishFiltering() while the track was not loaded yet, and in setupCards() while the menu had no
 * views. The menu must take the result once it has its track, build its cards once its views are
 * created, and show itself before its track has loaded.
 *
 * The menu is restored from the saved state of a shown one with the maximum lifecycle CREATED, as a
 * restored back stack entry, while its track is not on the map, so it has to load the track. The
 * steps before the track loads run in the same block on the main thread as the restore.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class TrackMenuFragmentRestoreTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	private lateinit var gpxFile: GpxFile

	@Test
	fun restoredTrackMenuWithoutViewsTakesFilteredTrack() {
		gpxFile = createTrack()
		val filteredGpxFile = gpxFile.clone()
		lateinit var restored: TrackMenuFragment
		try {
			scenarioRule.scenario.onActivity { activity ->
				restored = restoreWithoutViews(activity)
				restored.onFinishFiltering(filteredGpxFile)
			}
		} finally {
			// let the track load
			Espresso.onIdle()
		}
		scenarioRule.scenario.onActivity { activity ->
			assertNotNull("The restored menu did not load its track", restored.selectedGpxFile)
			restored.onFinishFiltering(filteredGpxFile)
			assertSame("The restored menu dropped the filtered track",
				filteredGpxFile, restored.displayHelper.gpxFileToDisplay)

			activity.supportFragmentManager.beginTransaction()
				.setMaxLifecycle(restored, Lifecycle.State.RESUMED)
				.commitNow()
			assertTrue("The restored menu built no cards", restored.cardsContainer.childCount > 0)
		}
	}

	@Test
	fun restoredTrackMenuShownBeforeItsTrackLoads() {
		gpxFile = createTrack()
		lateinit var restored: TrackMenuFragment
		try {
			scenarioRule.scenario.onActivity { activity ->
				restored = restoreWithoutViews(activity)
				restored.onFinishFiltering(gpxFile.clone())
				activity.supportFragmentManager.beginTransaction()
					.setMaxLifecycle(restored, Lifecycle.State.RESUMED)
					.commitNow()
				assertNull("The track arrived before the menu was shown", restored.selectedGpxFile)
			}
		} finally {
			// let the track load
			Espresso.onIdle()
		}
		scenarioRule.scenario.onActivity {
			assertTrue("The restored menu built no cards", restored.cardsContainer.childCount > 0)
		}
	}

	@After
	fun tearDown() {
		if (::gpxFile.isInitialized) {
			app.selectedGpxHelper.selectGpxFile(gpxFile, GpxSelectionParams.newInstance().hideFromMap().saveSelection())
			File(gpxFile.path).delete()
		}
	}

	private fun restoreWithoutViews(activity: MapActivity): TrackMenuFragment {
		val manager = activity.supportFragmentManager
		val selectedGpxFile = app.selectedGpxHelper.selectGpxFile(gpxFile, GpxSelectionParams.getDefaultSelectionParams())
		assertTrue("Track menu not shown", TrackMenuFragment.showInstance(activity, selectedGpxFile, null))
		manager.executePendingTransactions()
		val state = manager.saveFragmentInstanceState(manager.findFragmentByTag(TrackMenuFragment.TAG)!!)
		manager.popBackStackImmediate(TrackMenuFragment.TAG, FragmentManager.POP_BACK_STACK_INCLUSIVE)
		app.selectedGpxHelper.selectGpxFile(gpxFile, GpxSelectionParams.newInstance().hideFromMap())

		val restored = TrackMenuFragment()
		restored.setInitialSavedState(state)
		manager.beginTransaction()
			.add(R.id.fragmentContainer, restored, TrackMenuFragment.TAG)
			.setMaxLifecycle(restored, Lifecycle.State.CREATED)
			.commitNow()
		assertNull("The restored menu has views", restored.view)
		assertNull("The restored menu did not have to load its track", restored.selectedGpxFile)
		return restored
	}

	private fun createTrack(): GpxFile {
		val segment = TrkSegment()
		for (i in 0 until 10) {
			segment.points.add(WptPt(50.45 + i * 0.001, 30.52 + i * 0.001))
		}
		val track = Track()
		track.segments.add(segment)
		val file = File(app.cacheDir, "track-menu-restore.gpx")
		val gpx = GpxFile("test")
		gpx.tracks.add(track)
		gpx.path = file.absolutePath
		SharedUtil.writeGpxFile(file, gpx)
		return gpx
	}
}
