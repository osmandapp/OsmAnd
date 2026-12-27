package net.osmand.plus.gallery.library

import net.osmand.data.DataTileManager
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication

class MediaMapPoint(val entry: MediaLibraryEntry, val latLon: LatLon)

/** False for missing GPS: non-finite values or 0,0, which some EXIF writers leave. */
internal fun isKnownLocation(lat: Double, lon: Double) = lat.isFinite() && lon.isFinite() && (lat != 0.0 || lon != 0.0)

/**
 * Media of the Media tab that has coordinates of its own (short link in the file name, photo EXIF,
 * video location) and is not an A/V note: notes are drawn by the layer from their recordings.
 */
class MediaMapPoints(private val app: OsmandApplication) {

	@Volatile
	var points: List<MediaMapPoint> = emptyList()
		private set
	@Volatile
	private var index = DataTileManager<MediaMapPoint>(INDEX_ZOOM)
	@Volatile
	var isStarted = false
		private set
	private val listener: (List<MediaLibraryEntry>) -> Unit = ::update
	@Volatile
	private var trackPointsModifiedTime = 0L

	fun start() {
		if (!isStarted) {
			isStarted = true
			trackPointsModifiedTime = getShownTrackPointsModifiedTime()
			app.galleryHelper.mediaLibraryRepository.subscribe(listener)
		}
	}

	fun stop() {
		if (isStarted) {
			isStarted = false
			app.galleryHelper.mediaLibraryRepository.unsubscribe(listener)
			replacePoints(emptyList())
		}
	}

	fun refreshIfModified() {
		if (!isStarted) {
			return
		}
		val modifiedTime = getShownTrackPointsModifiedTime()
		if (modifiedTime > trackPointsModifiedTime) {
			trackPointsModifiedTime = modifiedTime
			app.galleryHelper.mediaLibraryRepository.refresh()
		}
	}

	private fun getShownTrackPointsModifiedTime(): Long =
		app.selectedGpxHelper.selectedGPXFiles.maxOfOrNull { it.gpxFile.pointsModifiedTime } ?: 0L

	fun getOrderedIds(): List<String> = points.map { it.entry.id }

	fun findPoints(top: Double, left: Double, bottom: Double, right: Double): List<MediaMapPoint> =
		index.getObjects(top, left, bottom, right)

	private fun update(all: List<MediaLibraryEntry>) {
		val located = all.mapNotNull(::createPoint)
		// The repository publishes on every metadata batch; redraw only when the points change
		if (!samePoints(located, points)) {
			replacePoints(located)
			app.osmandMap.refreshMap()
		}
	}

	private fun replacePoints(located: List<MediaMapPoint>) {
		val tiles = DataTileManager<MediaMapPoint>(INDEX_ZOOM)
		located.forEach { tiles.registerObject(it.latLon.latitude, it.latLon.longitude, it) }
		index = tiles
		points = located
	}

	private fun createPoint(entry: MediaLibraryEntry): MediaMapPoint? {
		val latLon = entry.metadata?.latLon
		return if (entry.recording == null && latLon != null && isKnownLocation(latLon.latitude, latLon.longitude)) MediaMapPoint(entry, latLon) else null
	}

	private fun samePoints(first: List<MediaMapPoint>, second: List<MediaMapPoint>) =
		first.size == second.size && first.indices.all { samePoint(first[it], second[it]) }

	private fun samePoint(first: MediaMapPoint, second: MediaMapPoint) =
		first.entry.id == second.entry.id && first.entry.type == second.entry.type && first.latLon == second.latLon

	private companion object {
		const val INDEX_ZOOM = 14
	}
}