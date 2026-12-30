package net.osmand.plus.routing

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.osmand.plus.OsmandApplication
import net.osmand.plus.routing.GPXRouteParams.GPXRouteParamsBuilder
import net.osmand.router.RouteExporter.OSMAND_ROUTER_V2
import net.osmand.shared.gpx.GpxFile
import net.osmand.shared.gpx.primitives.Route
import net.osmand.shared.gpx.primitives.Track
import net.osmand.shared.gpx.primitives.TrkSegment
import net.osmand.shared.gpx.primitives.WptPt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Three tracks of 2, 3 and 1 segments. Points of segment n have latitude n and longitudes 0, 1, 2.
 */
@RunWith(AndroidJUnit4::class)
class GPXRouteParamsTrackTest {

	private val app = ApplicationProvider.getApplicationContext<OsmandApplication>()

	@Test
	fun wholeFileFollowsEverySegment() {
		val params = build(createFile(), -1)

		assertEquals(listOf(0, 1, 2, 3, 4, 5), params.segments())
		assertEquals(10, params.segmentEndpoints.size)
	}

	@Test
	fun selectedTrackFollowsOnlyItsSegments() {
		val params = build(createFile(), 1)

		assertEquals(listOf(2, 3, 4), params.segments())
		assertEquals(listOf(2.0, 3.0, 3.0, 4.0), params.segmentEndpoints.map { it.latitude })
		assertEquals(4.0, params.lastPoint.latitude, 0.0)
	}

	@Test
	fun reversedTrackStartsAtItsEnd() {
		val params = build(createFile(), 1) { isReverse = true }

		assertEquals(listOf(4, 3, 2), params.segments())
		assertEquals(2.0, params.lastPoint.latitude, 0.0)
	}

	@Test
	fun generalTrackAndEmptySegmentsDoNotShiftSelection() {
		val file = createFile()
		file.tracks[0].segments.add(0, TrkSegment())
		file.tracks.add(0, file.getGeneralTrack()!!)

		assertEquals(listOf(2, 3, 4), build(file, 1).segments())
	}

	@Test
	fun selectedTrackTakesItsRoutePoints() {
		val file = createFile(OSMAND_ROUTER_V2)
		repeat(6) { index ->
			file.routes.add(Route().apply { points.add(WptPt(index.toDouble(), 0.0)) })
		}

		assertEquals(listOf(2.0, 3.0, 4.0), build(file, 1).routePoints.map { it.lat })
	}

	@Test
	fun missingTrackFallsBackToWholeFile() {
		assertEquals(listOf(0, 1, 2, 3, 4, 5), build(createFile(), 7).segments())
	}

	@Test
	fun followedFileIsNotReplaced() {
		val file = createFile()
		val builder = GPXRouteParamsBuilder(file, app.settings).apply { selectedTrack = 1 }
		builder.build(app)

		assertSame(file, builder.file)
		assertEquals(3, file.tracks.size)
	}

	private fun build(file: GpxFile, track: Int, setup: GPXRouteParamsBuilder.() -> Unit = {}): GPXRouteParams =
		GPXRouteParamsBuilder(file, app.settings).apply {
			selectedTrack = track
			setup()
		}.build(app)

	private fun GPXRouteParams.segments(): List<Int> = points.map { it.latitude.toInt() }.distinct()

	private fun createFile(author: String = "test"): GpxFile {
		val file = GpxFile(author)
		var index = 0
		for (segmentsCount in listOf(2, 3, 1)) {
			val track = Track()
			repeat(segmentsCount) {
				val segment = TrkSegment()
				repeat(3) { lon -> segment.points.add(WptPt(index.toDouble(), lon.toDouble())) }
				track.segments.add(segment)
				index++
			}
			file.tracks.add(track)
		}
		return file
	}
}
