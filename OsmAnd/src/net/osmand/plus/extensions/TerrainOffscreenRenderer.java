package net.osmand.plus.extensions;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Handler;
import android.util.Log;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.core.android.AtlasMapRendererView;
import net.osmand.core.android.MapRendererContext;
import net.osmand.core.android.MapRendererView;
import net.osmand.core.android.MapRendererView.MapRendererViewListener;
import net.osmand.core.jni.ElevationConfiguration;
import net.osmand.core.jni.IMapRenderer;
import net.osmand.core.jni.PointI;
import net.osmand.core.jni.ZoomLevel;
import net.osmand.data.LatLon;
import net.osmand.data.RotatedTileBox;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.plugins.srtm.SRTMPlugin;
import net.osmand.plus.base.MapViewTrackingUtilities;
import net.osmand.plus.utils.NativeUtilities;
import net.osmand.util.MapUtils;
import net.osmand.plus.views.OsmandMapTileView;
import net.osmand.plus.views.Zoom;;
import net.osmand.plus.views.layers.FavouritesLayer;
import net.osmand.plus.views.layers.GPXLayer;
import net.osmand.plus.views.layers.MapMarkersLayer;
import net.osmand.plus.views.layers.PointLocationLayer;
import net.osmand.plus.views.layers.TransportStopsLayer;
import net.osmand.plus.views.layers.base.OsmandMapLayer;
import net.osmand.plus.views.corenative.NativeCoreContext;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Renders a ground rectangle off screen through the OpenGL engine, rebinding
 * the global MapRendererContext to a dedicated full-resolution view (Android
 * Auto SurfaceRenderer pattern). Spherical projection is supported via
 * setFlatEarth. This is the v2 ({@code terrain}) backend of
 * {@link WebExtensionCalls#renderMap}; the caller passes everything as a
 * {@link Request} — no plugin or print-layout dependency.
 *
 * Threading: MapRendererView is a ViewGroup, so every lifecycle call must run
 * on the main thread — the flow is split into small main-thread steps. Only
 * the frame wait runs on a worker thread. Result is delivered on main.
 */
public class TerrainOffscreenRenderer implements MapRendererViewListener {

	private static final String TAG = "TerrainRender";
	/** Web-mercator world circumference in meters (WGS84 equator). */
	private static final double WORLD_METERS = 40075016.686;
	private static final int BASE_TILE_SIZE = 256;
	private static final long FRAME_WAIT_TIMEOUT_MS = 300000;
	private static final long FRAME_POLL_MS = 250;
	private static final long FRAME_STABLE_MS = 15000;
	/**
	 * Settle budget for the calibration rounds and capture-gate retries.
	 * These waits used to share the single render-start deadline, so once
	 * the first long settle exhausted it on a renderer that keeps
	 * invalidating (600 DPI symbol re-layout churn never reports idle), every
	 * later wait returned instantly and the calibration ran with zero
	 * settling between rounds. Each phase gets a fresh, bounded budget.
	 */
	private static final long PHASE_SETTLE_CAP_MS = 120000;
	/**
	 * Residual zoom error the calibration accepts: the measured ground
	 * coverage must match the requested frame within 0.2% (≈0.4mm on a 175mm
	 * paper frame at 1:25000), otherwise the printed scale drifts visibly
	 * against the printed kilometre grid.
	 */
	private static final double ZOOM_TOLERANCE_RATIO = 0.002;
	private static final double CENTER_TOLERANCE_MIN_METERS = 5.0;

	/**
	 * Centre tolerance, scaled with the printed coverage (0.2%, ≥5 m). A
	 * fixed 5 m rejected large-format maps over systematic sub-millimetre
	 * offsets and provoked needless target nudges that flipped the camera
	 * into its alternate state on spherical big viewports.
	 */
	private double centerToleranceMeters() {
		return Math.max(CENTER_TOLERANCE_MIN_METERS,
				0.002 * Math.max(widthMeters, heightMeters));
	}
	private static final int CAPTURE_RETRIES = 8;
	private static final int CAPTURE_BURSTS = 4;
	private static final int DRIFT_SAMPLES = 5;
	private static final long DRIFT_SAMPLE_INTERVAL_MS = 60;
	private static final long CAPTURE_RETRY_DELAY_MS = 2000;

	private final long startUptimeMs = SystemClock.uptimeMillis();

	private final OsmandApplication app;
	private final Request request;
	private final LatLon center;
	private final double widthMeters;
	private final double heightMeters;
	private final boolean spherical;
	@Nullable
	private final ProgressListener progress;
	private final RenderListener listener;
	/** Cancellation probe — polled at every stage boundary and in all wait loops. */
	@NonNull
	private final BooleanSupplier cancelled;
	private final Handler mainHandler = new Handler(Looper.getMainLooper());

	private MapRendererContext savedContext;
	private float savedDensity;
	private MapRendererView mainRendererView;
	private MapRendererContext printContext;
	private AtlasMapRendererView offscreenView;
	private OsmandMapTileView tileView;
	/** The map state to restore after the render: gestures and the renderer
	 * hand-over can leave the live tile box somewhere else mid-print. */
	private double savedLatitude;
	private double savedLongitude;
	private int savedBaseZoom;
	private float savedZoomFloatPart;
	/** Location layer, captured during the print to detach it from the sensors. */
	private PointLocationLayer locationLayer;
	private boolean locationDetached;
	/**
	 * Camera-driving sensors paused for the print (same pattern as the
	 * flyover recorder): with the map linked to the location, every GPS fix
	 * and compass heading change moves the shared renderer through
	 * MapViewTrackingUtilities — the calibration never converges and the
	 * capture gate exhausts all retries on a moving target (observed
	 * outdoors as ~30 min of "frames keep counting, nothing renders").
	 */
	private boolean trackingPausedByUs;
	private boolean trackingWasLinkedToLocation;
	/**
	 * True once {@link #offscreenView} completed setupRenderer and got this
	 * listener attached. MapRendererView.removeListener() synchronizes on its
	 * _mapRenderer field, which is null while setupRenderer has not (or not
	 * successfully) run — calling it on a failed-setup view crashes with
	 * "Null reference used for synchronization".
	 */
	private boolean listenerAttached;

	// Session-wide tile-load progress maxima: the snapshot's resource set
	// grows/changes per batch and per calibration round, so raw done/total
	// oscillates — the maxima keep the bar and the "N remaining" count
	// monotone for the whole print.
	private int renderProgressDoneMax;
	private int renderProgressTotalMax;

	// Current calibration activity ("calibrating the map scale (round 2)"),
	// appended to the tile progress line; set by setProgressActivity.
	@Nullable
	private volatile String progressActivity;
	/** Last fractional zoom passed to applyFractionalZoom — the calibration's reference. */
	private double lastTargetFractionalZoom;
	private volatile boolean frameReady;
	private volatile boolean delivered;

	public TerrainOffscreenRenderer(@NonNull OsmandApplication app, @NonNull Request request,
	                           @Nullable ProgressListener progress,
	                           @NonNull RenderListener listener,
	                           @NonNull BooleanSupplier cancelled) {
		this.app = app;
		this.request = request;
		this.center = request.center;
		this.widthMeters = request.widthMeters;
		this.heightMeters = request.heightMeters;
		this.spherical = request.spherical;
		this.progress = progress;
		this.listener = listener;
		this.cancelled = cancelled;
	}

	private boolean isCancelled() {
		return cancelled.getAsBoolean();
	}

	/**
	 * Everything the render needs, decoupled from any plugin or print layout:
	 * the ground rectangle to cover, the raster size, the camera projection
	 * and the presentation options. The mutable fields carry the defaults a
	 * caller rarely changes (print-frame overscan, label scale, calibration
	 * hints) — set them right after construction when needed.
	 */
	public static class Request {

		@NonNull
		public final LatLon center;
		/** Ground coverage of the raster, east-west and north-south, in meters. */
		public final double widthMeters;
		public final double heightMeters;
		/** Raster pixel size (also the offscreen GL view size). */
		public final int widthPx;
		public final int heightPx;
		/** False renders the Mercator projection, true the curved-earth one. */
		public final boolean spherical;

		/**
		 * Map-frame extent inside the raster, in meters: print rasters carry
		 * an overscan margin around the actual map frame, and the capture
		 * gate only requires the frame (not the full raster) to be covered.
		 * Defaults to the full coverage (no overscan).
		 */
		public double frameWidthMeters;
		public double frameHeightMeters;
		/**
		 * Map label size override (core symbolsScaleFactor); 1.0 keeps the
		 * override off. Independent of the presentation density.
		 */
		public float symbolsScale = 1.0f;
		/**
		 * Presentation density factor handed to the shared renderer context
		 * (native print renders use renderDpi / 300). 1.0 renders the style
		 * exactly as laid out for the current camera zoom.
		 */
		public float presentationScale = 1.0f;
		/**
		 * Terrain configuration; null follows the app defaults (SRTM plugin /
		 * profile exaggeration setting).
		 */
		@Nullable
		public TerrainOptions terrain;
		/**
		 * Starting fractional zoom; NaN picks the zoom that fits the
		 * requested coverage into the raster width (Mercator metric — the
		 * calibration below corrects any residual anyway).
		 */
		public double initialFractionalZoom = Double.NaN;
		/**
		 * Notified with the presentation scale when the render starts and
		 * with 1.0 when it ends: overlay layers rebuild their providers on
		 * the offscreen view and must scale their screen-sized metrics to
		 * match the presentation. Null when nobody listens.
		 */
		@Nullable
		public Consumer<Float> renderScaleListener;

		public Request(@NonNull LatLon center, double widthMeters, double heightMeters,
		               int widthPx, int heightPx, boolean spherical) {
			this.center = center;
			this.widthMeters = widthMeters;
			this.heightMeters = heightMeters;
			this.widthPx = widthPx;
			this.heightPx = heightPx;
			this.spherical = spherical;
			this.frameWidthMeters = widthMeters;
			this.frameHeightMeters = heightMeters;
		}

		/** The fractional zoom the camera starts from (explicit hint or coverage fit). */
		public double targetFractionalZoom() {
			if (!Double.isNaN(initialFractionalZoom)) {
				return initialFractionalZoom;
			}
			return Math.log(WORLD_METERS * Math.cos(Math.toRadians(center.getLatitude()))
					* widthPx / (BASE_TILE_SIZE * widthMeters)) / Math.log(2);
		}
	}

	/**
	 * Terrain (elevation) configuration for a render. {@code null} fields
	 * mean "follow the app": exaggeration comes from the SRTM plugin or the
	 * profile vertical-exaggeration setting, shadow intensity from the
	 * plugin's Terrain shadows switch.
	 */
	public static class TerrainOptions {

		/** Vertical exaggeration (core zScaleFactor). */
		@Nullable
		public final Float exaggeration;
		/** Terrain-shadow intensity, 0-100 (0 = no shading). */
		@Nullable
		public final Float shadowsIntensity;
		/** true renders a plain flat map even when heightmap data exists. */
		public final boolean disabled;

		public TerrainOptions() {
			this(null, null, false);
		}

		public TerrainOptions(@Nullable Float exaggeration, @Nullable Float shadowsIntensity) {
			this(exaggeration, shadowsIntensity, false);
		}

		public TerrainOptions(@Nullable Float exaggeration, @Nullable Float shadowsIntensity,
		                      boolean disabled) {
			this.exaggeration = exaggeration;
			this.shadowsIntensity = shadowsIntensity;
			this.disabled = disabled;
		}

		/** The app-default terrain: plugin/setting exaggeration, plugin shadows switch. */
		@NonNull
		public static TerrainOptions fromAppSettings(@NonNull OsmandApplication app) {
			SRTMPlugin srtm = PluginsHelper.getPlugin(SRTMPlugin.class);
			Float exaggeration = srtm != null
					? srtm.getVerticalExaggerationScale()
					: app.getSettings().VERTICAL_EXAGGERATION_SCALE.get();
			Float shadows = srtm != null && srtm.isTerrainShadowsEnabled()
					? srtm.getTerrainShadowsIntensity() : 0f;
			return new TerrainOptions(exaggeration, shadows);
		}
	}

	/** Geographic coverage of the rendered raster: true lat/lon of its corners. */
	public static class MapGeoref {

		public final LatLon topLeft;
		public final LatLon topRight;
		public final LatLon bottomRight;
		public final LatLon bottomLeft;
		public final int widthPx;
		public final int heightPx;

		MapGeoref(@NonNull LatLon topLeft, @NonNull LatLon topRight,
		         @NonNull LatLon bottomRight, @NonNull LatLon bottomLeft,
		         int widthPx, int heightPx) {
			this.topLeft = topLeft;
			this.topRight = topRight;
			this.bottomRight = bottomRight;
			this.bottomLeft = bottomLeft;
			this.widthPx = widthPx;
			this.heightPx = heightPx;
		}
	}

	public static class RenderResult {

		public final Bitmap bitmap;
		public final MapGeoref georef;

		RenderResult(@NonNull Bitmap bitmap, @NonNull MapGeoref georef) {
			this.bitmap = bitmap;
			this.georef = georef;
		}
	}

	public interface RenderListener {
		/**
		 * @param result null when the render was interrupted or the requested
		 *               raster size exceeds the device's memory budget
		 */
		void onRendered(@Nullable RenderResult result);
	}

	/** Optional stage reporter; implementations run on the UI thread. */
	public interface ProgressListener {
		void onProgress(@NonNull String message);

		/** Tile-level render progress; a -1/-1 pair resets the bar. */
		default void onTileProgress(int done, int total) {
		}

		/** Current calibration activity; null clears it. */
		default void onActivity(@Nullable String activity) {
		}
	}

	public void start() {
		reportProgress("Preparing the render viewport");
		app.runInUIThread(this::step1CreateContext);
	}

	/** Stage reporter; safe from any thread, delivered on the UI thread. */
	private void reportProgress(@NonNull String message) {
		ProgressListener listener = progress;
		if (listener == null) return;
		app.runInUIThread(() -> listener.onProgress(message));
		// Non-loading stages have no tile dimension — reset the progress bar.
		app.runInUIThread(() -> listener.onTileProgress(-1, -1));
	}

	/**
	 * Sets the current calibration activity, shown as a suffix on the tile
	 * progress line (one stable line instead of flashing separate stages).
	 * Pass {@code null} to clear.
	 */
	private void setProgressActivity(@Nullable String activity) {
		progressActivity = activity;
		ProgressListener listener = progress;
		if (listener == null) return;
		app.runInUIThread(() -> listener.onActivity(activity));
	}

	/**
	 * Reports the tile-level load progress from the progress-API snapshot.
	 * {@code done} = uploaded + unavailable (completed), {@code total} =
	 * all managed resources; both monotonic within one load phase.
	 */
	private void reportTileProgress(int done, int total) {
		ProgressListener listener = progress;
		if (listener == null || total <= 0) return;
		app.runInUIThread(() -> listener.onTileProgress(done, total));
	}

	private void step1CreateContext() {
		if (delivered) return;
		if (isCancelled()) {
			finish();
			return;
		}
		// Previous renders leave strings, buffers and cached objects behind;
		// collect them before the big allocations of this render.
		System.gc();
		tileView = app.getOsmandMap().getMapView();
		mainRendererView = tileView.getMapRenderer();
		// Remember the map state to put it back after the render: gestures
		// and the renderer hand-over can move the live tile box mid-print.
		savedLatitude = tileView.getLatitude();
		savedLongitude = tileView.getLongitude();
		Zoom startZoom = tileView.getCurrentZoom();
		savedBaseZoom = startZoom.getBaseZoom();
		savedZoomFloatPart = startZoom.getZoomFloatPart();
		savedContext = NativeCoreContext.getMapRendererContext();
		savedDensity = savedContext != null ? savedContext.getDensity() : 1.0f;
		Log.i(TAG, "render start: rasterPx=" + rasterWidthPx() + "x" + rasterHeightPx()
				+ " coverageMeters=" + widthMeters + "x" + heightMeters
				+ " spherical=" + spherical + " center=" + center);
		if (!isBitmapSizeAllowed(app, rasterWidthPx(), rasterHeightPx())) {
			finish();
			return;
		}
		// Same handover pattern as the Android Auto SurfaceRenderer: unbind the
		// main view from its context, replace the global context with a print
		// one, and let setupRenderer() hand the live EGL renderer over.
		if (savedContext != null && savedContext.getMapRendererView() != null) {
			savedContext.setMapRendererView(null);
		}
		float supersampling = request.presentationScale;
		// Publish the raster-to-style factor for the overlay layers: while
		// this render is active they rebuild their providers on the
		// offscreen view from screen-sized metrics, which must scale to
		// match the render presentation density.
		if (request.renderScaleListener != null) {
			request.renderScaleListener.accept(supersampling);
		}
		// Print presentation (no user-setting mutation): mapScaleFactor 1.0 —
		// identical to the EyePiece/map-rasterizer reference pipeline, so road
		// stroke widths stay proportional to areas/buildings. Label detail is
		// NOT a presentation-density matter: styles gate street names, POI
		// icons and road geometry on the INTEGER zoom level the core splits
		// the fractional camera zoom into (round(zoom), see
		// MapRenderer::setZoomToState). The map camera therefore pins its
		// detail level via applyFractionalZoom() below.
		NativeCoreContext.setMapRendererContext(app, supersampling);
		printContext = NativeCoreContext.getMapRendererContext();
		printContext.setMapDensityOverride(1.0f);
		// Map label knob: overrides TEXT_SCALE (symbolsScaleFactor) for the
		// render presentation, so label size — and through collision
		// avoidance the number of labels that fit — can be tuned
		// independently of the app's map text setting. 1.0 keeps the
		// override off.
		float symbolsScale = request.symbolsScale;
		if (Math.abs(symbolsScale - 1.0f) > 0.01f) {
			printContext.setSymbolsScaleOverride(symbolsScale);
		}
		// The context is reused when the supersampling matches a previous
		// print render — force the presentation rebuild so the overrides are
		// actually applied.
		printContext.updateMapSettings(true);
		Log.i(TAG, "print presentation: rasterMapScale=1.0 symbolsScale=" + symbolsScale
				+ " (style: " + app.getSettings().RENDERER.get() + ")");
		// Pause the camera-driving sensors before the renderer handover (the
		// same pattern as the flyover recorder): with the map linked to the
		// location, every GPS fix and compass change moves the main tileView —
		// which is re-bound to the OFFSCREEN renderer in step2 — so the
		// calibration would chase a moving camera and the capture gate would
		// exhaust all retries. Indoors this is invisible; walking outdoors it
		// kept the render "counting frames" for ~30 min without output.
		mainHandler.post(() -> {
			MapViewTrackingUtilities tracking = app.getMapViewTrackingUtilities();
			if (tracking != null && !tracking.isTrackingPaused()) {
				trackingPausedByUs = true;
				trackingWasLinkedToLocation = tracking.isMapLinkedToLocation();
				tracking.setTrackingPaused(true);
				tracking.setMapLinkedToLocation(false);
				tileView.getAnimatedDraggingThread().stopAnimatingSync();
			}
		});
		// Detach the main map: freezes it during the print render and avoids
		// two GL contexts fighting over the (software) renderer.
		tileView.setMapRenderer(null, true);
		mainHandler.post(this::step2SetupRenderer);
	}

	private void step2SetupRenderer() {
		if (delivered) return;
		if (isCancelled()) {
			finish();
			return;
		}
		reportProgress("Setting up the GL renderer");
		offscreenView = new AtlasMapRendererView(app);
		printContext.presetMapRendererOptions(offscreenView, false);
		try {
			offscreenView.setupRenderer(app, rasterWidthPx(), rasterHeightPx(), mainRendererView);
		} catch (OutOfMemoryError e) {
			// setupRenderer allocates the frame read-back buffer (W×H×4
			// bytes) as a Java direct buffer, which counts against the heap
			// growth limit. On huge maps (A3@600dpi ≈ 180 MB) leftovers
			// from previous renders can crowd the heap — force a collection
			// and retry once before failing with the lower-DPI hint.
			Log.w(TAG, "setupRenderer OOM — forcing GC and retrying once", e);
			System.gc();
			SystemClock.sleep(500);
			try {
				offscreenView.setupRenderer(app, rasterWidthPx(), rasterHeightPx(), mainRendererView);
			} catch (OutOfMemoryError e2) {
				Log.e(TAG, "setupRenderer OOM after retry — bitmap " + rasterWidthPx() + "x"
						+ rasterHeightPx() + " does not fit the heap", e2);
				finish();
				return;
			}
		}
		Log.i(TAG, "renderer setup done: viewPx=" + rasterWidthPx() + "x" + rasterHeightPx());
		offscreenView.setMinZoomLevel(ZoomLevel.swigToEnum(4));
		offscreenView.setMaxZoomLevel(ZoomLevel.swigToEnum(22));
		offscreenView.setAzimuth(0);
		offscreenView.setFlatEarth(!spherical);
		// Re-bind view-attached raster layers (terrain/hillshade, overlays) to
		// the offscreen renderer: their providers are registered per
		// MapRendererView and would otherwise be missing from the map. The
		// tileView is frozen during the print, so force one synchronous draw
		// pass to run the deferred provider rebinds here and now.
		tileView.setMapRenderer(offscreenView, true);
		Bitmap probe = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
		Canvas probeCanvas = new Canvas(probe);
		try {
			RotatedTileBox probeBox = tileView.getCurrentRotatedTileBox();
			OsmandMapLayer.DrawSettings drawSettings = new OsmandMapLayer.DrawSettings(false, true);
			tileView.drawOverMap(probeCanvas, probeBox, drawSettings);
			// Symbol providers (location, context menu …) are stripped after the
			// draw pass; the print keeps the map, its raster layers and the
			// user-content overlays re-registered below. NOTE: the overlays
			// just rebuilt their providers during the probe draw and will
			// rebuild them AGAIN after the strip — that double work is the
			// price of the raster-layer rebind, which only the full draw pass
			// can run (raster providers are not symbols and survive the strip;
			// symbol providers cannot be selectively kept).
			offscreenView.removeAllSymbolsProviders();
			// …but the layers that own those providers subscribed as frame
			// listeners during the probe draw (OsmandMapLayer
			// .onPrepareBufferImage → addListener) and re-register their
			// providers from the frame callbacks — PointLocationLayer
			// .onUpdateFrame → setMarkerProvider — so the my-location cone
			// reappeared in every frame rendered after the strip whenever the
			// print area covered the current position. Detach the layer
			// listeners as well; the plugin's own listener is added further
			// below and survives.
			detachLayerFrameListeners();
			// Re-register the user-content overlays the print must show — GPX
			// tracks and waypoints, favorites, map markers and transport stops
			// are symbol-provider-drawn in GL mode and were stripped with
			// everything else above. TransportStopsLayer is kept deliberately:
			// on screen its provider (not the map style) draws the
			// semi-transparent stop squares, so without it the print only
			// shows the style's stop icons, which look different from the app.
			// The overlay tileBox mirrors the print camera so zoom-gated
			// providers (transport stops need z≥12, GPX waypoints START_ZOOM)
			// register exactly for the printed detail level; density stays the
			// screen one so the icons keep their familiar on-screen size.
			RotatedTileBox overlayBox = new RotatedTileBox.RotatedTileBoxBuilder()
					.setLocation(center.getLatitude(), center.getLongitude())
					.setZoom((int) Math.round(request.targetFractionalZoom()))
					.density(probeBox.getDensity())
					.setPixelDimensions(rasterWidthPx(), rasterHeightPx(), 0.5f, 0.5f)
					.build();
			List<OsmandMapLayer> reregistered = new ArrayList<>();
			for (OsmandMapLayer layer : tileView.getLayers()) {
				if (isPrintOverlayLayer(layer)) {
					// The layers cache their providers behind data-version
					// checks, so a plain redraw would skip the re-add after
					// the strip; mapRendererChanged forces GPXLayer,
					// FavouritesLayer and TransportStopsLayer to rebuild and
					// re-add now (MapMarkersLayer re-adds through its
					// hasSymbolsProvider guard on its own).
					try {
						layer.setMapRendererChanged(true);
						layer.onPrepareBufferImage(probeCanvas, overlayBox, drawSettings);
						reregistered.add(layer);
					} catch (Exception | OutOfMemoryError e) {
						// One broken overlay must not abort the setup mid-way
						// — that would strand the frozen main map and the
						// offscreen view. OutOfMemoryError is caught too: big
						// GPX tracks rebuilding their providers here are the
						// realistic OOM source. The layer is simply missing
						// from this print instead.
						Log.w(TAG, "overlay re-registration failed: "
								+ layer.getClass().getSimpleName(), e);
					}
				}
			}
			// The registration above re-attached the overlays' frame listeners
			// — detach them again so the static scene settles instead of the
			// providers repainting every frame. Only the layers that actually
			// re-registered carry listeners now (the first
			// detachLayerFrameListeners() pass above stripped everyone else),
			// so detach just those — and reset the forced flag so no layer is
			// left holding mapRendererChanged=true behind a cache check that
			// never consumes it (MapMarkersLayer ignores the flag entirely).
			for (OsmandMapLayer layer : reregistered) {
				if (layer instanceof MapRendererViewListener) {
					offscreenView.removeListener((MapRendererViewListener) layer);
				}
				layer.setMapRendererChanged(false);
			}
		} finally {
			probeCanvas.setBitmap(null);
			probe.recycle();
		}
		if (locationLayer != null) {
			// The location layer also subscribes to the sensors directly
			// (initLayer → locationProvider.addLocationListener/
			// addCompassListener) — paths the frame-listener detach above
			// does not cover. Every fix re-positions/animates the marker
			// and every heading change toggles the view cone's visibility
			// (the sector appearing and disappearing) — each flip
			// invalidates the frame, so with live sensors isIdle() never
			// came true and the settle burned its whole deadline on an
			// S25 (≈600 frames). Detach the layer from the sensors for
			// the render; restore() reattaches them.
			app.getLocationProvider().removeLocationListener(locationLayer);
			app.getLocationProvider().removeCompassListener(locationLayer);
			locationDetached = true;
		}
		// The my-location circle and its view cone are view state, not
		// provider symbols — removeAllSymbolsProviders() never removed
		// them (the probe draw positioned them through
		// setMyLocationCirclePosition). Zero the radii so they cannot
		// appear in the raster; with the sensors detached above nothing
		// sets them back.
		offscreenView.setMyLocationCircleRadius(0f);
		offscreenView.setMyLocationSectorRadius(0f);
		offscreenView.resumeSymbolsUpdate();
		offscreenView.setSymbolsUpdateInterval(1000);
		// Low on purpose: at 600 DPI every frame costs a ~95 MB read-back
		// (~0.5 s on a flagship). Rendering at 30 fps outpaces the read-back
		// and the frame-invalidation counter never drains — isIdle() stayed
		// false for the whole 300 s settle on an S25 (≈600 frames). The print
		// is a static scene; 5 fps keeps the pipeline drainable.
		offscreenView.setMaximumFrameRate(5);
		offscreenView.addListener(this);
		listenerAttached = true;
		// Without the frame reader getBitmap() returns the raw GL frame whose
		// rows are bottom-up (vertically flipped relative to screen space).
		offscreenView.enableFrameReader();
		printContext.setMapRendererView(offscreenView);
		// Paper maps are metric: with the vertical exaggeration live, the 3D
		// relief displaces elevated terrain and shifts features against the
		// printed grid — so the DISPLACEMENT goes. The SHADING can stay: it
		// follows zScaleFactor (gradients in the vertex shader), while the
		// mesh flattens via the independent displacement scale. The live map
		// is unaffected: restore() rebinds a context whose setMapRendererView
		// re-runs recreateHeightmapProvider() and the exaggeration listener
		// re-pushes the user's zScaleFactor.
		TerrainOptions terrain = request.terrain != null
				? request.terrain : TerrainOptions.fromAppSettings(app);
		boolean shading = false;
		if (!terrain.disabled && printContext.recreateHeightmapProviderForced()) {
			ElevationConfiguration elevation = new ElevationConfiguration();
			// The core builds in the classic fixed illumination (no sun-angle
			// knobs); the alpha follows the shadow intensity (0-100 → 0.0-1.0),
			// the same knob the live map feeds through
			// updateElevationConfiguration().
			if (terrain.shadowsIntensity != null && terrain.shadowsIntensity > 0f) {
				elevation.setVisualizationAlpha(terrain.shadowsIntensity / 100f);
				shading = true;
			}
			// Shading follows the height exaggeration (高度增强): the vertex
			// shader scales the slope gradients with dataScale × zScale, so
			// exaggeration N renders N-times-stronger terrain shading. The
			// mesh stays flattened via the independent displacement scale
			// (0) — zero parallax against the printed grid.
			float exaggeration = terrain.exaggeration != null ? terrain.exaggeration
					: app.getSettings().VERTICAL_EXAGGERATION_SCALE.get();
			elevation.setZScaleFactor(exaggeration);
			elevation.setDisplacementScaleFactor(0f);
			offscreenView.setElevationConfiguration(elevation);
			Log.i(TAG, "render viewport: terrain mesh flattened (displacement=0, zScale=" + exaggeration + "), "
					+ (shading ? "dynamic terrain shading ON" : "no terrain shadows — plain flat map"));
		} else {
			offscreenView.resetElevationDataProvider();
			Log.i(TAG, "render viewport: elevation data provider reset "
					+ (terrain.disabled ? "(terrain disabled by request)" : "(no heightmap data)"));
		}
		mainHandler.post(this::step3ConfigureTarget);
	}

	private void step3ConfigureTarget() {
		if (delivered) return;
		if (isCancelled()) {
			finish();
			return;
		}
		if (offscreenView == null) return;
		// Starting fractional zoom (explicit hint or the coverage fit) — the
		// calibration below corrects any residual against the actually
		// raycast ground coverage.
		double zoomFractional = request.targetFractionalZoom();
		applyFractionalZoom(zoomFractional);
		offscreenView.setMapTargetLocation(
				NativeUtilities.getPoint31FromLatLon(center.getLatitude(), center.getLongitude()));
		Log.i(TAG, "target set: zoomFractional=" + zoomFractional + " center=" + center);
		frameReady = false;
		Thread waiter = new Thread(this::waitForFrames, "TerrainFrameWait");
		waiter.start();
	}

	private void waitForFrames() {
		reportProgress("Loading map tiles");
		long deadline = SystemClock.uptimeMillis() + FRAME_WAIT_TIMEOUT_MS;
		// 1. Wait for the first rendered frame.
		while (!frameReady && SystemClock.uptimeMillis() < deadline) {
			SystemClock.sleep(FRAME_POLL_MS);
		}
		Log.i(TAG, "first frame: frameReady=" + frameReady
				+ " afterMs=" + (SystemClock.uptimeMillis() - startUptimeMs));
		// 2. Map tiles load asynchronously — wait until the frame id stops
		//    advancing (data settled), with a minimum soak time.
		waitForStable(deadline);
		if (isCancelled()) {
			// finish()/restore() must run on the main thread (view lifecycle
			// calls); this is the worker thread.
			app.runInUIThread(this::finish);
			return;
		}
		// 3. Calibrate the zoom against the *actual* on-screen coverage: the
		//    renderer's zoom semantics differ between Mercator and spherical
		//    projections, so instead of trusting the formula, measure the
		//    ground extent through the renderer's own screen→location
		//    raycast and correct the zoom until the coverage matches the
		//    requested frame (≤1%).
		double finalRatio = 1.0;
		for (int round = 0; round < 3; round++) {
			setProgressActivity("calibrating scale (round " + (round + 1) + ")");
			Double ratio = measureCoverageRatioOnUi();
			Log.i(TAG, "zoom calibration round " + round + ": ratio=" + ratio);
			if (ratio == null || Math.abs(ratio - 1.0) <= ZOOM_TOLERANCE_RATIO) {
				break;
			}
			// Ground extent ∝ 2^(−zoom): if the measured coverage is ratio×
			// the requested one, zoom in by log2(ratio) to shrink it back.
			adjustZoomOnUiThread(Math.log(ratio) / Math.log(2));
			frameReady = false;
			waitForStable(phaseDeadline());
			if (isCancelled()) {
				app.runInUIThread(this::finish);
				return;
			}
			Double check = measureCoverageRatioOnUi();
			finalRatio = check == null ? Double.NaN : check;
			Log.i(TAG, "zoom calibration round " + round + " verified ratio=" + check);
		}
		// 4. Recenter: in the spherical projection the renderer's target→
		//    view mapping deviates from the request, so raycast the viewport
		//    centre and slide the target by the observed 31-space offset until
		//    the requested centre really sits at the middle of the raster.
		for (int round = 0; round < 3; round++) {
			setProgressActivity("centering (round " + (round + 1) + ")");
			double driftMeters = calibrateCenterOnUi();
			Log.i(TAG, "center calibration round " + round + ": driftMeters=" + driftMeters);
			if (driftMeters <= centerToleranceMeters()) {
				break;
			}
			frameReady = false;
			waitForStable(phaseDeadline());
			if (isCancelled()) {
				app.runInUIThread(this::finish);
				return;
			}
		}
		// 5. Capture is gated inside captureNow: the renderer has been observed
		//    to alternate between two camera states (the corrected one and one
		//    ~1.5 km off) on consecutive raycasts, so the gate samples several
		//    times and only captures in a verified window.
		setProgressActivity(null);
		final double verifiedRatio = finalRatio;
		Log.i(TAG, "calibration finished: verifiedRatio=" + verifiedRatio);
		app.runInUIThread(() -> captureNow(0));
	}

	/** Runs on the worker thread; returns the remaining drift in meters. */
	private double calibrateCenterOnUi() {
		final CountDownLatch latch = new CountDownLatch(1);
		final double[] drift = {Double.MAX_VALUE};
		mainHandler.post(() -> {
			drift[0] = recenterTarget();
			latch.countDown();
		});
		try {
			latch.await(3, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		return drift[0];
	}

	/** Runs on the UI thread; slides the target by the measured 31 offset. */
	private double recenterTarget() {
		if (offscreenView == null) {
			return 0;
		}
		int w = rasterWidthPx();
		int h = rasterHeightPx();
		LatLon actual = NativeUtilities.getLatLonFromPixel(offscreenView, null, w / 2, h / 2);
		if (actual == null) {
			Log.w(TAG, "recenter: centre raycast failed");
			return 0;
		}
		PointI actual31 = NativeUtilities.getPoint31FromLatLon(actual);
		PointI wanted31 = NativeUtilities.getPoint31FromLatLon(center);
		int dx = wanted31.getX() - actual31.getX();
		int dy = wanted31.getY() - actual31.getY();
		// Nudge the target by the observed offset (works in any projection:
		// the mapping is locally linear at these sub-pixel magnitudes).
		PointI target31 = offscreenView.getTarget();
		if (target31 != null) {
			// Base the nudge on the actual target — deriving it from
			// `center` would silently assume the target still sits at
			// the centre.
			offscreenView.setMapTargetLocation(new PointI(
					target31.getX() + dx, target31.getY() + dy));
		}
		Log.i(TAG, "recenter: actual=" + actual + " drift31=(" + dx + "," + dy + ")");
		return distanceMeters(actual, center);
	}

	private static double distanceMeters(@NonNull LatLon from, @NonNull LatLon to) {
		return MapUtils.getDistance(from, to);
	}

	/** Fresh settle budget for one calibration round or gate retry. */
	private static long phaseDeadline() {
		return SystemClock.uptimeMillis() + PHASE_SETTLE_CAP_MS;
	}

	private void waitForStable(long deadline) {
		// Authoritative path: the core reports quantified progress (resource
		// counts, work queues) and pushes an idle-transition event at frame
		// end — a completed batch is a measurement, not a guess.
		if (waitForStableViaProgressApi(deadline)) {
			return;
		}
		// Fallback for a core without the progress API: frame-id + isIdle
		// polling with a quiet window.
		waitForStableViaPolling(deadline);
	}

	/**
	 * Waits for render completion via the core progress API. Returns true
	 * when a settled state was observed (snapshot: idle, no pending
	 * resources, empty work queues), false when the API is unavailable
	 * (older core) or the deadline ran out — the caller falls back to the
	 * polling heuristic in the latter case too, to keep one exit contract.
	 */
	private boolean waitForStableViaProgressApi(long deadline) {
		// A plain monitor flag instead of a CountDownLatch: the flag is
		// re-armed after every wait, so a transition that arrives while the
		// snapshot still shows pending work wakes the NEXT wait too — a
		// one-shot latch would leave the loop busy-spinning on await(0).
		final Object idleWakeLock = new Object();
		final AtomicBoolean idleWake = new AtomicBoolean(false);
		try {
			offscreenView.setOnIdleStateChangedListener(isIdle -> {
				// Render thread. Registering re-baselines in the core, so
				// this fires only for transitions after the registration —
				// a renderer that is already idle and stays idle reports
				// nothing, which the snapshot probe below covers.
				if (isIdle) {
					idleWake.set(true);
					synchronized (idleWakeLock) {
						idleWakeLock.notifyAll();
					}
				}
			});
		} catch (Throwable e) {
			// NoSuchMethodError/NoClassDefFoundError with an older core AAR,
			// or any binding surprise — degrade to the polling heuristic.
			Log.i(TAG, "render progress API unavailable (" + e.getClass().getSimpleName()
					+ ") — using the frame-id heuristic");
			return false;
		}
		boolean settled = false;
		try {
			int lastReportedPending = -1;
			long lastReportedFrameId = -1;
			while (!isCancelled() && SystemClock.uptimeMillis() < deadline) {
					IMapRenderer.ProgressSnapshot snapshot = offscreenView.getProgressSnapshot();
					if (snapshot == null) {
						// No renderer of our own any more (handed over /
						// released): nothing to wait for here, and the
						// caller's gates will fail loudly on the next
						// raycast anyway.
						Log.w(TAG, "render progress: view lost its renderer — stopping the wait");
						break;
					}
				try {
					if (snapshot.getIdle() && snapshot.getPendingResources() == 0
							&& snapshot.getPendingRequestTasks() == 0
							&& snapshot.getDispatcherQueueSize() == 0) {
						// Fully settled: fill the session bar to its end.
						settled = true;
						reportTileProgress(renderProgressTotalMax, renderProgressTotalMax);
						break;
					}
					// The snapshot's resource set GROWS as batches load (each
					// loaded batch pulls in neighbours) and is REPLACED on
					// every camera nudge (calibration rounds change the
					// viewport). Raw done/total therefore oscillates — track
					// session-wide maxima instead (instance fields: they span
					// all waitForStable invocations of this print): the bar
					// only ever fills, and "N remaining" is one grand total
					// rather than a per-batch count.
					int pending = snapshot.getPendingResources();
					int batchDone = snapshot.getUploadedResources()
							+ snapshot.getUnavailableResources();
					int batchTotal = snapshot.getTotalResources();
					long frameId = snapshot.getFrameId();
					renderProgressDoneMax = Math.max(renderProgressDoneMax, batchDone);
					renderProgressTotalMax = Math.max(renderProgressTotalMax, batchTotal);
					reportTileProgress(renderProgressDoneMax, renderProgressTotalMax);
					if (pending != lastReportedPending || frameId != lastReportedFrameId) {
						reportProgress(renderProgressDoneMax + "/" + renderProgressTotalMax
								+ " resources (" + Math.max(renderProgressTotalMax - renderProgressDoneMax, 0)
								+ " remaining)");
						Log.i(TAG, "render progress: " + pending + " batch-pending, "
								+ renderProgressDoneMax + "/" + renderProgressTotalMax
								+ " session (frame " + frameId + ")");
						lastReportedPending = pending;
						lastReportedFrameId = frameId;
					}
				} finally {
					snapshot.delete();
				}
				// Wake on the idle transition, but re-check the snapshot
				// periodically anyway: the snapshot is the authority, the
				// event is just a prompt wake-up (re-armed after every wait
				// so a transition during pending work wakes the next wait).
				synchronized (idleWakeLock) {
					if (!idleWake.get()) {
						idleWakeLock.wait(FRAME_POLL_MS);
					}
					idleWake.set(false);
				}
			}
		} catch (Throwable e) {
			Log.i(TAG, "render progress API failed (" + e.getClass().getSimpleName()
					+ ") — using the frame-id heuristic");
			return false;
		} finally {
			if (offscreenView != null) {
				offscreenView.setOnIdleStateChangedListener(null);
			}
		}
		if (!settled && offscreenView != null && !offscreenView.isIdle()) {
			Log.w(TAG, "waitForStable(progress api): deadline hit while not idle — "
					+ "proceeding with a possibly incomplete map");
		}
		return settled;
	}

	private void waitForStableViaPolling(long deadline) {
		int lastReported = -1;
		long stableSince = 0;
		String lastReason = null;
		while (!isCancelled() && SystemClock.uptimeMillis() < deadline) {
			int frameId = offscreenView != null ? offscreenView.getFrameId() : -1;
			// The renderer exposes no tile-count total; the monotonic frame
			// id (advancing as loaded data arrives) is the progress signal.
			if (frameId != lastReported) {
				reportProgress("frame " + Math.max(frameId, 0));
				lastReported = frameId;
			}
			// Activity is anything that says work is still pending: a new
			// frame, or the renderer reporting it is not idle (data arriving,
			// symbols re-layout, elevation … — MapRendererView.isIdle(),
			// available since the 5.4 core; getNotIdleReason() tells why).
			// Frame-id quietness alone mistook inter-batch loading gaps for
			// a settled state on slow devices, dropping the label/icon
			// batches that load last (top/left of the raster).
			long now = SystemClock.uptimeMillis();
			boolean idle = offscreenView == null || offscreenView.isIdle();
			// Only real pending work resets the quiet window. Frame advances
			// while the renderer reports idle are cosmetic re-renders of an
			// already-settled scene (a periodic tick can keep producing one
			// every ~10 s forever) — counting them as activity never let the
			// settle complete: on an S25 at 600 DPI isIdle() had been true
			// for minutes while the wait still ran out its whole deadline.
			boolean active = !idle;
			if (active) {
				String reason = offscreenView.getNotIdleReason();
				if (reason != null && !reason.equals(lastReason)) {
					Log.i(TAG, "not idle: " + reason);
					lastReason = reason;
				}
				stableSince = now;
			} else if (now - stableSince >= FRAME_STABLE_MS && now - stableSince > 0) {
				break;
			}
			SystemClock.sleep(FRAME_POLL_MS);
		}
		// Distinguish the normal plateau exit from the deadline fallback: the
		// gates and calibration read renderer state fine either way, but a
		// capture after a timeout may carry half-loaded label batches — say
		// so in the log for field debugging.
		if (offscreenView != null && !offscreenView.isIdle()) {
			Log.w(TAG, "waitForStable: deadline hit while not idle ("
					+ offscreenView.getNotIdleReason() + ") — proceeding with a possibly incomplete map");
		}
	}

	/**
	 * Measures actualGroundWidth / requestedGroundWidth by raycasting the
	 * raster corners through the renderer. Runs on the UI thread.
	 */
	@Nullable
	private Double measureCoverageRatioOnUi() {
		final CountDownLatch latch = new CountDownLatch(1);
		final Double[] ratioHolder = new Double[]{null};
		mainHandler.post(() -> {
			ratioHolder[0] = measureCoverageRatio();
			latch.countDown();
		});
		try {
			latch.await(3, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		return ratioHolder[0];
	}

	private void adjustZoomOnUiThread(double deltaZoom) {
		final CountDownLatch latch = new CountDownLatch(1);
		mainHandler.post(() -> {
			// Base on the last requested fractional zoom, not getZoom():
			// the core's getter includes a surface/terrain offset that
			// drifts as elevation tiles load, which poisoned the
			// calibration's delta and froze it at a wrong coverage.
			if (offscreenView != null) {
				applyFractionalZoom(lastTargetFractionalZoom + deltaZoom);
			}
			latch.countDown();
		});
		try {
			latch.await(2, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/**
	 * Applies a fractional zoom, decomposed into {@code zoomLevel +
	 * visualZoom} with round-to-nearest — identical to the EyePiece CLI and
	 * the plain float setZoom path. Round (not ceil) keeps the fraction in
	 * ±0.5, so visualZoom stays near 1.0 where the core's zoom resolution
	 * and its min-zoom clamps behave; a ceil decomposition pushed visualZoom
	 * against its 0.5 lower bound on 1:10000 maps and the calibration
	 * could no longer correct the coverage. The ground coverage stays exact
	 * because zoomLevel + visualZoom-fraction equals the requested
	 * fractional zoom.
	 */
	private void applyFractionalZoom(double fractionalZoom) {
		int zoomLevel = (int) Math.round(fractionalZoom);
		float fraction = (float) (fractionalZoom - zoomLevel); // [-0.5, +0.5]
		// Inverse of MapRendererView.getZoom(): fraction >= 0 maps to
		// visualZoom in [1, 2], fraction < 0 to visualZoom in [0.5, 1).
		float visualZoom = fraction >= 0f ? 1f + fraction : 1f + fraction / 2f;
		lastTargetFractionalZoom = fractionalZoom;
		if (offscreenView != null) {
			offscreenView.setZoom(ZoomLevel.swigToEnum(zoomLevel), visualZoom);
		}
		Log.i(TAG, "setZoom: fractional=" + fractionalZoom + " zoomLevel=" + zoomLevel
				+ " visualZoom=" + visualZoom);
	}

	/** Runs on the UI thread; null when the raycast failed. */
	@Nullable
	private Double measureCoverageRatio() {
		if (offscreenView == null) {
			return null;
		}
		int w = rasterWidthPx();
		int h = rasterHeightPx();
		LatLon tl = NativeUtilities.getLatLonFromPixel(offscreenView, null, 0, 0);
		LatLon tr = NativeUtilities.getLatLonFromPixel(offscreenView, null, w, 0);
		LatLon bl = NativeUtilities.getLatLonFromPixel(offscreenView, null, 0, h);
		LatLon br = NativeUtilities.getLatLonFromPixel(offscreenView, null, w, h);
		if (tl == null || tr == null || bl == null || br == null) {
			return null;
		}
		// Measure both edges per axis and average — the same spirit as the
		// UTM-quadrilateral averaging used before, without the projection
		// dependency (the zoom scales both axes together anyway).
		double measuredWidth = (MapUtils.getDistance(tl, tr) + MapUtils.getDistance(bl, br)) / 2.0;
		double measuredHeight = (MapUtils.getDistance(tl, bl) + MapUtils.getDistance(tr, br)) / 2.0;
		Log.i(TAG, "coverage measure: measured=" + measuredWidth + "x" + measuredHeight
				+ " requested=" + widthMeters + "x" + heightMeters);
		if (measuredWidth <= 0 || measuredHeight <= 0) {
			return null;
		}
		// Blend both axes (the zoom scales them together in the renderer).
		return (measuredWidth / widthMeters + measuredHeight / heightMeters) / 2.0;
	}

	@Override
	public void onUpdateFrame(@NonNull MapRendererView mapRendererView) {
	}

	@Override
	public void onFrameReady(@NonNull MapRendererView mapRendererView) {
		frameReady = true;
	}

	/**
	 * Runs on the UI thread. The renderer has been observed to alternate
	 * between two camera states — the corrected one and one ~1.5 km off — on
	 * consecutive raycasts, so a single sample is a coin flip. Sample the
	 * centre several times (the cleanest sample decides), then verify one
	 * corner burst (all five raycasts of a burst land within the same camera
	 * state) before grabbing the bitmap in the very same window.
	 *
	 * Fail-loud rules instead of the old silent fallbacks:
	 * - a drift beyond the overscan margin means the raster cannot cover the
	 *   map frame — delivering it would print blank bands;
	 * - missing raycast corners mean the georeference would be an assumption,
	 *   not a measurement — a mis-stated georef silently shifts every grid
	 *   line against the map features.
	 */
	private void captureNow(int attempt) {
		if (delivered) return;
		if (isCancelled()) {
			finish();
			return;
		}
		if (offscreenView == null) return;
		reportProgress("Waiting for a stable frame (attempt " + (attempt + 1)
				+ "/" + (CAPTURE_RETRIES + 1) + ")");
		int w = rasterWidthPx();
		int h = rasterHeightPx();
		double bestDrift = sampleBestDriftOffUi(w, h);
		Log.i(TAG, "capture gate " + attempt + ": bestDrift=" + bestDrift + " m (" + DRIFT_SAMPLES + " samples)");
		if (bestDrift > centerToleranceMeters() && attempt < CAPTURE_RETRIES) {
			if (bestDrift != Double.MAX_VALUE) {
				// Nudge the target by the residual offset and let a fresh
				// frame settle before the next gate.
				LatLon actual = NativeUtilities.getLatLonFromPixel(offscreenView, null, w / 2, h / 2);
				if (actual != null) {
					PointI actual31 = NativeUtilities.getPoint31FromLatLon(actual);
					PointI wanted31 = NativeUtilities.getPoint31FromLatLon(center);
					PointI target31 = offscreenView.getTarget();
					if (target31 != null) {
						// Slide the actual target by the observed offset;
						// deriving the base from `center` would silently
						// assume the target still sits at the centre.
						offscreenView.setMapTargetLocation(new PointI(
								target31.getX() + wanted31.getX() - actual31.getX(),
								target31.getY() + wanted31.getY() - actual31.getY()));
					}
				}
			}
			mainHandler.postDelayed(() -> {
				// The nudge above can shift the viewport onto unloaded
				// territory: its tile and label batches only start loading
				// now. Capturing on a fixed timer raced the loader — the
				// raycast gates pass without map data, so the capture went
				// through while the last-loaded batches (top/left of the
				// raster) were still empty. Wait for real quiescence (frames
				// quiet AND the renderer idle) before the next gate, off the
				// UI thread.
				Thread waiter = new Thread(() -> {
					waitForStable(phaseDeadline());
					app.runInUIThread(() -> captureNow(attempt + 1));
				}, "TerrainGateStabilize");
				waiter.start();
			}, CAPTURE_RETRY_DELAY_MS);
			return;
		}
		// Verified window: a self-consistent burst (centre before and after the
		// corners, and the corner average agreeing with both) proves the five
		// raycasts saw one camera state; then the bitmap is grabbed inside the
		// very same window.
		for (int burst = 0; burst < CAPTURE_BURSTS; burst++) {
			LatLon ctr1 = NativeUtilities.getLatLonFromPixel(offscreenView, null, w / 2, h / 2);
			LatLon tl = NativeUtilities.getLatLonFromPixel(offscreenView, null, 0, 0);
			LatLon tr = NativeUtilities.getLatLonFromPixel(offscreenView, null, w, 0);
			LatLon bl = NativeUtilities.getLatLonFromPixel(offscreenView, null, 0, h);
			LatLon br = NativeUtilities.getLatLonFromPixel(offscreenView, null, w, h);
			LatLon ctr2 = NativeUtilities.getLatLonFromPixel(offscreenView, null, w / 2, h / 2);
			if (ctr1 == null || ctr2 == null || tl == null || tr == null || bl == null || br == null) {
				Log.w(TAG, "burst " + burst + ": raycast failed — refusing to guess the georeference");
				continue;
			}
			LatLon cornerAvg = new LatLon(
					(tl.getLatitude() + tr.getLatitude() + bl.getLatitude() + br.getLatitude()) / 4.0,
					(tl.getLongitude() + tr.getLongitude() + bl.getLongitude() + br.getLongitude()) / 4.0);
			// The Mercator viewport's corner average sits slightly off the UTM
			// rectangle centre; the offset grows with coverage (~2 m at
			// 1:25000 portrait, ~2.1 m at 1:50000 landscape — well under
			// 0.05 mm on paper). Scale the agreement window with the coverage
			// so the check still catches camera-state flips (~1.5 km apart)
			// without rejecting large maps for a systematic offset.
			double cornerAgreementMeters = Math.max(2.0,
					0.002 * Math.max(widthMeters, heightMeters));
			boolean stable = distanceMeters(ctr1, ctr2) <= 2.0
					&& distanceMeters(ctr1, cornerAvg) <= cornerAgreementMeters
					&& distanceMeters(ctr1, center) <= centerToleranceMeters();
			boolean covered = rasterCoversMapFrame(tl, tr, br, bl);
			Log.i(TAG, "burst " + burst + ": stable=" + stable + " covered=" + covered
					+ " drift=" + distanceMeters(ctr1, center) + " m center=" + ctr1);
			if (stable && covered) {
				Bitmap bitmap = offscreenView.getBitmap();
				if (bitmap == null) {
					Log.w(TAG, "getBitmap returned null in a verified window");
					continue;
				}
				// Post-capture same-state gate: re-raycast the centre right
				// after the bitmap was grabbed. If the camera state flipped
				// between the corner raycasts and the frame grab, the bitmap
				// content would not match the georef corners above — deliver
				// nothing in that case, retry in a fresh window instead.
				LatLon ctr3 = NativeUtilities.getLatLonFromPixel(offscreenView, null, w / 2, h / 2);
				double sameStateDeltaM = ctr3 == null ? -1.0 : distanceMeters(ctr1, ctr3);
				if (ctr3 != null && sameStateDeltaM > centerToleranceMeters()) {
					Log.w(TAG, String.format("burst %d: camera state flipped after the frame grab " +
							"(postCaptureDeltaM=%.1f) — discarding the bitmap", burst, sameStateDeltaM));
					bitmap.recycle();
					continue;
				}
				MapGeoref georef = new MapGeoref(tl, tr, br, bl, w, h);
				Log.i(TAG, "captured in verified window: bitmapPx=" + w + "x" + h
						+ " zoom=" + offscreenView.getZoom()
						+ " corners: tl=" + tl + " tr=" + tr + " br=" + br + " bl=" + bl
						+ String.format(" postCaptureDeltaM=%.1f", sameStateDeltaM));
				delivered = true;
				restore();
				reportProgress("Captured");
				listener.onRendered(new RenderResult(bitmap, georef));
				return;
			}
		}
		if (attempt < CAPTURE_RETRIES) {
			mainHandler.postDelayed(() -> captureNow(attempt + 1), CAPTURE_RETRY_DELAY_MS);
			return;
		}
		Log.w(TAG, "no verified capture window after " + (CAPTURE_RETRIES + 1)
				+ " attempts — failing instead of delivering a mis-georeferenced map");
		restore();
		listener.onRendered(null);
	}

	/**
	 * Runs the drift sampling on a worker thread: the native raycasts and the
	 * inter-sample sleeps must not block the UI thread (captureNow runs on
	 * main). Bounded join — a timed-out sampler keeps filling best[0] in the
	 * background, which is harmless: the caller only reads a possibly stale
	 * value and the gate re-verifies on the next attempt.
	 */
	private double sampleBestDriftOffUi(int w, int h) {
		final MapRendererView view = offscreenView;
		if (view == null) {
			return Double.MAX_VALUE;
		}
		final double[] best = {Double.MAX_VALUE};
		Thread sampler = new Thread(() -> {
			for (int i = 0; i < DRIFT_SAMPLES && !isCancelled(); i++) {
				LatLon sample = NativeUtilities.getLatLonFromPixel(view, null, w / 2, h / 2);
				if (sample != null) {
					double drift = distanceMeters(sample, center);
					best[0] = Math.min(best[0], drift);
				}
				if (best[0] <= centerToleranceMeters()) {
					break;
				}
				SystemClock.sleep(DRIFT_SAMPLE_INTERVAL_MS);
			}
		}, "TerrainGateSample");
		sampler.start();
		try {
			sampler.join(10000);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		return best[0];
	}

	/**
	 * The centre may wander as long as the raster rectangle (georeferenced by
	 * its true raycast corners) still contains the printed map frame
	 * ({@code params} map area centred at the requested centre); beyond that
	 * the map would show blank bands inside the frame.
	 */
	private double maxTolerableDriftMeters() {
		double marginX = (widthMeters - request.frameWidthMeters) / 2.0;
		double marginY = (heightMeters - request.frameHeightMeters) / 2.0;
		return Math.max(1.0, Math.min(marginX, marginY));
	}

	/**
	 * Coverage check of the map frame inside the raster rectangle: the frame
	 * is an axis-aligned rectangle around the requested centre, so the
	 * raster must reach at least half the frame size in every cardinal
	 * direction (measured with the haversine metric along the centre's
	 * parallel/meridian — at print scales the difference to a planar
	 * rect-in-rect test is far below the tolerance).
	 */
	private boolean rasterCoversMapFrame(@NonNull LatLon tl, @NonNull LatLon tr,
	                                     @NonNull LatLon br, @NonNull LatLon bl) {
		double lat = center.getLatitude();
		double lon = center.getLongitude();
		double minLat = Math.min(Math.min(tl.getLatitude(), tr.getLatitude()),
				Math.min(br.getLatitude(), bl.getLatitude()));
		double maxLat = Math.max(Math.max(tl.getLatitude(), tr.getLatitude()),
				Math.max(br.getLatitude(), bl.getLatitude()));
		double minLon = Math.min(Math.min(tl.getLongitude(), tr.getLongitude()),
				Math.min(br.getLongitude(), bl.getLongitude()));
		double maxLon = Math.max(Math.max(tl.getLongitude(), tr.getLongitude()),
				Math.max(br.getLongitude(), bl.getLongitude()));
		double halfW = request.frameWidthMeters / 2.0;
		double halfH = request.frameHeightMeters / 2.0;
		boolean covered = MapUtils.getDistance(lat, lon, lat, maxLon) >= halfW
				&& MapUtils.getDistance(lat, lon, lat, minLon) >= halfW
				&& MapUtils.getDistance(lat, lon, maxLat, lon) >= halfH
				&& MapUtils.getDistance(lat, lon, minLat, lon) >= halfH;
		if (!covered) {
			Log.w(TAG, "frame not covered: raster lat[" + minLat + "," + maxLat
					+ "] lon[" + minLon + "," + maxLon + "] vs frame "
					+ request.frameWidthMeters + "x" + request.frameHeightMeters + " m");
		}
		return covered;
	}

	/** User-content layers whose symbol providers the print basemap keeps. */
	private static boolean isPrintOverlayLayer(@NonNull OsmandMapLayer layer) {
		return layer instanceof GPXLayer || layer instanceof FavouritesLayer
				|| layer instanceof MapMarkersLayer || layer instanceof TransportStopsLayer;
	}

	/** Detaches every map layer's frame listener from the offscreen view. */
	private void detachLayerFrameListeners() {
		for (OsmandMapLayer layer : tileView.getLayers()) {
			if (layer instanceof MapRendererViewListener) {
				offscreenView.removeListener((MapRendererViewListener) layer);
			}
			if (layer instanceof PointLocationLayer) {
				locationLayer = (PointLocationLayer) layer;
			}
		}
	}

	private int rasterWidthPx() {
		return request.widthPx;
	}

	private int rasterHeightPx() {
		return request.heightPx;
	}

	/**
	 * Refuse early with a hint to lower the resolution instead of OOMing
	 * mid-render. The budget is checked against really available RAM, not
	 * the Java {@code memoryClass}: on Android 8+ bitmap pixels are
	 * allocated in the native heap (like the GL framebuffer and the
	 * frame-reader copy). Three bitmaps coexist at capture time (EGL surface
	 * + frame-reader copy + delivered bitmap), so the peak is budgeted at
	 * 3× one bitmap, capped at half of the available memory; the frame
	 * read-back buffer itself is a Java direct buffer bounded by the heap
	 * growth limit.
	 */
	public static boolean isBitmapSizeAllowed(@NonNull OsmandApplication app, int widthPx, int heightPx) {
		android.app.ActivityManager am = (android.app.ActivityManager)
				app.getSystemService(android.content.Context.ACTIVITY_SERVICE);
		long bytes = (long) widthPx * heightPx * 4;
		long peakBytes = bytes * 3;
		long maxBytes = 512L * 1024 * 1024;
		if (am != null) {
			android.app.ActivityManager.MemoryInfo info = new android.app.ActivityManager.MemoryInfo();
			am.getMemoryInfo(info);
			long availBudget = (long) (info.availMem * 0.5);
			maxBytes = Math.max(maxBytes, Math.min(availBudget, 4L * 1024 * 1024 * 1024));
			long heapBudget = (long) am.getLargeMemoryClass() * 1024 * 1024 * 45 / 100;
			if (bytes > heapBudget) {
				return false;
			}
		}
		return peakBytes <= maxBytes;
	}

	/** Fails the render: restores the app state and delivers a null result. */
	private void finish() {
		if (delivered) return;
		delivered = true;
		Log.w(TAG, "finish(): failed");
		mainHandler.removeCallbacksAndMessages(null);
		restore();
		listener.onRendered(null);
	}

	private void restore() {
		// The render presentation is going away: layers rebuilding providers
		// from now on do it for the live screen density again.
		if (request.renderScaleListener != null) {
			request.renderScaleListener.accept(1.0f);
		}
		if (offscreenView != null) {
			// Defence in depth: waitForStable's finally normally unregisters
			// the idle listener, but a bail-out that skips it must not let
			// the callback ride the renderer hand-back into the live map.
			try {
				offscreenView.setOnIdleStateChangedListener(null);
			} catch (Throwable e) {
				Log.w(TAG, "restore: clearing the idle listener failed", e);
			}
			if (listenerAttached) {
				// MapRendererView.removeListener() locks on its _mapRenderer
				// field, which is null when setupRenderer never completed —
				// only detach after a successful setup (the flag's write and
				// read both happen on the main thread).
				try {
					offscreenView.removeListener(this);
				} catch (RuntimeException e) {
					Log.w(TAG, "removeListener failed on teardown", e);
				}
				listenerAttached = false;
			}
			if (printContext != null) {
				printContext.setMapRendererView(null);
			}
			if (mainRendererView != null) {
				// Hand the EGL renderer back to the main view exactly like the
				// Android Auto → phone transition does. The handed-over EGL
				// thread now belongs to the main view again.
				mainRendererView.setupRenderer(app, 0, 0, offscreenView);
			}
			// Re-attach the main map BEFORE tearing the offscreen view down:
			// setMapRenderer() unconditionally strips the previous view's
			// providers through its internal renderer, so the offscreen view
			// must still be functional here.
			reattachMainMap();
			// Reclaim this view's own heavy state before dropping it. Without
			// this, repeated prints pile up per-print W×H×4 direct buffers
			// until a later print OOMs inside setupRenderer()'s
			// allocateDirect (the buffer is charged to the heap growth
			// limit), and the render callbacks that setupRenderer() pinned
			// natively keep the whole view reachable.
			// - disableFrameReader() drops the frame read-back buffer
			//   (_byteBuffer) immediately, so its memory frees at the next
			//   collection instead of living as long as the view;
			// - stopRenderer() cannot touch the main view's renderer: after
			//   the hand-over above this view is flagged isHandedOver, so the
			//   call only clears the stale _mapRenderer/EGL-thread references
			//   and unpins this view's RenderRequestCallback and GPU-worker
			//   prologue/epilogue from the (surviving) native renderer. On
			//   the failed-setup path (no renderer at all) it degrades to the
			//   same unpins and a logged warning.
			offscreenView.disableFrameReader();
			offscreenView.stopRenderer();
			offscreenView = null;
		} else {
			// The render failed before the offscreen view existed (e.g. the
			// raster size was refused in step1) — the main map is still
			// detached from step1's freeze and must be re-attached here.
			reattachMainMap();
		}
		printContext = null;
		if (locationDetached && locationLayer != null) {
			// Sensors were detached for the render (step2) — reattach once
			// the main map is live again.
			app.getLocationProvider().addLocationListener(locationLayer);
			app.getLocationProvider().addCompassListener(locationLayer);
		}
		locationLayer = null;
		locationDetached = false;
		if (savedContext != null) {
			// Recreate the global context with the saved density and bind it to
			// the main view. Note: use the NEW instance — setMapRendererView on
			// the old one would early-return (it still refers to the main view)
			// and the raster providers would never come back.
			NativeCoreContext.setMapRendererContext(app, savedDensity);
			MapRendererContext restoredContext = NativeCoreContext.getMapRendererContext();
			if (restoredContext != null) {
				// When the supersampling matches the device density, the print
				// ran on the live map's own context instance — drop the print
				// presentation overrides and rebuild, so the live map resumes
				// with the user's settings (a fresh instance is unaffected:
				// clearing is a no-op and the rebuild keeps its presentation).
				restoredContext.setMapDensityOverride(null);
				restoredContext.setSymbolsScaleOverride(null);
				restoredContext.updateMapSettings(false);
				if (mainRendererView != null) {
					restoredContext.setMapRendererView(mainRendererView);
				}
			}
		}
		tileView = null;
		// Resume the camera-driving sensors only after the main map is fully
		// restored — the first GPS fix after un-pausing re-links and moves the
		// (now live) map to the current position.
		if (trackingPausedByUs) {
			trackingPausedByUs = false;
			MapViewTrackingUtilities tracking = app.getMapViewTrackingUtilities();
			if (tracking != null) {
				tracking.setTrackingPaused(false);
				if (trackingWasLinkedToLocation) {
					tracking.setMapLinkedToLocation(true);
				}
			}
		}
		// The EGL hand-over leaves the main renderer waiting for its first
		// frame request. After a successful capture the just-drawn frame acts
		// as one; on the cancel/fail paths nothing else triggers a redraw and
		// the map stays blank until the user happens to touch it — nudge it
		// explicitly (queued after this method finishes the teardown).
		app.runInUIThread(() -> app.getOsmandMap().getMapView().refreshMap());
	}

	/**
	 * Re-attaches the main map to the main renderer view; the layers migrate
	 * their providers back. Nulls {@code tileView} afterwards, so at most one
	 * call per restore has an effect (the offscreen branch and the no-view
	 * branch are mutually exclusive, this guards against future reordering).
	 */
	private void reattachMainMap() {
		if (tileView != null && mainRendererView != null) {
			tileView.setMapRenderer(mainRendererView, false);
			// The reattach resets the zoom float part, and gestures or the
			// offscreen renderer's camera can leave the tile box somewhere
			// else mid-render — put the map back exactly where the print
			// started, after the renderer is back in place.
			tileView.setZoomWithFloatPart(savedBaseZoom, savedZoomFloatPart);
			tileView.setLatLon(savedLatitude, savedLongitude);
			tileView = null;
		}
	}
}
