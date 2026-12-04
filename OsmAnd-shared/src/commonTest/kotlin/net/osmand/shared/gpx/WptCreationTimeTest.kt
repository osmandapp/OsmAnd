package net.osmand.shared.gpx

import net.osmand.shared.gpx.primitives.WptPt
import okio.Buffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WptCreationTimeTest {

	private val created = GpxUtilities.parseTime("2026-11-01T10:00:00Z")

	@Test
	fun editKeepsCreationTimeAfterSaveAndReload() {
		val gpx = load(
			"""
			<gpx version="1.1" creator="test" xmlns:osmand="https://osmand.net/docs/technical/osmand-file-formats/osmand-gpx">
			  <wpt lat="50.0" lon="30.0"><time>2026-11-01T10:00:00Z</time><name>Camp</name></wpt>
			</gpx>
			""".trimIndent()
		)
		val wpt = gpx.getPointsList()[0]
		assertEquals(created, wpt.getCreationTime())

		gpx.updateWptPt(wpt, WptPt(wpt.lat, wpt.lon, null, "Camp renamed", null, null, null, null), true)
		assertNotEquals(created, wpt.time)
		assertEquals(created, wpt.getCreationTime())

		val xml = write(gpx)
		assertTrue(xml.contains("<osmand:created_on>2026-11-01T10:00:00Z</osmand:created_on>"), xml)

		val reloaded = load(xml).getPointsList()[0]
		assertEquals("Camp renamed", reloaded.name)
		assertEquals(created, reloaded.getCreationTime())

		// A second edit must not move the creation time to the first edit's time
		gpx.updateWptPt(wpt, WptPt(wpt.lat, wpt.lon, null, "Camp again", null, null, null, null), true)
		assertEquals(created, wpt.getCreationTime())
	}

	@Test
	fun pointWithoutTimeGetsNoCreatedOn() {
		val wpt = WptPt()
		wpt.updatePoint(WptPt(1.0, 2.0, null, "x", null, null, null, null))
		assertNull(wpt.getExtensionsToRead()[GpxUtilities.CREATED_ON_EXTENSION])
		assertEquals(wpt.time, wpt.getCreationTime())
	}

	private fun load(xml: String): GpxFile =
		GpxUtilities.loadGpxFile(null, Buffer().writeUtf8(xml), null, false)

	private fun write(gpx: GpxFile): String {
		val buffer = Buffer()
		assertNull(GpxUtilities.writeGpx(null, buffer, gpx, null))
		return buffer.readUtf8()
	}
}
