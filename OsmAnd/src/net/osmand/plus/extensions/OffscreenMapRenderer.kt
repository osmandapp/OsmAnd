package net.osmand.plus.extensions

import android.graphics.Bitmap
import net.osmand.PlatformUtil
import net.osmand.data.RotatedTileBox
import net.osmand.plus.OsmandApplication
import net.osmand.util.MapUtils
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.floor
import kotlin.math.ln

/**
 * Renders an arbitrary lat/lon box to a PNG with the legacy (v1) renderer, off screen,
 * at any pixel size and density, independent of what the map view shows.
 * Same path as track thumbnails, but the box is exact: the zoom (with its fraction)
 * is chosen so that the west-east span fills the requested width.
 */
class OffscreenMapRenderer(private val app: OsmandApplication) {

	fun interface Callback {
		fun onRendered(result: JSONObject?, error: String?)
	}

	/**
	 * @param density text and icon scale (1 = mdpi; for print use dpi / 160)
	 * @param mapDensity line width scale
	 */
	fun render(
		north: Double, south: Double, west: Double, east: Double, width: Int, height: Int,
		density: Float, mapDensity: Float, out: File, callback: Callback
	) {
		if (width <= 0 || height <= 0 || width > MAX_SIDE || height > MAX_SIDE || east <= west || north <= south) {
			callback.onRendered(null, "bad box or size (max $MAX_SIDE px per side)")
			return
		}
		val x0 = MapUtils.getTileNumberX(0f, west)
		val x1 = MapUtils.getTileNumberX(0f, east)
		val y0 = MapUtils.getTileNumberY(0f, north)
		val y1 = MapUtils.getTileNumberY(0f, south)
		val zoom = ln(width / ((x1 - x0) * 256 * mapDensity)) / ln(2.0)
		val intZoom = floor(zoom).toInt()
		val tileBox = RotatedTileBox.RotatedTileBoxBuilder()
			.setLocation(
				MapUtils.getLatitudeFromTile(0f, (y0 + y1) / 2),
				MapUtils.getLongitudeFromTile(0.0, (x0 + x1) / 2)
			)
			.setZoom(intZoom)
			.setZoomFloatPart(zoom - intZoom)
			.density(density)
			.setMapDensity(mapDensity.toDouble())
			.setPixelDimensions(width, height, 0.5f, 0.5f)
			.build()
		load(tileBox, out, callback, 1)
	}

	private fun load(tileBox: RotatedTileBox, out: File, callback: Callback, attempt: Int) {
		val resourceManager = app.resourceManager
		val renderer = resourceManager.renderer
		val start = System.currentTimeMillis()
		// The legacy renderer has one bitmap: keep the map view from restarting it until we have taken ours.
		resourceManager.setOffscreenRendering(true)
		// The listener runs on the loading thread right after loadMap(), so the renderer bitmap is still ours.
		resourceManager.updateRendererMap(tileBox, { interrupted ->
			if (interrupted) {
				resourceManager.setOffscreenRendering(false)
				if (attempt < MAX_ATTEMPTS) {
					load(tileBox, out, callback, attempt + 1)
				} else {
					app.runInUIThread { callback.onRendered(null, "rendering interrupted") }
				}
				return@updateRendererMap
			}
			try {
				deliver(renderer.bitmap, tileBox, out, start, callback)
			} finally {
				resourceManager.setOffscreenRendering(false)
				app.runInUIThread { app.osmandMap.mapView.refreshMap(true) }
			}
		}, true)
	}

	private fun deliver(bmp: Bitmap?, tileBox: RotatedTileBox, out: File, start: Long, callback: Callback) {
		if (bmp == null || bmp.isRecycled || bmp.width != tileBox.pixWidth || bmp.height != tileBox.pixHeight) {
			app.runInUIThread { callback.onRendered(null, "renderer returned no bitmap") }
			return
		}
		val result = try {
			FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
			val b = tileBox.latLonBounds
			JSONObject()
				.put("width", bmp.width)
				.put("height", bmp.height)
				.put("north", b.top)
				.put("south", b.bottom)
				.put("west", b.left)
				.put("east", b.right)
				.put("zoom", tileBox.zoom + tileBox.zoomFloatPart)
				.put("ms", System.currentTimeMillis() - start)
		} catch (e: Exception) {
			LOG.error("Failed to save render", e)
			app.runInUIThread { callback.onRendered(null, e.message) }
			return
		}
		app.runInUIThread { callback.onRendered(result, null) }
	}

	companion object {
		private val LOG = PlatformUtil.getLog(OffscreenMapRenderer::class.java)
		private const val MAX_SIDE = 4096
		private const val MAX_ATTEMPTS = 3
	}
}
