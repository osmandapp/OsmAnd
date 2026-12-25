package net.osmand.plus.gallery.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.gallery.data.GalleryMediaMetadata
import net.osmand.shared.gpx.primitives.Link
import net.osmand.shared.media.LinkMediaFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression test for #27500: Media > Export to GPX linked a photo note as osmand://media/<file>,
 * which JOSM cannot open next to the GPX file. The A/V notes export removed in #25978 wrote the
 * file name.
 */
@RunWith(AndroidJUnit4::class)
class MediaLocationsExportTest {

	@Test
	fun photoNoteIsLinkedByFileName() {
		val app = InstrumentationRegistry.getInstrumentation().targetContext
			.applicationContext as OsmandApplication
		val fileName = "Photo_2026-12-25_12-00-00_test27500.jpg"
		// The Media tab lists a note by the same link, see MediaLibraryScanner.scan
		val link = Link(LinkMediaFactory.createInternalMediaUri(fileName), fileName, "image/jpeg")
		val entry = MediaLibraryEntry(LinkMediaFactory.fromLinks(listOf(link)).single(),
			metadata = GalleryMediaMetadata(latLon = LatLon(50.45, 30.52)))

		val point = MediaLocationsExport(app).createPoint(entry)

		assertEquals(fileName, point?.link?.href)
	}
}
