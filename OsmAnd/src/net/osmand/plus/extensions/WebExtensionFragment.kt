package net.osmand.plus.extensions

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.print.PrintAttributes
import android.print.PrintManager
import android.view.GestureDetector
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.Version
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.views.OsmandMapTileView
import net.osmand.plus.views.controls.MapHudLayout
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.Locale

/**
 * Hosts a web extension in a panel that reserves space from the map, like built-in map panels: a
 * WebView whose pages come from the extension folder, plus the `osmand.*` JS API (see
 * [WebExtensionCalls]). The map viewport and HUD shrink/reflow around the panel; touches outside
 * the panel go to the map.
 *
 * Pages are served from the origin `https://<id>.ext.osmand.invalid/`; every other request is refused,
 * so an extension works offline and sees only its own files.
 */
class WebExtensionFragment : Fragment() {

	lateinit var app: OsmandApplication
		private set
	private var extension: WebExtension? = null
	private var calls: WebExtensionCalls? = null
	private var webView: WebView? = null
	private var panel: FrameLayout? = null
	private var panelFraction = 0f
	private var sidePanel = false
	private var lastMapSignature: String? = null
	private var lastEmitElapsed = 0L
	private var mapAreaApplied = false
	private var mapTapDetector: GestureDetector? = null
	private val handler = Handler(Looper.getMainLooper())
	private val mapTouchListener = OsmandMapTileView.TouchListener { event ->
		mapTapDetector?.onTouchEvent(event)
	}

	var overlayLayer: ExtensionOverlayLayer? = null
		private set

	val mapView: OsmandMapTileView?
		get() = (activity as? MapActivity)?.mapView

	val outDir: File
		get() = File(app.cacheDir, "extensions/${requireExtension().id}").also { it.mkdirs() }

	private val mapPoll = object : Runnable {
		override fun run() {
			val tb = mapView?.rotatedTileBox
			if (tb != null && webView != null) {
				val signature = String.format(Locale.US, "%.6f,%.6f,%.3f,%.1f,%d,%d,%d",
					tb.latitude, tb.longitude, tb.zoom + tb.zoomFloatPart, tb.rotate,
					tb.pixWidth, tb.pixHeight, panel?.height ?: 0)
				val now = SystemClock.elapsedRealtime()
				// Re-emit the unchanged state periodically too: an emit fired
				// while the WebView was busy with a zoom gesture can be
				// dropped, and without a heartbeat the extension would stay
				// on the stale state until the next map movement.
				if (signature != lastMapSignature || now - lastEmitElapsed > HEARTBEAT_MS) {
					lastMapSignature = signature
					lastEmitElapsed = now
					emit("map", getMapState())
				}
			}
			handler.postDelayed(this, MAP_POLL_MS)
		}
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		app = requireActivity().application as OsmandApplication
		extension = WebExtension.load(app, requireArguments().getString(ARG_EXTENSION, ""))
		requireActivity().onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
			override fun handleOnBackPressed() {
				val view = webView
				if (view != null && view.canGoBack()) view.goBack() else dismiss()
			}
		})
	}

	@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
		val extension = extension
		if (extension == null) {
			dismiss()
			return null
		}
		val context = requireContext()
		// The root is not clickable: touches outside the panel fall through to
		// the map below, and mapTouchListener dismisses only on a single tap.
		val root = FrameLayout(context)
		mapTapDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
			override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
				dismiss()
				return true
			}

			override fun onDoubleTap(e: MotionEvent): Boolean = true
		})
		val panel = FrameLayout(context).apply {
			setBackgroundColor(0xFFFFFFFF.toInt())
			elevation = AndroidUtils.dpToPx(context, 12f).toFloat()
			isClickable = true
		}
		this.panel = panel
		panelFraction = extension.panelHeight
		root.addView(panel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, Gravity.BOTTOM))
		root.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
			if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
				applyPanelLayout()
			}
		}
		panel.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
			if (left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom) {
				updateMapVisibleArea()
			}
		}

		WebView.setWebContentsDebuggingEnabled(Version.isDeveloperVersion(app))
		val webView = WebView(context)
		this.webView = webView
		webView.settings.apply {
			javaScriptEnabled = true
			domStorageEnabled = true
			allowFileAccess = false
			allowContentAccess = false
		}
		val calls = WebExtensionCalls(this, extension)
		this.calls = calls
		webView.addJavascriptInterface(calls, WebExtensionCalls.JS_INTERFACE)
		webView.webChromeClient = object : WebChromeClient() {
			override fun onConsoleMessage(m: ConsoleMessage): Boolean {
				LOG.info("[${extension.id}] ${m.message()} (${m.sourceId()}:${m.lineNumber()})")
				return true
			}
		}
		webView.webViewClient = object : WebViewClient() {
			override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
				serve(extension, request)

			// Only the extension's own origin; no navigation to the web.
			override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
				!isOwnHost(extension, request.url.host)
		}
		panel.addView(webView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
		val page = requireArguments().getString(ARG_PAGE)
		webView.loadUrl("${origin(extension)}/${if (page.isNullOrEmpty()) extension.entry else page}")
		return root
	}

	override fun onResume() {
		super.onResume()
		val mapView = mapView
		if (mapView != null && overlayLayer == null) {
			overlayLayer = ExtensionOverlayLayer(requireContext()).also { mapView.addLayer(it, OVERLAY_Z_ORDER) }
		}
		mapView?.addTouchListener(mapTouchListener)
		handler.post(mapPoll)
		view?.post {
			if (isAdded) updateMapVisibleArea()
		}
	}

	override fun onPause() {
		clearMapVisibleArea()
		mapView?.removeTouchListener(mapTouchListener)
		handler.removeCallbacks(mapPoll)
		super.onPause()
	}

	override fun onDestroyView() {
		clearMapVisibleArea()
		super.onDestroyView()
		overlayLayer?.let { layer ->
			mapView?.let {
				it.removeLayer(layer)
				it.refreshMap()
			}
		}
		overlayLayer = null
		mapView?.removeTouchListener(mapTouchListener)
		mapTapDetector = null
		calls?.close()
		calls = null
		webView?.destroy()
		webView = null
		panel = null
	}

	fun getMapState(): JSONObject {
		val state = JSONObject()
		val tb = mapView?.rotatedTileBox ?: return state
		// The map view itself is padded by the panel, so the viewport already
		// represents the visible area above/next to it.
		val visibleHeight = tb.pixHeight
		val bounds = tb.latLonBounds
		val center = JSONObject()
			.put("lat", tb.latitude)
			.put("lon", tb.longitude)
		return state
			.put("lat", tb.latitude)
			.put("lon", tb.longitude)
			.put("zoom", tb.zoom + tb.zoomFloatPart)
			.put("rotate", tb.rotate.toDouble())
			.put("width", tb.pixWidth)
			.put("height", tb.pixHeight)
			.put("density", tb.density.toDouble())
			.put("mapDensity", tb.mapDensity)
			.put("north", bounds.top)
			.put("south", bounds.bottom)
			.put("west", bounds.left)
			.put("east", bounds.right)
			.put("visibleHeight", visibleHeight)
			.put("visibleCenter", center)
			.put("metersPerPixel",
				tb.getDistance(0, tb.pixHeight / 2, tb.pixWidth, tb.pixHeight / 2) / tb.pixWidth)
	}

	fun setPanelHeight(fraction: Float) {
		panelFraction = fraction.coerceIn(MIN_PANEL_HEIGHT, 1f)
		applyPanelLayout()
	}

	/**
	 * The panel fills the fraction of the shorter screen axis on the side
	 * where it leaves the map the most room: bottom in portrait, left in
	 * landscape (a bottom sheet would hide the horizon there).
	 */
	private fun applyPanelLayout() {
		val root = view ?: return
		val panel = panel ?: return
		val context = context ?: return
		if (root.height == 0 || root.width == 0) return
		sidePanel = root.width > root.height
		val lp = panel.layoutParams as FrameLayout.LayoutParams
		if (sidePanel) {
			lp.gravity = Gravity.START
			lp.width = (root.width * panelFraction).toInt()
			lp.height = ViewGroup.LayoutParams.MATCH_PARENT
			// The full-height side panel starts under the status bar.
			lp.topMargin = AndroidUtils.getStatusBarHeight(context)
		} else {
			lp.gravity = Gravity.BOTTOM
			lp.width = ViewGroup.LayoutParams.MATCH_PARENT
			lp.height = (root.height * panelFraction).toInt()
		}
		panel.layoutParams = lp
	}

	private fun updateMapVisibleArea() {
		val root = view ?: return
		val panel = panel ?: return
		val mapActivity = activity as? MapActivity ?: return
		if (root.width == 0 || root.height == 0 || panel.width == 0 || panel.height == 0) {
			return
		}
		val rootRect = Rect()
		if (!root.getGlobalVisibleRect(rootRect)) return
		val panelRect = Rect()
		if (!panel.getGlobalVisibleRect(panelRect)) return
		if (sidePanel) {
			mapActivity.setMapViewPaddings(panel.width, 0, 0, 0)
			rootRect.left = maxOf(rootRect.left, panelRect.right)
		} else {
			mapActivity.setMapViewPaddings(0, 0, 0, panel.height)
			rootRect.bottom = minOf(rootRect.bottom, panelRect.top)
		}
		mapAreaApplied = true
		val mapHudLayout = mapActivity.findViewById<MapHudLayout>(R.id.map_hud_layout)
		val hudChanged = mapHudLayout?.setExternalVisibleArea(rootRect) ?: false
		refreshMapChrome(mapActivity, hudChanged)
	}

	private fun clearMapVisibleArea() {
		if (!mapAreaApplied) return
		mapAreaApplied = false
		val mapActivity = activity as? MapActivity ?: return
		mapActivity.resetMapViewPaddings()
		mapActivity.findViewById<MapHudLayout>(R.id.map_hud_layout)?.clearExternalVisibleArea()
		refreshMapChrome(mapActivity, true)
	}

	private fun refreshMapChrome(mapActivity: MapActivity, refreshWidgets: Boolean) {
		val mapLayers = mapActivity.getMapLayers()
		if (refreshWidgets) {
			mapLayers.getMapInfoLayer()?.refreshWidgetPanels()
		}
		mapLayers.getMapQuickActionLayer()?.getActionButtons()?.forEach { it.update() }
		mapLayers.getMapControlsLayer()?.refreshButtons()
		mapActivity.refreshMap()
	}

	fun print(title: String) {
		val webView = webView ?: return
		val printManager = requireContext().getSystemService(Context.PRINT_SERVICE) as PrintManager
		printManager.print(title, webView.createPrintDocumentAdapter(title), PrintAttributes.Builder().build())
	}

	fun dismiss() {
		val fm = parentFragmentManager
		if (!fm.isStateSaved) {
			fm.beginTransaction().remove(this).commitAllowingStateLoss()
		}
	}

	fun resolve(callId: String, result: Any?, error: String?) {
		val answer = JSONObject()
		if (error != null) answer.put("error", error) else answer.put("result", result ?: JSONObject.NULL)
		js("window.osmand && osmand._resolve(${JSONObject.quote(callId)},$answer)")
	}

	/** Pushes an event to the extension's `osmand.on(event, …)` listeners. */
	fun emitEvent(event: String, data: JSONObject) {
		emit(event, data)
	}

	private fun emit(event: String, data: JSONObject) {
		js("window.osmand && osmand._emit(${JSONObject.quote(event)},$data)")
	}

	/** WebView evaluation must run on the main thread; bridges may resolve
	 *  from a worker (e.g. rasterising). */
	private fun js(script: String) {
		if (Looper.myLooper() == Looper.getMainLooper()) {
			webView?.evaluateJavascript(script, null)
		} else {
			handler.post { webView?.evaluateJavascript(script, null) }
		}
	}

	private fun requireExtension(): WebExtension = extension ?: error("extension is not loaded")

	private fun origin(extension: WebExtension) = "https://${extension.id}$HOST_SUFFIX"

	private fun isOwnHost(extension: WebExtension, host: String?) = host == extension.id + HOST_SUFFIX

	private fun serve(extension: WebExtension, request: WebResourceRequest): WebResourceResponse? {
		if (!isOwnHost(extension, request.url.host)) {
			// Extensions are offline: no network unless a future permission allows it.
			return emptyResponse(403, "Forbidden")
		}
		val path = request.url.path.takeUnless { it.isNullOrEmpty() || it == "/" } ?: "/${extension.entry}"
		return try {
			if (path == API_JS_PATH) {
				return response("application/javascript", WebExtensionCalls.API_JS.byteInputStream())
			}
			val (base, relative) = if (path.startsWith(OUT_PATH)) {
				outDir to path.removePrefix(OUT_PATH)
			} else {
				extension.dir to path.removePrefix("/")
			}
			val file = File(base, relative).canonicalFile
			if (!file.path.startsWith(base.canonicalPath + File.separator) || !file.isFile) {
				emptyResponse(404, "Not found")
			} else {
				response(mimeType(file.name), FileInputStream(file))
			}
		} catch (e: Exception) {
			LOG.error("Cannot serve $path", e)
			null
		}
	}

	companion object {
		@JvmField
		val TAG: String = WebExtensionFragment::class.java.simpleName
		private val LOG = PlatformUtil.getLog(WebExtensionFragment::class.java)

		private const val ARG_EXTENSION = "extension"
		private const val ARG_PAGE = "page"
		private const val HOST_SUFFIX = ".ext.osmand.invalid"
		private const val API_JS_PATH = "/__osmand/api.js"
		const val OUT_PATH = "/__osmand/out/"
		private const val MAP_POLL_MS = 80L
		/** Heartbeat re-emit period: covers emits lost during a zoom gesture. */
		private const val HEARTBEAT_MS = 320L
		private const val MIN_PANEL_HEIGHT = 0.05f
		private const val OVERLAY_Z_ORDER = 9.5f
		fun showInstance(mapActivity: MapActivity, extension: WebExtension, page: String?) {
			val fm = mapActivity.supportFragmentManager
			fm.findFragmentByTag(TAG)?.let { fm.beginTransaction().remove(it).commitNowAllowingStateLoss() }
			val fragment = WebExtensionFragment().apply {
				arguments = bundleOf(ARG_EXTENSION to extension.id, ARG_PAGE to page)
			}
			fm.beginTransaction().add(android.R.id.content, fragment, TAG).commitAllowingStateLoss()
		}

		private fun response(mime: String, data: InputStream) =
			WebResourceResponse(mime, "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), data)

		private fun emptyResponse(code: Int, reason: String) =
			WebResourceResponse("text/plain", "utf-8", code, reason, null, ByteArrayInputStream(ByteArray(0)))

		private fun mimeType(name: String): String = when (name.substringAfterLast('.').lowercase(Locale.US)) {
			"html", "htm" -> "text/html"
			"js" -> "application/javascript"
			"css" -> "text/css"
			"svg" -> "image/svg+xml"
			"png" -> "image/png"
			"jpg", "jpeg" -> "image/jpeg"
			"json" -> "application/json"
			else -> "application/octet-stream"
		}
	}
}
