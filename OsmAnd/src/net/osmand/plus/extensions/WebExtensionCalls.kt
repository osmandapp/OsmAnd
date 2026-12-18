package net.osmand.plus.extensions

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.hardware.GeomagneticField
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import androidx.appcompat.app.AlertDialog
import com.caverock.androidsvg.SVG
import com.caverock.androidsvg.SVGExternalFileResolver
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.R
import net.osmand.plus.settings.enums.ThemeUsageContext
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.utils.UiUtilities
import net.osmand.util.MapUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.BooleanSupplier
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The whole contract between OsmAnd and a web extension: one entry point `OsmAndHost.call(method, args, id)`;
 * results come back as `osmand._resolve(id, {result|error})`, events as `osmand._emit(name, data)`.
 * Every method is checked against the permissions in the extension manifest.
 *
 * The JS side ([API_JS], served as `/__osmand/api.js`) wraps it into promises: `await osmand.getMap()`.
 */
class WebExtensionCalls(
	private val host: WebExtensionFragment,
	private val extension: WebExtension
) {

	private val app = host.app
	private val handler = Handler(Looper.getMainLooper())
	/** Rasterising off the main thread; single-threaded so renders queue. */
	private val renderExecutor = Executors.newSingleThreadExecutor { r ->
		Thread(r, "ext-rasterize")
	}
	private val closed = AtomicBoolean(false)

	private fun outputTimestamp(): String =
		SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

	private val prefs: SharedPreferences
		get() = app.getSharedPreferences("webext_${extension.id}", Context.MODE_PRIVATE)

	private val exportDir: File
		get() = app.getAppPath("exports/${extension.id}").also { it.mkdirs() }

	@JavascriptInterface
	fun apiVersion(): String = WebExtension.API_VERSION.toString()

	/** Stops accepting work and releases the worker with the fragment view. */
	fun close() {
		if (closed.compareAndSet(false, true)) {
			handler.removeCallbacksAndMessages(null)
			renderExecutor.shutdownNow().forEach { (it as? RenderTask)?.discard() }
		}
	}

	private fun executeRender(onDiscard: (() -> Unit)? = null, task: () -> Unit): Boolean {
		if (closed.get()) {
			onDiscard?.invoke()
			return false
		}
		return try {
			renderExecutor.execute(RenderTask(task, onDiscard))
			true
		} catch (_: RejectedExecutionException) {
			// close() won the race with this submission.
			onDiscard?.invoke()
			false
		}
	}

	private class RenderTask(
		private val task: () -> Unit,
		private val onDiscard: (() -> Unit)?
	) : Runnable {
		private val started = AtomicBoolean(false)

		override fun run() {
			if (started.compareAndSet(false, true)) task()
		}

		fun discard() {
			if (started.compareAndSet(false, true)) onDiscard?.invoke()
		}
	}

	@JavascriptInterface
	fun call(method: String, argsJson: String?, callId: String) {
		if (closed.get()) return
		// JS bridge thread -> UI thread; every answer is asynchronous.
		handler.post {
			if (closed.get()) return@post
			try {
					val args = if (argsJson.isNullOrEmpty()) JSONObject() else JSONObject(argsJson)
					dispatch(method, args, callId)
				} catch (e: Exception) {
					LOG.error("Extension call $method failed", e)
					host.resolve(callId, null, e.message.toString())
				}
			}
		}

	private fun dispatch(method: String, a: JSONObject, id: String) {
		when (method) {
			"getMap" -> if (check(WebExtension.PERM_MAP_READ, id)) host.resolve(id, host.getMapState(), null)
			"setMap" -> if (check(WebExtension.PERM_MAP_CONTROL, id)) {
				host.mapView?.let { mapView ->
					if (a.has("zoom")) mapView.setIntZoom(a.getDouble("zoom").roundToInt())
					if (a.has("rotate")) mapView.setRotate(a.getDouble("rotate").toFloat(), true)
					if (a.has("lat") && a.has("lon")) mapView.setLatLon(a.getDouble("lat"), a.getDouble("lon"))
					mapView.refreshMap()
				}
				host.resolve(id, true, null)
			}
			"setOverlay" -> if (check(WebExtension.PERM_MAP_OVERLAY, id)) {
				host.overlayLayer?.let { layer ->
					layer.setShapes(a)
					host.mapView?.refreshMap()
				}
				host.resolve(id, true, null)
			}
			"renderMap" -> if (check(WebExtension.PERM_MAP_RENDER, id)) renderMap(a, id)
			"saveFile" -> if (check(WebExtension.PERM_FILES, id)) {
				saveFile(a, id)
			}
			"rasterize" -> if (check(WebExtension.PERM_FILES, id)) {
				rasterize(a, id)
			}
			"printImage" -> if (check(WebExtension.PERM_FILES, id)) {
				printImage(a, id)
			}
			"viewImage" -> if (check(WebExtension.PERM_FILES, id)) {
				viewImage(a, id)
			}
			"share" -> if (check(WebExtension.PERM_FILES, id)) share(a, id)
			"print" -> if (check(WebExtension.PERM_PRINT, id)) {
				host.print(a.optString("title", extension.name))
				host.resolve(id, true, null)
			}
			"declination" -> {
				val field = GeomagneticField(a.getDouble("lat").toFloat(), a.getDouble("lon").toFloat(),
					0f, System.currentTimeMillis())
				host.resolve(id, field.declination.toDouble(), null)
			}
			"getTheme" -> host.resolve(id, theme(), null)
			"storageGet" -> host.resolve(id, prefs.getString(a.getString("key"), null), null)
			"storageSet" -> {
				val value = if (a.isNull("value")) null else a.getString("value")
				prefs.edit().putString(a.getString("key"), value).apply()
				host.resolve(id, true, null)
			}
			"toast" -> {
				app.showShortToastMessage(a.optString("text"))
				host.resolve(id, true, null)
			}
			"setPanel" -> {
				host.setPanelHeight(a.optDouble("height", extension.panelHeight.toDouble()).toFloat())
				host.resolve(id, true, null)
			}
			"close" -> {
				host.resolve(id, true, null)
				host.dismiss()
			}
			else -> host.resolve(id, null, "unknown method $method")
		}
	}

	private fun check(permission: String, id: String): Boolean {
		if (extension.hasPermission(permission)) {
			return true
		}
		host.resolve(id, null, "permission '$permission' is not declared in manifest.json")
		return false
	}

	private fun renderMap(a: JSONObject, id: String) {
		val name = "render_${outputTimestamp()}_${outputCounter.incrementAndGet()}.png"
		val out = File(host.outDir, name)
		// {terrain: {...}} switches to the v2 GL backend (terrain + georef corners).
		val terrain = a.optJSONObject("terrain")
		if (terrain != null) {
			renderMapTerrain(a, terrain, out, id)
			return
		}
		val density = a.optDouble("density", 2.0).toFloat()
		val mapDensity = a.optDouble("mapDensity", density.toDouble()).toFloat()
		OffscreenMapRenderer(app).render(
			a.getDouble("north"), a.getDouble("south"), a.getDouble("west"), a.getDouble("east"),
			a.getInt("width"), a.getInt("height"), density, mapDensity, out
		) { result, error ->
			host.resolve(id, result?.put("url", "${WebExtensionFragment.OUT_PATH}$name"), error)
		}
	}

	/**
	 * v2 terrain render through the core OpenGL engine: the box is rasterized
	 * with terrain exaggeration and shadows (the live map's elevation stack),
	 * and the result carries the true lat/lon of the raster corners (raycast
	 * georef) so the extension can compose exact-gridded sheets.
	 *
	 * The raster covers exactly the requested box at `width × height` px — the
	 * caller owns any overscan margin (the print pipeline's box is already
	 * 1.1× the map frame), and passes the frame itself as `frameWidth`/
	 * `frameHeight` for the capture gate.
	 *
	 * Options: `{north, south, west, east, width, height, renderDpi?}`,
	 * `frameWidth?`/`frameHeight?` (map frame inside the raster, meters —
	 * defaults to the full box), `symbolsScale?` (label size override),
	 * `spherical?` (default true), `terrain?`: `{exaggeration?,
	 * shadows? (0-100), disabled?}` — omitted fields follow the app's
	 * terrain settings.
	 */
	/**
	 * Bridges the renderer's stage/tile reports to the extension's
	 * `osmand.on('render-progress', …)` listeners: `{text}` for stage
	 * changes, `{done,total,activity?}` for tile progress, `{reset}` to
	 * clear the tile dimension between stages.
	 */
	private fun terrainProgressListener(): TerrainOffscreenRenderer.ProgressListener {
		var activity: String? = null
		return object : TerrainOffscreenRenderer.ProgressListener {
			override fun onProgress(message: String) {
				host.emitEvent("render-progress", JSONObject().put("text", message))
			}

			override fun onTileProgress(done: Int, total: Int) {
				val data = JSONObject()
				if (done < 0) data.put("reset", true) else data.put("done", done).put("total", total)
				activity?.let { data.put("activity", it) }
				host.emitEvent("render-progress", data)
			}

			override fun onActivity(a: String?) {
				activity = a
				if (a != null) host.emitEvent("render-progress", JSONObject().put("activity", a))
			}
		}
	}

	private fun renderMapTerrain(a: JSONObject, terrain: JSONObject, out: File, id: String) {
		val north = a.getDouble("north")
		val south = a.getDouble("south")
		val west = a.getDouble("west")
		val east = a.getDouble("east")
		val widthPx = a.getInt("width")
		val heightPx = a.getInt("height")
		if (widthPx <= 0 || heightPx <= 0 || east <= west || north <= south) {
			host.resolve(id, null, "bad box or size")
			return
		}
		val centerLat = (north + south) / 2.0
		val centerLon = (west + east) / 2.0
		val widthMeters = MapUtils.getDistance(centerLat, west, centerLat, east)
		val heightMeters = MapUtils.getDistance(north, centerLon, south, centerLon)
		val options = TerrainOffscreenRenderer.TerrainOptions(
			terrain.optDouble("exaggeration", Double.NaN).takeUnless { it.isNaN() }?.toFloat(),
			terrain.optDouble("shadows", Double.NaN).takeUnless { it.isNaN() }?.toFloat(),
			terrain.optBoolean("disabled", false)
		)
		val request = TerrainOffscreenRenderer.Request(
			LatLon(centerLat, centerLon), widthMeters, heightMeters, widthPx, heightPx,
			a.optBoolean("spherical", true)
		)
		val renderDpi = a.optDouble("renderDpi", STYLE_DPI).coerceIn(1.0, MAX_RENDER_DPI)
		// Style anchor (identical to the native print pipeline): the style is
		// laid out for the 300 DPI reference view, so a finer raster is pure
		// supersampling — presentationScale — while the camera keeps the
		// 300 DPI detail level. Without the anchor the dpi-derived zoom climbs
		// one integer level per DPI doubling, dragging in the z+1 symbol
		// payload that never settles on large viewports (A3@600dpi).
		val presentationScale = (renderDpi / STYLE_DPI).toFloat()
		request.presentationScale = presentationScale
		request.initialFractionalZoom = request.targetFractionalZoom()
				- Math.log(presentationScale.toDouble()) / Math.log(2.0)
		request.frameWidthMeters = a.optDouble("frameWidth", widthMeters)
		request.frameHeightMeters = a.optDouble("frameHeight", heightMeters)
		request.symbolsScale = a.optDouble("symbolsScale", 1.0).toFloat()
		request.terrain = options
		val start = System.currentTimeMillis()
		TerrainOffscreenRenderer(app, request, terrainProgressListener(), { result ->
			if (closed.get()) {
				result?.bitmap?.recycle()
				return@TerrainOffscreenRenderer
			}
			// Heavy IO (PNG encode of a 200 MB raster) must not run on the
			// UI thread; resolve()/js() re-posts to the main looper.
			executeRender(onDiscard = {
				result?.bitmap?.recycle()
			}) {
				if (result == null) {
					host.resolve(id, null, "terrain render failed " +
							"(interrupted, exceeds the memory budget, or no verified capture)")
					return@executeRender
				}
				if (closed.get() || Thread.currentThread().isInterrupted) {
					result.bitmap.recycle()
					return@executeRender
				}
				try {
					try {
						FileOutputStream(out).use { result.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
					} finally {
						// The 200 MB-scale raster is dead once encoded — free it now,
						// not at the next GC, or the following print's read-back
						// buffer allocation OOMs on the crowded heap.
						result.bitmap.recycle()
					}
					if (closed.get()) return@executeRender
					val g = result.georef
					val corners = JSONArray()
						.put(cornerLatLon(g.topLeft))
						.put(cornerLatLon(g.topRight))
						.put(cornerLatLon(g.bottomRight))
						.put(cornerLatLon(g.bottomLeft))
					val json = JSONObject()
						.put("width", g.widthPx)
						.put("height", g.heightPx)
						.put("corners", corners)
						.put("ms", System.currentTimeMillis() - start)
						.put("url", "${WebExtensionFragment.OUT_PATH}${out.name}")
					host.resolve(id, json, null)
				} catch (e: Exception) {
					LOG.error("Failed to save terrain render", e)
					host.resolve(id, null, e.message)
				}
			}
		}, BooleanSupplier { closed.get() }).start()
	}

	private fun cornerLatLon(point: LatLon): JSONObject =
		JSONObject().put("lat", point.latitude).put("lon", point.longitude)

	/**
	 * The app's UI palette, so an extension can style itself exactly like
	 * OsmAnd (light/dark theme + the user's accent colour). Values mirror
	 * what OsmAnd settings screens use.
	 */
	private fun theme(): JSONObject {
		val nightMode = app.daynightHelper.isNightMode(app.settings.applicationMode, ThemeUsageContext.APP)
		return JSONObject()
			.put("night", nightMode)
			.put("accent", colorString(ColorUtilities.getActiveColor(app, nightMode)))
			.put("accentSecondary", colorString(ColorUtilities.getSecondaryActiveColor(app, nightMode)))
			.put("text", colorString(ColorUtilities.getPrimaryTextColor(app, nightMode)))
			.put("textSecondary", colorString(ColorUtilities.getSecondaryTextColor(app, nightMode)))
			.put("background", colorString(ColorUtilities.getActivityBgColor(app, nightMode)))
			.put("surface", colorString(ColorUtilities.getCardAndListBackgroundColor(app, nightMode)))
			.put("divider", colorString(ColorUtilities.getDividerColor(app, nightMode)))
	}

	/** Android ARGB -> CSS hex: opaque as #RRGGBB, translucent as #RRGGBBAA. */
	private fun colorString(color: Int): String {
		val alpha = (color ushr 24) and 0xFF
		val rgb = "%06X".format(color and 0xFFFFFF)
		return if (alpha == 0xFF) "#$rgb" else "#$rgb${"%02X".format(alpha)}"
	}

	private fun share(a: JSONObject, id: String) {
		val mime = a.optString("mime", "application/octet-stream")
		val uri: Uri
		val name: String
		val savedUri = a.optString("uri", "")
		if (savedUri.isNotEmpty()) {
			uri = Uri.parse(savedUri)
			name = uri.lastPathSegment ?: "shared"
		} else {
			val file = File(a.getString("path"))
			// Both the exports dir and the rasterisation out dir are
			// private app-owned storage the extension may share from.
			val allowed = listOf(exportDir, host.outDir).any {
				file.canonicalPath.startsWith(it.canonicalPath + File.separator)
			}
			if (!allowed) {
				host.resolve(id, null, "only files saved by this extension can be shared")
				return
			}
			uri = AndroidUtils.getUriForFile(app, file)
			name = file.name
		}
		val intent = Intent(Intent.ACTION_SEND)
			.setType(mime)
			.putExtra(Intent.EXTRA_STREAM, uri)
			.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
		host.requireActivity().startActivity(Intent.createChooser(intent, name))
		host.resolve(id, true, null)
	}

	/** Opens a generated image in the system viewer with read access through FileProvider. */
	private fun viewImage(a: JSONObject, id: String) {
		try {
			val file = File(a.getString("path")).canonicalFile
			val root = host.outDir.canonicalPath + File.separator
			if (!file.path.startsWith(root) || !file.isFile) {
				host.resolve(id, null, "only files generated by this extension can be viewed")
				return
			}
			val uri = AndroidUtils.getUriForFile(app, file)
			val intent = Intent(Intent.ACTION_VIEW)
				.setDataAndType(uri, a.optString("mime", "image/png"))
				.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
			host.requireActivity().startActivity(intent)
			host.resolve(id, true, null)
		} catch (e: Exception) {
			LOG.error("viewImage failed", e)
			host.resolve(id, null, e.message.toString())
		}
	}

	/** `{fromPath}` reads an already-generated out file; `{text}`, `{base64}`
	 *  or `{dataUrl}` decode inline payloads. */
	private fun payloadBytes(a: JSONObject): ByteArray = when {
		a.has("fromPath") -> {
			val file = File(a.getString("fromPath"))
			val allowed = listOf(exportDir, host.outDir).any {
				file.canonicalPath.startsWith(it.canonicalPath + File.separator)
			}
			if (!allowed) throw SecurityException("only files generated by this extension can be read")
			file.readBytes()
		}
		a.has("text") -> a.getString("text").toByteArray(Charsets.UTF_8)
		a.has("base64") -> Base64.decode(a.getString("base64"), Base64.DEFAULT)
		else -> a.getString("dataUrl").substringAfter(',').let { Base64.decode(it, Base64.DEFAULT) }
	}

	/**
	 * `{name, text}`, `{name, base64}` or `{name, dataUrl}` — saved into
	 * the public `DCIM/OsmAnd` folder through MediaStore (scoped storage);
	 * falls back to the app's exports dir when MediaStore is unavailable.
	 * Resolves `{path,size}` for a real file or `{uri,size}` for a
	 * MediaStore entry. An existing file with the same name is offered
	 * replace/rename/cancel; cancelling resolves `{cancelled:true}`.
	 */
	private fun sanitizeFileName(rawName: String): String {
		val safe = rawName.trim()
			.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F\\u007F]+"), "_")
			.replace(Regex("\\s+"), " ")
			.replace(Regex("\\s*_\\s*"), "_")
			.replace(Regex("_+"), "_")
			.replace(Regex("^[\\s._]+|[\\s._]+$"), "")
		return safe.ifEmpty { "file" }
	}

	private fun saveFile(a: JSONObject, id: String) {
		val name = sanitizeFileName(a.getString("name"))
		val data = payloadBytes(a)
		if (!destinationFileExists(name)) {
			doSaveFile(name, data, id)
			return
		}
		// Overwriting a previous export must never happen silently.
		val activity = host.requireActivity()
		val nightMode = app.daynightHelper.isNightMode(app.settings.applicationMode, ThemeUsageContext.APP)
		val builder = AlertDialog.Builder(UiUtilities.getThemedContext(activity, nightMode))
			.setMessage(app.getString(R.string.file_already_exists_description, name))
			.setPositiveButton(R.string.shared_string_replace) { _, _ ->
				deleteExistingFile(name)
				doSaveFile(name, data, id)
			}
			.setNeutralButton(R.string.shared_string_rename) { _, _ ->
				doSaveFile(uniqueFileName(name), data, id)
			}
			.setNegativeButton(R.string.shared_string_cancel) { _, _ ->
				host.resolve(id, JSONObject().put("cancelled", true), null)
			}
			.setOnCancelListener {
				host.resolve(id, JSONObject().put("cancelled", true), null)
			}
		builder.show()
	}

	/**
	 * `{svg, width, height, paperWidthMm, basemap?, frame?}` — renders the
	 * inline SVG with the native AndroidSVG engine (exact viewBox
	 * scaling/clipping) on a worker thread and saves a timestamped PNG into
	 * the extension out dir; resolves `{path,width,height}`. Save, share and
	 * view work from this raster.
	 */
	private fun rasterize(a: JSONObject, id: String) {
		executeRender { renderRaster(a, id) }
	}

	private fun renderRaster(a: JSONObject, id: String) {
		val finalFile = File(host.outDir,
			"sheet_${outputTimestamp()}_${outputCounter.incrementAndGet()}.png")
		val tempFile = File(host.outDir, finalFile.name + ".tmp")
		try {
			val w = a.optInt("width", 2480).coerceIn(200, 16000)
			val h = a.optInt("height", 3508).coerceIn(200, 40000)
			val paperWmm = a.optDouble("paperWidthMm", 0.0)
			if (paperWmm <= 0.0) throw IllegalArgumentException("paperWidthMm is required")
			val pxPerMm = w / paperWmm
			val svg = SVG.getFromInputStream(
				java.io.ByteArrayInputStream(a.getString("svg").toByteArray(Charsets.UTF_8)))
			// The SVG arrives without the basemap <image>: each strip is
			// rendered vector-only, and the exact raster region under it is
			// region-decoded from the basemap file and composited beneath
			// (no full decode, no downsampling, flat memory).
			val basemap = a.optJSONObject("basemap")
			val layer = basemap?.let { bm ->
				val rawPath = bm.getString("path")
				if (rawPath.isEmpty()) throw IOException("basemap path is required")
				val relative = rawPath.removePrefix("/__osmand/out/").removePrefix("/")
				val rasterFile = File(host.outDir, relative).canonicalFile
				if (!rasterFile.path.startsWith(host.outDir.canonicalPath + File.separator)) {
					throw SecurityException("basemap must be inside the extension output directory")
				}
				if (!rasterFile.isFile) throw IOException("basemap not found: $relative")
				val bx = bm.getDouble("x")
				val by = bm.getDouble("y")
				val bw = bm.getDouble("w")
				val bh = bm.getDouble("h")
				if (!bx.isFinite() || !by.isFinite() || !bw.isFinite() || !bh.isFinite()
					|| bw <= 0.0 || bh <= 0.0) {
					throw IllegalArgumentException("basemap placement must be finite and positive")
				}
				val paperHmm = h / pxPerMm
				val frame = a.optJSONObject("frame")
				val fx = frame?.optDouble("x", 0.0) ?: 0.0
				val fy = frame?.optDouble("y", 0.0) ?: 0.0
				val fw = frame?.optDouble("w", paperWmm) ?: paperWmm
				val fh = frame?.optDouble("h", paperHmm) ?: paperHmm
				if (!fx.isFinite() || !fy.isFinite() || !fw.isFinite() || !fh.isFinite()
					|| fw <= 0.0 || fh <= 0.0) {
					throw IllegalArgumentException("frame must be finite and positive")
				}
				val ix0 = maxOf(bx, fx, 0.0)
				val iy0 = maxOf(by, fy, 0.0)
				val ix1 = minOf(bx + bw, fx + fw, paperWmm)
				val iy1 = minOf(by + bh, fy + fh, paperHmm)
				if (ix1 <= ix0 || iy1 <= iy0) {
					throw IllegalArgumentException("basemap does not intersect the printed frame")
				}
				BasemapLayer(
					rasterFile, bx, by, bw, bh, fx, fy, fw, fh, pxPerMm, w)
			}
			writePngTiled(tempFile, svg, w, h, layer, pxPerMm)
			if (layer != null && !layer.drewAny) {
				throw IOException("basemap did not render any pixels")
			}
			if (Thread.currentThread().isInterrupted) throw InterruptedException("rasterization interrupted")
			if (!tempFile.renameTo(finalFile)) throw IOException("cannot finalize raster ${finalFile.name}")
			host.resolve(id, JSONObject().put("path", finalFile.absolutePath)
				.put("width", w).put("height", h), null)
		} catch (e: Exception) {
			tempFile.delete()
			finalFile.delete()
			LOG.error("rasterize failed", e)
			host.resolve(id, null, e.message.toString())
		}
	}

	/** The basemap raster, read region by region at full resolution:
	 *  no full decode, no downsampling. Each strip computes the exact
	 *  source rectangle from the placement (in paper millimetres) and
	 *  composites it beneath the vector overlay. */
	private inner class BasemapLayer(
		file: File,
		xMm: Double, yMm: Double,
		wMm: Double, hMm: Double,
		frameXMm: Double, frameYMm: Double,
		frameWMm: Double, frameHMm: Double,
		private val pxPerMm: Double,
		private val wOutPx: Int
	) {
		private val decoder = BitmapRegionDecoder.newInstance(file.absolutePath, false)
		private val srcW = decoder.width
		private val srcH = decoder.height
		private val dx0 = xMm * pxPerMm
		private val dy0 = yMm * pxPerMm
		private val dx1 = dx0 + wMm * pxPerMm
		private val dy1 = dy0 + hMm * pxPerMm
		private val fx0 = frameXMm * pxPerMm
		private val fy0 = frameYMm * pxPerMm
		private val fx1 = fx0 + frameWMm * pxPerMm
		private val fy1 = fy0 + frameHMm * pxPerMm
		var drewAny = false
			private set

		/** Draws the basemap part of the strip [yTopPx, yTopPx + tileH). */
		fun drawTile(canvas: Canvas, yTopPx: Double, tileH: Int) {
			val ix0 = maxOf(dx0, fx0, 0.0)
			val iy0 = maxOf(dy0, fy0, yTopPx)
			val ix1 = minOf(dx1, fx1, wOutPx.toDouble())
			val iy1 = minOf(dy1, fy1, yTopPx + tileH)
			if (ix1 <= ix0 || iy1 <= iy0) return
			val sx0 = ((ix0 - dx0) / (dx1 - dx0) * srcW).roundToInt().coerceIn(0, srcW)
			val sy0 = ((iy0 - dy0) / (dy1 - dy0) * srcH).roundToInt().coerceIn(0, srcH)
			val sx1 = ((ix1 - dx0) / (dx1 - dx0) * srcW).roundToInt().coerceIn(0, srcW)
			val sy1 = ((iy1 - dy0) / (dy1 - dy0) * srcH).roundToInt().coerceIn(0, srcH)
			if (sx1 <= sx0 || sy1 <= sy0) return
			val region = decoder.decodeRegion(Rect(sx0, sy0, sx1, sy1), null)
				?: throw IOException("cannot decode basemap region")
			try {
				canvas.drawBitmap(region, null,
					RectF(ix0.toFloat(), (iy0 - yTopPx).toFloat(), ix1.toFloat(), (iy1 - yTopPx).toFloat()), null)
				drewAny = true
			} finally {
				region.recycle()
			}
		}

		fun release() {
			decoder.recycle()
		}
	}
	/** Renders the SVG in horizontal strips into a PNG file: every strip
	 *  draws white, then the basemap strip (region-decoded), then the
	 *  vector overlay, and is deflated straight into the output stream
	 *  (8-bit RGB) — memory stays flat for any paper size or dpi. */
	private fun writePngTiled(
		file: File, svg: SVG, w: Int, h: Int,
		layer: BasemapLayer?, pxPerMm: Double
	) {
		svg.setDocumentWidth(w.toFloat())
		svg.setDocumentHeight(h.toFloat())
		val tileH = (2_000_000 / w).coerceIn(64, 512)
		val pixels = IntArray(w * min(tileH, h))
		val crc = CRC32()
		val deflater = Deflater()
		val defBuf = ByteArray(64 * 1024)
		val row = ByteArray(1 + w * 3)
		try {
			file.outputStream().buffered().use { out ->
				out.write(PNG_SIGNATURE)
				val ihdr = ByteArray(13)
				be32(ihdr, 0, w)
				be32(ihdr, 4, h)
				ihdr[8] = 8 // bit depth
				ihdr[9] = 2 // colour type: truecolour RGB
				writePngChunk(out, "IHDR", ihdr, 0, ihdr.size, crc)
				var y = 0
				while (y < h) {
					if (Thread.currentThread().isInterrupted) throw InterruptedException("rasterization interrupted")
					val th = min(tileH, h - y)
					val strip = Bitmap.createBitmap(w, th, Bitmap.Config.ARGB_8888)
					try {
						val canvas = Canvas(strip)
						canvas.drawColor(Color.WHITE)
						layer?.drawTile(canvas, y.toDouble(), th)
						canvas.save()
						canvas.translate(0f, -y.toFloat())
						svg.renderToCanvas(canvas)
						canvas.restore()
						strip.getPixels(pixels, 0, w, 0, 0, w, th)
					} finally {
						// Recycle on the exception path too (SVG render errors).
						strip.recycle()
					}
					for (r in 0 until th) {
						if (Thread.currentThread().isInterrupted) throw InterruptedException("rasterization interrupted")
						row[0] = 0 // filter: None
						var o = 1
						var off = r * w
						for (x in 0 until w) {
							val p = pixels[off + x]
							row[o++] = (p shr 16).toByte()
							row[o++] = (p shr 8).toByte()
							row[o++] = p.toByte()
						}
						deflater.setInput(row)
						while (!deflater.needsInput()) {
							val n = deflater.deflate(defBuf)
							if (n <= 0) break
							writePngChunk(out, "IDAT", defBuf, 0, n, crc)
						}
					}
					y += th
				}
				deflater.finish()
				while (!deflater.finished()) {
					val n = deflater.deflate(defBuf)
					if (n <= 0) break
					writePngChunk(out, "IDAT", defBuf, 0, n, crc)
				}
				writePngChunk(out, "IEND", ByteArray(0), 0, 0, crc)
			}
		} finally {
			// Native resources must be freed on the exception path too.
			deflater.end()
			layer?.release()
		}
	}
	private fun be32(buf: ByteArray, off: Int, v: Int) {
		buf[off] = (v ushr 24).toByte()
		buf[off + 1] = (v ushr 16).toByte()
		buf[off + 2] = (v ushr 8).toByte()
		buf[off + 3] = v.toByte()
	}

	private fun writePngChunk(
		out: java.io.OutputStream, type: String, data: ByteArray, off: Int, len: Int, crc: CRC32
	) {
		val lenBytes = ByteArray(4)
		be32(lenBytes, 0, len)
		out.write(lenBytes)
		val typeBytes = type.toByteArray(Charsets.US_ASCII)
		out.write(typeBytes)
		out.write(data, off, len)
		crc.reset()
		crc.update(typeBytes)
		crc.update(data, off, len)
		val crcBytes = ByteArray(4)
		be32(crcBytes, 0, crc.value.toInt())
		out.write(crcBytes)
	}

	/** `{path, jobName}` — prints the raster through the Android print
	 *  framework: the PNG is fitted onto the chosen paper as a one-page PDF. */
	private fun printImage(a: JSONObject, id: String) {
		try {
			val file = File(a.getString("path"))
			if (!file.canonicalPath.startsWith(host.outDir.canonicalPath + File.separator)) {
				host.resolve(id, null, "only files generated by this extension can be printed")
				return
			}
			val jobName = a.optString("jobName", extension.name)
			val printManager = host.requireActivity()
				.getSystemService(Context.PRINT_SERVICE) as PrintManager
			printManager.print(jobName, ImagePrintDocumentAdapter(file), null)
			host.resolve(id, true, null)
		} catch (e: Exception) {
			LOG.error("printImage failed", e)
			host.resolve(id, null, e.message.toString())
		}
	}

	/** Writes `data` as `name` and resolves the call with the saved location. */
	private fun doSaveFile(name: String, data: ByteArray, id: String) {
		val result = JSONObject().put("size", data.size)
		if (Build.VERSION.SDK_INT >= 29) {
		try {
				val mime = mimeType(name)
				// MediaStore.Files only allows Download/Documents for generic
				// files; image/* entries may live in DCIM/OsmAnd via Images.
				val image = mime.startsWith("image/")
				val values = ContentValues().apply {
					put(MediaStore.MediaColumns.DISPLAY_NAME, name)
					put(MediaStore.MediaColumns.MIME_TYPE, mime)
					put(MediaStore.MediaColumns.RELATIVE_PATH, mediaStoreDir(image))
					put(MediaStore.MediaColumns.IS_PENDING, 1)
				}
				val uri = app.contentResolver.insert(mediaCollection(image), values)
				if (uri != null) {
					app.contentResolver.openOutputStream(uri)?.use { it.write(data) }
					values.clear()
					values.put(MediaStore.MediaColumns.IS_PENDING, 0)
					app.contentResolver.update(uri, values, null, null)
					host.resolve(id, result.put("uri", uri.toString()), null)
					return
				}
			} catch (e: Exception) {
				LOG.warn("MediaStore save failed, falling back to the app dir", e)
			}
		}
		val file = File(exportDir, name).also { it.writeBytes(data) }
		host.resolve(id, result.put("path", file.absolutePath), null)
	}

	/** Whether `name` already exists at the save destination. */
	private fun destinationFileExists(name: String): Boolean {
		val image = mimeType(name).startsWith("image/")
		if (Build.VERSION.SDK_INT >= 29) {
		try {
				app.contentResolver.query(
					mediaCollection(image),
					arrayOf(MediaStore.MediaColumns._ID),
					"_display_name=? AND relative_path LIKE ?",
					arrayOf(name, mediaStoreDir(image) + "%"), null
				)?.use { cursor ->
					if (cursor.moveToFirst()) return true
				}
			} catch (e: Exception) {
				LOG.warn("MediaStore lookup failed, falling back to the app dir", e)
			}
		}
		return File(exportDir, name).exists()
	}

	/** Removes a previous MediaStore entry so the replacement keeps its name. */
	private fun deleteExistingFile(name: String) {
		val image = mimeType(name).startsWith("image/")
		if (Build.VERSION.SDK_INT >= 29) {
		try {
				app.contentResolver.delete(mediaCollection(image),
					"_display_name=? AND relative_path LIKE ?",
					arrayOf(name, mediaStoreDir(image) + "%"))
			} catch (e: Exception) {
				// best effort: the save below still works
			}
		}
	}

	/** `sheet (3).svg`-style first free name for the rename option. */
	private fun uniqueFileName(name: String): String {
		val dot = name.lastIndexOf('.')
		val base = if (dot > 0) name.substring(0, dot) else name
		val ext = if (dot > 0) name.substring(dot) else ""
		var n = 1
		while (destinationFileExists("$base ($n)$ext")) {
			n++
		}
		return "$base ($n)$ext"
	}

	private fun mediaStoreDir(image: Boolean): String =
		if (image) "DCIM/OsmAnd" else "Download/OsmAnd"

	private fun mediaCollection(image: Boolean): Uri =
		if (image)
			MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
		else
			MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

	private fun mimeType(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
		"svg" -> "image/svg+xml"
		"html" -> "text/html"
		"png" -> "image/png"
		"jpg", "jpeg" -> "image/jpeg"
		"json" -> "application/json"
		else -> "application/octet-stream"
	}

	companion object {
		private val LOG = PlatformUtil.getLog(WebExtensionCalls::class.java)
		private val outputCounter = AtomicInteger()

		const val JS_INTERFACE = "OsmAndHost"
		/** DPI the map style is laid out for — the anchor of the print presentation. */
		private const val STYLE_DPI = 300.0
		/**
		 * Raster DPI cap: finer prints keep the vector grid/text sharp, the
		 * embedded basemap is rendered at this cap because a full-resolution
		 * offscreen bitmap exceeds the device memory budget (A4@1200dpi ARGB
		 * alone is ~556 MB).
		 */
		private const val MAX_RENDER_DPI = 600.0
		private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

		val API_JS = """
			(function () {
			  const pending = {};
			  const listeners = {};
			  let seq = 0;
			  function call(method, args) {
			    return new Promise((resolve, reject) => {
			      const id = 'c' + (++seq);
			      pending[id] = { resolve, reject };
			      OsmAndHost.call(method, JSON.stringify(args || {}), id);
			    });
			  }
			  window.osmand = {
			    apiVersion: Number(OsmAndHost.apiVersion()),
			    call,
			    getMap: () => call('getMap'),
			    setMap: (a) => call('setMap', a),
			    setOverlay: (a) => call('setOverlay', a),
			    renderMap: (a) => call('renderMap', a),
			    saveFile: (a) => call('saveFile', a),
			    rasterize: (a) => call('rasterize', a),
			    printImage: (a) => call('printImage', a),
			    viewImage: (a) => call('viewImage', a),
			    share: (a) => call('share', a),
			    print: (a) => call('print', a),
			    declination: (a) => call('declination', a),
			    getTheme: () => call('getTheme'),
			    toast: (text) => call('toast', { text }),
			    setPanel: (a) => call('setPanel', a),
			    close: () => call('close'),
			    storage: {
			      get: (key) => call('storageGet', { key }),
			      set: (key, value) => call('storageSet', { key, value })
			    },
			    on: (event, fn) => { (listeners[event] = listeners[event] || []).push(fn); },
			    _resolve: (id, r) => {
			      const p = pending[id];
			      if (!p) return;
			      delete pending[id];
			      if (r.error) p.reject(new Error(r.error)); else p.resolve(r.result);
			    },
			    _emit: (event, data) => { (listeners[event] || []).forEach((fn) => { try { fn(data); } catch (e) { console.error(e); } }); }
			  };
			})();
		""".trimIndent()
	}
}

/** Prints a raster image as a one-page PDF through the Android print
 *  framework: the bitmap is fitted (contain, centred) onto the paper the
 *  user picks in the print dialog. */
	private class ImagePrintDocumentAdapter(
		private val file: File
	) : PrintDocumentAdapter() {

		@Volatile
		private var layoutAttributes: PrintAttributes? = null

		override fun onLayout(
			oldAttributes: PrintAttributes?,
			newAttributes: PrintAttributes?,
			cancellationSignal: CancellationSignal?,
			callback: LayoutResultCallback,
			extras: android.os.Bundle?
		) {
			if (cancellationSignal?.isCanceled == true) {
				callback.onLayoutCancelled()
				return
			}
			layoutAttributes = newAttributes
			val info = PrintDocumentInfo.Builder(file.name)
				.setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
				.setPageCount(1)
				.build()
			callback.onLayoutFinished(info, newAttributes != oldAttributes)
		}

		override fun onWrite(
			pages: Array<out PageRange>,
			destination: ParcelFileDescriptor,
			cancellationSignal: CancellationSignal?,
			callback: WriteResultCallback
		) {
			if (cancellationSignal?.isCanceled == true) {
				callback.onWriteCancelled()
				return
			}
			try {
				// Print at up to ~12M pixels: a 600 dpi A4 raster is 139 MB
				// decoded, far beyond what the PDF page needs.
				val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
				BitmapFactory.decodeFile(file.absolutePath, bounds)
				var sample = 1
				while ((bounds.outWidth / sample).toLong() * (bounds.outHeight / sample) > 12_000_000L) {
					sample *= 2
				}
				val bitmap = BitmapFactory.decodeFile(file.absolutePath,
					BitmapFactory.Options().apply { inSampleSize = sample })
					?: throw IllegalStateException("cannot decode ${file.name}")
				val media = layoutAttributes?.mediaSize ?: PrintAttributes.MediaSize.ISO_A4
				val size = if (bitmap.width > bitmap.height) media.asLandscape() else media.asPortrait()
				// mils (1/1000 in) -> points (1/72 in)
				val pageW = size.widthMils / 2540f * 72f
				val pageH = size.heightMils / 2540f * 72f
				val pdf = PdfDocument()
				try {
					val page = pdf.startPage(
						PdfDocument.PageInfo.Builder(pageW.toInt(), pageH.toInt(), 1).create())
					val scale = min(pageW / bitmap.width, pageH / bitmap.height)
					val dw = bitmap.width * scale
					val dh = bitmap.height * scale
					val dx = (pageW - dw) / 2f
					val dy = (pageH - dh) / 2f
					page.canvas.drawBitmap(bitmap, null, RectF(dx, dy, dx + dw, dy + dh), null)
					bitmap.recycle()
					pdf.finishPage(page)
					java.io.FileOutputStream(destination.fileDescriptor).use { pdf.writeTo(it) }
				} finally {
					pdf.close()
				}
			callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
		} catch (e: Exception) {
			callback.onWriteFailed(e.message)
		}
	}
}
