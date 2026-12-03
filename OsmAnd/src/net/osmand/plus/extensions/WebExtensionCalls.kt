package net.osmand.plus.extensions

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.hardware.GeomagneticField
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.JavascriptInterface
import net.osmand.PlatformUtil
import net.osmand.plus.utils.AndroidUtils
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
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
	private val renderCounter = AtomicInteger()

	private val prefs: SharedPreferences
		get() = app.getSharedPreferences("webext_${extension.id}", Context.MODE_PRIVATE)

	private val exportDir: File
		get() = app.getAppPath("exports/${extension.id}").also { it.mkdirs() }

	@JavascriptInterface
	fun apiVersion(): String = WebExtension.API_VERSION.toString()

	@JavascriptInterface
	fun call(method: String, argsJson: String?, callId: String) {
		// JS bridge thread -> UI thread; every answer is asynchronous.
		handler.post {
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
				val file = saveFile(a)
				host.resolve(id, JSONObject().put("path", file.absolutePath).put("size", file.length()), null)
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
		val density = a.optDouble("density", 2.0).toFloat()
		val mapDensity = a.optDouble("mapDensity", density.toDouble()).toFloat()
		val name = "render_${renderCounter.incrementAndGet()}.png"
		OffscreenMapRenderer(app).render(
			a.getDouble("north"), a.getDouble("south"), a.getDouble("west"), a.getDouble("east"),
			a.getInt("width"), a.getInt("height"), density, mapDensity, File(host.outDir, name)
		) { result, error ->
			host.resolve(id, result?.put("url", "${WebExtensionFragment.OUT_PATH}$name"), error)
		}
	}

	private fun share(a: JSONObject, id: String) {
		val file = File(a.getString("path"))
		if (!file.canonicalPath.startsWith(exportDir.canonicalPath + File.separator)) {
			host.resolve(id, null, "only files saved by this extension can be shared")
			return
		}
		val intent = Intent(Intent.ACTION_SEND)
			.setType(a.optString("mime", "application/octet-stream"))
			.putExtra(Intent.EXTRA_STREAM, AndroidUtils.getUriForFile(app, file))
			.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
		host.requireActivity().startActivity(Intent.createChooser(intent, file.name))
		host.resolve(id, true, null)
	}

	/** `{name, text}`, `{name, base64}` or `{name, dataUrl}`, written to `<app>/exports/<extension id>/`. */
	private fun saveFile(a: JSONObject): File {
		val name = a.getString("name").replace(Regex("[^A-Za-z0-9._ -]"), "_")
		val data = when {
			a.has("text") -> a.getString("text").toByteArray(Charsets.UTF_8)
			a.has("base64") -> Base64.decode(a.getString("base64"), Base64.DEFAULT)
			else -> a.getString("dataUrl").substringAfter(',').let { Base64.decode(it, Base64.DEFAULT) }
		}
		return File(exportDir, name).also { it.writeBytes(data) }
	}

	companion object {
		private val LOG = PlatformUtil.getLog(WebExtensionCalls::class.java)

		const val JS_INTERFACE = "OsmAndHost"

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
			    share: (a) => call('share', a),
			    print: (a) => call('print', a),
			    declination: (a) => call('declination', a),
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
