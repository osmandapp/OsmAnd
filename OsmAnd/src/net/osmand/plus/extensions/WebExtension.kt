package net.osmand.plus.extensions

import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.util.Algorithms
import org.json.JSONObject
import java.io.File

/**
 * A web extension: a folder `<app>/extensions/<id>/` with a `manifest.json` and web pages.
 * An OSF delivers the folder as a FILE item of subtype "other", so import needs no new code.
 * The extension has no native code: it talks to OsmAnd only through [WebExtensionCalls]
 * and only with the permissions its manifest declares.
 */
class WebExtension private constructor(val id: String, val dir: File, json: JSONObject) {

	val name: String = json.optString("name", id)
	val version: Int = json.optInt("version", 1)
	val apiVersion: Int = json.optInt("apiVersion", 1)
	val entry: String = json.optString("entry", "index.html")
	val pluginId: String? = json.optString("pluginId").ifEmpty { null }
	val panelHeight: Float = json.optDouble("panelHeight", DEFAULT_PANEL_HEIGHT).toFloat()
	private val permissions: Set<String> = json.optJSONArray("permissions")
		?.let { arr -> (0 until arr.length()).map { arr.optString(it) }.toSet() }
		?: emptySet()

	/** False when the extension was written for a newer API than this app provides. */
	val isSupported: Boolean
		get() = apiVersion <= API_VERSION

	fun hasPermission(permission: String): Boolean = permission in permissions

	companion object {
		private val LOG = PlatformUtil.getLog(WebExtension::class.java)

		const val EXTENSIONS_DIR = "extensions"
		const val MANIFEST = "manifest.json"
		const val API_VERSION = 1
		private const val DEFAULT_PANEL_HEIGHT = 0.45

		const val PERM_MAP_READ = "map.read"
		const val PERM_MAP_CONTROL = "map.control"
		const val PERM_MAP_OVERLAY = "map.overlay"
		const val PERM_MAP_RENDER = "map.render"
		const val PERM_FILES = "files"
		const val PERM_PRINT = "print"

		fun load(app: OsmandApplication, id: String): WebExtension? {
			if (Algorithms.isEmpty(id) || id.contains('/') || id.contains("..")) {
				return null
			}
			val dir = app.getAppPath("$EXTENSIONS_DIR/$id")
			val manifest = File(dir, MANIFEST)
			if (!manifest.isFile) {
				LOG.warn("No manifest for extension $id in $dir")
				return null
			}
			return try {
				WebExtension(id, dir, JSONObject(Algorithms.getFileAsString(manifest)))
			} catch (e: Exception) {
				LOG.error("Bad manifest of extension $id", e)
				null
			}
		}
	}
}
