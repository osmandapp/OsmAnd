package net.osmand.plus.mapmarkers

import androidx.test.ext.junit.runners.AndroidJUnit4
import net.osmand.IndexConstants
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.plus.shared.SharedUtil
import net.osmand.shared.gpx.GpxFile
import net.osmand.shared.gpx.GpxUtilities
import net.osmand.test.common.AndroidTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * A marker added while OsmAnd is starting, before syncAllGroups() has loaded itinerary.gpx, used to save the file
 * without the saved groups and order (OsmAnd-Issues#3497).
 */
@RunWith(AndroidJUnit4::class)
class MapMarkersStartupTest : AndroidTest() {

	private val addedMarkers = mutableListOf<MapMarker>()
	private lateinit var itineraryFile: File
	private var savedItinerary: ByteArray? = null
	private lateinit var track: File
	private var showMarkers = false

	@Before
	fun saveState() {
		itineraryFile = app.mapMarkersHelper.dataHelper.externalFile
		savedItinerary = if (itineraryFile.exists()) itineraryFile.readBytes() else null
		track = File(app.getAppPath(IndexConstants.GPX_INDEX_DIR), "map_markers_startup_test.gpx")
		showMarkers = settings.SHOW_MAP_MARKERS.get()
	}

	@Test
	fun markerAddedBeforeLoadKeepsSavedGroupsAndOrder() {
		assertNull(GpxUtilities.writeGpxFile(SharedUtil.kFile(track), GpxFile(null as String?)))
		val helper = MapMarkersHelper(app) // nothing loaded yet, as during the start
		// Saved before the restart: a track group and two markers, the second one first
		val first = savedMarker(50.45, 30.52)
		val second = savedMarker(50.46, 30.53)
		val markersGroup = MapMarkersGroup().apply { markers.addAll(listOf(second, first)) }
		val trackGroup = MapMarkersGroup(track.name, track.nameWithoutExtension, ItineraryType.TRACK)
		helper.dataHelper.saveGroups(listOf(markersGroup, trackGroup), listOf(second, first))

		helper.addMapMarker(LatLon(50.47, 30.54), searchingAddress(), null)
		val early = helper.mapMarkers.first().also { addedMarkers.add(it) }
		helper.syncAllGroups()

		assertNotNull("The track group is lost", helper.getMapMarkerGroupById(track.name, ItineraryType.TRACK))
		assertEquals(listOf(early.id, second.id, first.id), helper.mapMarkers.take(3).map { it.id })
	}

	private fun savedMarker(lat: Double, lon: Double): MapMarker {
		val marker = MapMarker(LatLon(lat, lon), searchingAddress(), 0)
		app.mapMarkersDbHelper.addMarker(marker)
		addedMarkers.add(marker)
		return marker
	}

	// A name that is not saved to the search history
	private fun searchingAddress() =
		PointDescription(PointDescription.POINT_TYPE_LOCATION, PointDescription.getSearchAddressStr(app))

	@After
	fun restoreState() {
		addedMarkers.forEach { app.mapMarkersDbHelper.removeMarker(it) }
		savedItinerary?.let { itineraryFile.writeBytes(it) } ?: itineraryFile.delete()
		track.delete()
		settings.SHOW_MAP_MARKERS.set(showMarkers)
	}
}
