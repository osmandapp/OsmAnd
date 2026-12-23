package net.osmand.shared.gpx

import net.osmand.shared.io.KFile
import kotlin.test.Test
import kotlin.test.assertEquals

class SmartFolderMoveTrackJvmTest {

	@Test
	fun movedTrackIsNotDuplicated() {
		val helper = SmartFolderHelper()
		helper.saveNewSmartFolder("all", mutableListOf())
		val src = KFile("a/track.gpx")
		val dest = KFile("b/track.gpx")
		helper.addTrackItemToSmartFolder(TrackItem(src))

		helper.onTrackRenamed(src, dest)
		helper.addTrackItemsToSmartFolder(listOf(TrackItem(dest)))

		val expected = listOf(dest.absolutePath())
		assertEquals(expected, helper.getSmartFolder("all")!!.getTrackItems().map { it.path })
		assertEquals(expected, helper.getAllAvailableTrackItems().map { it.path })
	}
}
