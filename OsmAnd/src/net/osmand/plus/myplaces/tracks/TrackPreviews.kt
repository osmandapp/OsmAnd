package net.osmand.plus.myplaces.tracks

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.render.RendererRegistry
import net.osmand.plus.settings.enums.ThemeUsageContext
import net.osmand.plus.shared.SharedUtil
import net.osmand.plus.track.GpxAppearanceAdapter
import net.osmand.shared.gpx.GpxDataItem
import net.osmand.shared.gpx.GpxFile
import java.io.File
import java.io.FileOutputStream
import java.math.BigInteger
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.concurrent.Executors

/**
 * Map previews of saved tracks for the track lists.
 *
 * The legacy renderer is one shared resource and a new request interrupts the one in progress,
 * so previews are rendered strictly one after another, the latest requested first (the rows the
 * user is looking at now). Ready previews are kept in memory and as JPEG files in the cache dir,
 * keyed by file path, last modified time, size, map style and day/night: a changed track or style
 * gets a new preview, an unchanged one is read back from disk without rendering.
 */
class TrackPreviews(private val app: OsmandApplication) {

	fun interface PreviewListener {
		fun onPreviewReady(file: File)
	}

	private class Request(
		val file: File,
		val dataItem: GpxDataItem?,
		val params: MapDrawParams,
		val key: String
	)

	var listener: PreviewListener? = null

	private val diskDir = File(app.cacheDir, CACHE_DIR)
	private val executor = Executors.newSingleThreadExecutor()
	private val queue = ArrayDeque<Request>()
	private val failedKeys = HashSet<String>()
	private val memoryCache = object : LruCache<String, Bitmap>(
		minOf(Runtime.getRuntime().maxMemory() / 10, 48L * 1024 * 1024).toInt()) {
		override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
	}

	private var current: Request? = null
	private var currentDrawer: TrackBitmapDrawer? = null
	private var released = false

	/**
	 * Returns the ready preview, or null: then it is queued and [PreviewListener.onPreviewReady]
	 * is called for the file once it is ready.
	 */
	fun getPreview(file: File, dataItem: GpxDataItem?, params: MapDrawParams): Bitmap? {
		if (released) {
			return null
		}
		val key = getKey(file, params)
		memoryCache.get(key)?.let { return it }
		if (key in failedKeys || current?.key == key) {
			return null
		}
		queue.removeAll { it.key == key }
		queue.addFirst(Request(file, dataItem, params, key))
		while (queue.size > MAX_QUEUE_SIZE) {
			queue.pollLast()
		}
		processNext()
		return null
	}

	fun release() {
		released = true
		queue.clear()
		currentDrawer?.isDrawingAllowed = false
		currentDrawer = null
		current = null
		memoryCache.evictAll()
		executor.execute { trimDiskCache() }
		executor.shutdown()
	}

	private fun processNext() {
		if (released || current != null) {
			return
		}
		val request = queue.pollFirst() ?: return
		current = request
		// a track shown on the map is already loaded: use it instead of reading the file again
		val shownGpxFile = app.selectedGpxHelper.getSelectedFileByPath(request.file.absolutePath)?.gpxFile
		executor.execute {
			val cached = readFromDisk(request)
			val gpxFile = if (cached == null) shownGpxFile ?: loadGpxFile(request.file) else null
			app.runInUIThread {
				if (released || current !== request) {
					return@runInUIThread
				}
				when {
					cached != null -> onPreviewReady(request, cached, false)
					gpxFile != null -> drawPreview(request, gpxFile)
					else -> onPreviewFailed(request)
				}
			}
		}
	}

	private fun drawPreview(request: Request, gpxFile: GpxFile) {
		val drawer = TrackBitmapDrawer(app, request.params, gpxFile, request.dataItem)
		drawer.setDefaultTrackColor(GpxAppearanceAdapter.getTrackColor(app))
		drawer.addListener(object : MapBitmapDrawerListener {
			override fun onBitmapDrawn(success: Boolean) {
				if (!success && current === request) {
					onPreviewFailed(request)
				}
			}

			override fun onBitmapDrawn(bitmap: Bitmap) {
				if (current === request) {
					onPreviewReady(request, bitmap, true)
				}
			}
		})
		currentDrawer = drawer
		drawer.initAndDraw()
		app.runInUIThread({
			if (current === request) {
				LOG.warn("Track preview timed out: ${request.file.name}")
				onPreviewFailed(request)
			}
		}, RENDER_TIMEOUT_MS)
	}

	private fun onPreviewReady(request: Request, bitmap: Bitmap, rendered: Boolean) {
		memoryCache.put(request.key, bitmap)
		if (rendered) {
			executor.execute { writeToDisk(request, bitmap) }
		}
		finishRequest(request)
		listener?.onPreviewReady(request.file)
	}

	private fun onPreviewFailed(request: Request) {
		failedKeys.add(request.key)
		finishRequest(request)
	}

	private fun finishRequest(request: Request) {
		if (current === request) {
			currentDrawer?.isDrawingAllowed = false
			currentDrawer = null
			current = null
		}
		processNext()
	}

	private fun loadGpxFile(file: File): GpxFile? {
		try {
			val gpxFile = SharedUtil.loadGpxFile(file)
			if (gpxFile.error == null && hasGeometry(gpxFile)) {
				return gpxFile
			}
		} catch (e: Exception) {
			LOG.error("Failed to load track for preview ${file.name}", e)
		}
		return null
	}

	private fun hasGeometry(gpxFile: GpxFile): Boolean =
		gpxFile.getPointsList().isNotEmpty() || gpxFile.hasTrkPt() || gpxFile.hasRtePt()

	private fun readFromDisk(request: Request): Bitmap? {
		val file = getDiskFile(request.key)
		if (file.exists()) {
			val bitmap = BitmapFactory.decodeFile(file.absolutePath)
			if (bitmap != null) {
				file.setLastModified(System.currentTimeMillis())
				return bitmap
			}
		}
		return null
	}

	private fun writeToDisk(request: Request, bitmap: Bitmap) {
		if (!diskDir.exists() && !diskDir.mkdirs()) {
			return
		}
		val file = getDiskFile(request.key)
		try {
			FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
		} catch (e: Exception) {
			LOG.error("Failed to save track preview ${file.name}", e)
			file.delete()
		}
	}

	private fun trimDiskCache() {
		val files = diskDir.listFiles() ?: return
		if (files.size > MAX_DISK_FILES) {
			files.sortedBy { it.lastModified() }
				.take(files.size - MAX_DISK_FILES)
				.forEach { it.delete() }
		}
	}

	private fun getDiskFile(key: String): File = File(diskDir, md5(key) + ".jpg")

	private fun getKey(file: File, params: MapDrawParams): String {
		val nightMode = app.daynightHelper.isNightMode(app.settings.applicationMode, ThemeUsageContext.MAP, true)
		val style = app.rendererRegistry.currentSelectedRenderer?.name ?: RendererRegistry.DEFAULT_RENDER
		return "${file.absolutePath}|${file.lastModified()}|${file.length()}" +
				"|${params.widthPixels}x${params.heightPixels}|${params.hideLabels}|$style|$nightMode"
	}

	private fun md5(value: String): String {
		val digest = MessageDigest.getInstance("MD5").digest(value.toByteArray())
		return String.format("%032x", BigInteger(1, digest))
	}

	companion object {
		private val LOG = PlatformUtil.getLog(TrackPreviews::class.java)

		private const val CACHE_DIR = "track_previews"
		private const val MAX_QUEUE_SIZE = 24
		private const val MAX_DISK_FILES = 1000
		private const val RENDER_TIMEOUT_MS = 15_000L
	}
}
