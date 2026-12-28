package net.osmand.shared.routing

import net.osmand.shared.gpx.GpxFile
import net.osmand.shared.gpx.primitives.Track
import net.osmand.shared.gpx.primitives.TrkSegment
import net.osmand.shared.gpx.primitives.WptPt
import kotlin.test.Test
import kotlin.test.assertTrue

class RouteColorizeTest {
	@Test
	fun singlePointTrackHasNoSlopeColors() {
		val segment = TrkSegment().apply { points.add(WptPt(50.0, 30.0)) }
		val gpx = GpxFile(null).apply {
			tracks.add(Track().apply { segments.add(segment) })
		}

		val colors = RouteColorize(gpx, RouteColorize.ColorizationType.SLOPE, null, false)
		assertTrue(colors.result.isEmpty())
		assertTrue(colors.getSimplifiedResult(12).isEmpty())
	}
}
