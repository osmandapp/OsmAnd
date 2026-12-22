package net.osmand.plus.gallery.library

import android.util.Xml
import androidx.annotation.WorkerThread
import net.osmand.IndexConstants.GPX_INDEX_DIR
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.track.helpers.GpxUiHelper
import net.osmand.shared.gpx.primitives.Link
import org.xmlpull.v1.XmlPullParser
import java.io.File

class MediaReferences(private val app: OsmandApplication) {

	/** [complete] is false when a track could not be read, so an absent key does not prove that the media is unused. */
	class Snapshot(private val keys: Set<String>, val complete: Boolean) {
		fun contains(key: String) = key in keys
	}

	private class TrackKeys(val lastModified: Long, val length: Long, val keys: Set<String>)

	private var tracks: Map<String, TrackKeys> = emptyMap()

	@WorkerThread
	@Synchronized
	fun collect(): Snapshot {
		val basePath = app.getAppPath().absolutePath
		val keys = hashSetOf<String>()
		fun addLinks(links: List<Link>?) = links.orEmpty().toList().mapNotNullTo(keys) { MediaLibraryScanner.keyOf(it, basePath) }

		app.favoritesHelper.favouritePoints.forEach { addLinks(it.links) }
		for (selected in app.selectedGpxHelper.selectedGPXFiles.toList()) {
			val gpx = selected.gpxFile
			(gpx.getPointsList() + gpx.getRoutePoints()).forEach { addLinks(it.links) }
		}
		val complete = updateTracks(basePath)
		tracks.values.forEach { keys.addAll(it.keys) }
		return Snapshot(keys, complete)
	}

	private fun updateTracks(basePath: String): Boolean {
		var complete = true
		val updated = hashMapOf<String, TrackKeys>()
		app.getAppPath(GPX_INDEX_DIR).walkTopDown()
			.onFail { dir, e -> complete = false; LOG.warn("Unable to list $dir", e) }
			.filter { it.isFile && GpxUiHelper.isGpxFile(it) }
			.forEach { file ->
				val lastModified = file.lastModified()
				val length = file.length()
				val known = tracks[file.path]?.takeIf { it.lastModified == lastModified && it.length == length }
				if (known != null) {
					updated[file.path] = known
				} else {
					runCatching { readKeys(file, basePath) }
						.onSuccess { updated[file.path] = TrackKeys(lastModified, length, it) }
						.onFailure { complete = false; LOG.warn("Unable to read media links of $file", it) }
				}
			}
		tracks = updated
		return complete
	}

	private fun readKeys(file: File, basePath: String): Set<String> {
		if (!hasLocalMediaScheme(file)) return emptySet()
		val keys = hashSetOf<String>()
		file.inputStream().buffered().use { stream ->
			val parser = Xml.newPullParser()
			parser.setInput(stream, null)
			while (parser.next() != XmlPullParser.END_DOCUMENT) {
				if (parser.eventType == XmlPullParser.START_TAG && parser.name.substringAfter(':') == LINK_TAG) {
					val href = parser.getAttributeValue(null, HREF_ATTRIBUTE) ?: continue
					MediaLibraryScanner.keyOf(Link(href), basePath)?.let(keys::add)
				}
			}
		}
		return keys
	}

	private fun hasLocalMediaScheme(file: File): Boolean {
		file.inputStream().use { stream ->
			val buffer = ByteArray(BUFFER_SIZE)
			var kept = 0
			var read = stream.read(buffer)
			while (read >= 0) {
				val size = kept + read
				for (i in 0 until size - 2) {
					if (buffer[i] == COLON && buffer[i + 1] == SLASH && buffer[i + 2] == SLASH && isLocalMediaScheme(buffer, i)) {
						return true
					}
				}
				kept = minOf(MAX_SCHEME_LENGTH + 2, size)
				buffer.copyInto(buffer, 0, size - kept, size)
				read = stream.read(buffer, kept, buffer.size - kept)
			}
		}
		return false
	}

	private fun isLocalMediaScheme(buffer: ByteArray, end: Int): Boolean {
		val start = maxOf(0, end - MAX_SCHEME_LENGTH)
		val text = String(buffer, start, end - start, Charsets.ISO_8859_1)
		return LOCAL_MEDIA_SCHEMES.any { text.endsWith(it, ignoreCase = true) }
	}

	companion object {
		private val LOG = PlatformUtil.getLog(MediaReferences::class.java)
		private val LOCAL_MEDIA_SCHEMES = listOf("osmand", "content", "file")
		private val MAX_SCHEME_LENGTH = LOCAL_MEDIA_SCHEMES.maxOf { it.length }
		private const val COLON = ':'.code.toByte()
		private const val SLASH = '/'.code.toByte()
		private const val LINK_TAG = "link"
		private const val HREF_ATTRIBUTE = "href"
		private const val BUFFER_SIZE = 64 * 1024
	}
}
