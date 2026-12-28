package net.osmand.shared.gpx.filters

import net.osmand.shared.gpx.GpxDataItem
import net.osmand.shared.gpx.GpxParameter.TOTAL_DISTANCE
import net.osmand.shared.gpx.TrackItem
import net.osmand.shared.io.KFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RangeTrackFilterTest {

	@Test
	fun limitAboveLongestTrackIsKept() {
		val filter = createFilter()
		filter.valueTo = 500_000.0

		assertTrue(filter.isEnabled())
		assertTrue(filter.isTrackAccepted(createTrackItem(400_000.0)))
		assertFalse(filter.isTrackAccepted(createTrackItem(600_000.0)))

		val restored = createFilter()
		restored.initWithValue(filter)
		assertEquals(300_000.0, restored.maxValue)
		assertEquals(500_000.0, restored.valueTo)
		assertFalse(restored.isTrackAccepted(createTrackItem(600_000.0)))
	}

	@Test
	fun untouchedLimitAcceptsLongerTracks() {
		val filter = createFilter()

		assertFalse(filter.isEnabled())
		assertTrue(filter.isTrackAccepted(createTrackItem(600_000.0)))

		filter.valueTo = 500_000.0
		filter.clearValueTo()
		assertFalse(filter.isEnabled())
	}

	private fun createFilter() = RangeTrackFilter(0.0, 300_000.0, TrackFilterType.LENGTH, null)

	private fun createTrackItem(distance: Double): TrackItem {
		val file = KFile("$distance.gpx")
		val item = TrackItem(file)
		item.dataItem = GpxDataItem.fromDatabase(file).apply { setParameter(TOTAL_DISTANCE, distance) }
		return item
	}
}
