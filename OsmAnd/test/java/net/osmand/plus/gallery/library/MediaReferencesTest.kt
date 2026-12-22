package net.osmand.plus.gallery.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.IndexConstants.GPX_INDEX_DIR
import net.osmand.plus.OsmandApplication
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class MediaReferencesTest {

	private lateinit var app: OsmandApplication
	private lateinit var dir: File

	@Before
	fun setup() {
		app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication
		dir = File(app.getAppPath(GPX_INDEX_DIR), "test-26078").apply { mkdirs() }
	}

	@After
	fun cleanup() {
		dir.deleteRecursively()
	}

	@Test
	fun mediaOfHiddenTrackIsReferenced() {
		val references = MediaReferences(app)
		assertFalse(references.collect().contains(KEY))

		val track = File(dir, "hidden.gpx").apply { writeText(gpx(0)) }
		assertTrue(references.collect().contains(KEY))

		track.delete()
		assertFalse(references.collect().contains(KEY))
	}

	@Test
	fun linkIsFoundAcrossReadBuffers() {
		for (shift in 0 until SCHEME.length) {
			val padding = 64 * 1024 - gpx(0).indexOf(SCHEME) - shift
			File(dir, "hidden.gpx").writeText(gpx(padding))
			assertTrue("shift $shift", MediaReferences(app).collect().contains(KEY))
		}
	}

	@Test
	fun brokenTrackMakesSnapshotIncomplete() {
		assertTrue(MediaReferences(app).collect().complete)
		File(dir, "broken.gpx").writeText(gpx(0).replace("<wpt ", "<wpt < "))
		assertFalse(MediaReferences(app).collect().complete)
	}

	private fun gpx(padding: Int) = "<gpx version=\"1.1\"><!--${" ".repeat(padding)}-->" +
			"<wpt lat=\"50\" lon=\"4\"><link href=\"${SCHEME}media/$FILE_NAME\"/></wpt></gpx>"

	companion object {
		private const val SCHEME = "osmand://"
		private const val FILE_NAME = "Photo_2026-01-01_10-00-00.jpg"
		private const val KEY = "internal:$FILE_NAME"
	}
}
