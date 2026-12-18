package net.osmand.shared.gpx

import net.osmand.shared.gpx.primitives.Track
import net.osmand.shared.gpx.primitives.TrkSegment
import net.osmand.shared.gpx.primitives.WptPt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PointValueTagsTest {

	@Test
	fun valuesWithoutCodeAreKeptByTagAndClassified() {
		val analysis = analyse(collectPointData = true) { i ->
			mapOf(
				"oil_level" to (40 + i).toString(),     // numeric, unknown to the app
				"gpxtpx:depth" to (-1.5 * i).toString(), // numeric, negative values too
				"mode" to if (i % 2 == 0) "eco" else "sport", // discrete
				"heading" to "90",                       // service value, not measured
				"vm_tpos" to "30"                        // known OBD value, has a field of its own
			)
		}
		val tags = analysis.pointValueTags
		assertEquals(listOf("oil_level", "gpxtpx:depth"), tags.numericTags)
		assertEquals(listOf("mode"), tags.discreteTags)
		assertTrue(analysis.hasData("oil_level"))
		assertTrue(analysis.hasData("gpxtpx:depth"))
		assertFalse(analysis.hasData("mode"))
		assertFalse(analysis.hasData("heading"))

		val last = analysis.pointAttributes.last()
		assertEquals(44f, last.getAttributeValue("oil_level"))
		assertEquals(-6f, last.getAttributeValue("gpxtpx:depth"))
		assertTrue(last.hasValidValue("gpxtpx:depth"))
		// a known value is read by its plugin's analyser (none here), not stored a second time
		assertTrue(last.getAttributeValue("vm_tpos").isNaN())
	}

	@Test
	fun mostlyNumbersStayNumeric() {
		val analysis = analyse(collectPointData = true, points = 40) { i ->
			mapOf("load" to if (i == 7) "n/a" else i.toString())
		}
		assertEquals(listOf("load"), analysis.pointValueTags.numericTags)
		assertTrue(analysis.pointAttributes[7].getAttributeValue("load").isNaN())
		assertFalse(analysis.pointAttributes[7].hasValidValue("load"))
	}

	@Test
	fun summaryFindsTagsWithoutStoringValues() {
		val analysis = analyse(collectPointData = false) { i -> mapOf("oil_level" to i.toString()) }
		assertTrue(analysis.hasData("oil_level"))
		assertTrue(analysis.pointAttributes.isEmpty())
	}

	private fun analyse(collectPointData: Boolean, points: Int = 5, extensions: (Int) -> Map<String, String>): GpxTrackAnalysis {
		val segment = TrkSegment()
		for (i in 0 until points) {
			segment.points.add(WptPt().apply {
				lat = 50.0 + i * 0.001
				lon = 30.0
				time = 1_000L * (i + 1)
				getExtensionsToWrite().putAll(extensions(i))
			})
		}
		val gpxFile = GpxFile(null).apply { tracks.add(Track().apply { segments.add(segment) }) }
		return gpxFile.getAnalysis(10L, null, null, null, collectPointData)
	}
}
