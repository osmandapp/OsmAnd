package net.osmand.plus.track

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.configmap.tracks.TrackItemsFragment
import net.osmand.plus.configmap.tracks.TrackSortModesHelper
import net.osmand.plus.configmap.tracks.TrackTabType
import net.osmand.plus.importfiles.ImportHelper
import net.osmand.shared.gpx.TrackItem
import net.osmand.shared.io.KFile
import net.osmand.test.common.AndroidTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * A track imported from the All tab of the track picker adds the import folder tab in front of
 * Folders. FragmentStatePagerAdapter keeps its pages by position and cannot move one, so the
 * picker crashed with IndexOutOfBoundsException in FragmentStatePagerAdapter.destroyItem.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class SelectTrackTabsImportTest : AndroidTest() {

	private var importedFile: File? = null
	private var createdImportDir: File? = null

	@After
	override fun cleanUp() {
		importedFile?.let {
			app.gpxDbHelper.remove(KFile(it.absolutePath))
			it.delete()
		}
		createdImportDir?.delete()
		super.cleanUp()
	}

	@Test
	fun importFromAllTabShowsImportFolder() {
		ActivityScenario.launch(MapActivity::class.java).use { scenario ->
			lateinit var picker: SelectTrackTabsFragment
			scenario.onActivity { activity ->
				val manager = activity.supportFragmentManager
				SelectTrackTabsFragment.showInstance(manager, SelectTrackTabsFragment.GpxFileSelectionListener { })
				manager.executePendingTransactions()
				picker = manager.findFragmentByTag(SelectTrackTabsFragment.TAG) as SelectTrackTabsFragment
			}
			waitForTabs(scenario, picker)

			val file = createImportedTrack()
			scenario.onActivity {
				val allTabIndex = picker.adapter.trackTabs.indexOfFirst { it.id == TrackTabType.ALL.name }
				picker.viewPager.currentItem = allTabIndex
				picker.childFragmentManager.executePendingTransactions()
				// what BaseTracksTabsFragment does once the imported file is saved
				picker.addTrackItem(TrackItem(KFile(file.absolutePath)))
			}
			InstrumentationRegistry.getInstrumentation().waitForIdleSync()

			scenario.onActivity {
				val shownTab = requireNotNull(picker.childFragmentManager.fragments
					.filterIsInstance<TrackItemsFragment>()
					.single { it.isResumed }
					.trackTab)
				assertEquals(TrackSortModesHelper.getFolderId(file.parentFile!!.absolutePath), shownTab.id)
				assertTrue(shownTab.trackItems.any { it.path == file.absolutePath })
			}
		}
	}

	private fun waitForTabs(scenario: ActivityScenario<MapActivity>, picker: SelectTrackTabsFragment) {
		val deadline = System.currentTimeMillis() + TRACKS_LOADING_TIMEOUT_MS
		while (true) {
			var loaded = false
			scenario.onActivity {
				loaded = !picker.isLoadingTracks
						&& picker.adapter.trackTabs.any { it.id == TrackTabType.FOLDERS.name }
			}
			if (loaded) {
				return
			}
			assertTrue("The track picker did not load its tabs", System.currentTimeMillis() < deadline)
			Thread.sleep(100)
		}
	}

	private fun createImportedTrack(): File {
		val importDir = ImportHelper.getGpxDestinationDir(app, true)
		if (!importDir.exists()) {
			assertTrue(importDir.mkdirs())
			createdImportDir = importDir
		}
		val file = File(importDir, "select_track_tabs_import_test.gpx")
		file.writeText(GPX)
		importedFile = file
		return file
	}

	companion object {
		private const val TRACKS_LOADING_TIMEOUT_MS = 60_000L
		private const val GPX = """<?xml version="1.0" encoding="UTF-8"?>
<gpx version="1.1" creator="OsmAnd" xmlns="http://www.topografix.com/GPX/1/1">
	<trk><trkseg>
		<trkpt lat="10.0000" lon="10.0000"/>
		<trkpt lat="10.0010" lon="10.0010"/>
	</trkseg></trk>
</gpx>
"""
	}
}
