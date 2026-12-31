package net.osmand.plus.auto;

import static net.osmand.plus.views.OsmandMapTileView.DEFAULT_ELEVATION_ANGLE;
import static net.osmand.plus.views.MapViewWithLayers.SYMBOLS_UPDATE_INTERVAL;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Message;
import android.util.Log;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.AppManager;
import androidx.car.app.CarContext;
import androidx.car.app.HostException;
import androidx.car.app.SurfaceCallback;
import androidx.car.app.SurfaceContainer;
import androidx.car.app.annotations.RequiresCarApi;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;

import net.osmand.Location;
import net.osmand.core.android.AtlasMapRendererView;
import net.osmand.core.android.MapRendererContext;
import net.osmand.core.android.MapRendererView;
import net.osmand.core.android.MapRendererView.MapRendererViewListener;
import net.osmand.core.jni.AreaI;
import net.osmand.core.jni.PointI;
import net.osmand.core.jni.ZoomLevel;
import net.osmand.data.RotatedTileBox;
import net.osmand.plus.AppInitEvents;
import net.osmand.plus.AppInitializeListener;
import net.osmand.plus.AppInitializer;
import net.osmand.plus.OsmAndConstants;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.auto.views.CarSurfaceView;
import net.osmand.plus.helpers.MapDisplayPositionManager;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.views.OsmandMapTileView;
import net.osmand.plus.views.OsmandMapTileView.ElevationListener;
import net.osmand.plus.views.corenative.NativeCoreContext;
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings;

import java.util.concurrent.atomic.AtomicReference;

/**
 * A very simple implementation of a renderer for the app's background surface.
 */
public final class SurfaceRenderer implements DefaultLifecycleObserver, MapRendererViewListener, ElevationListener {
	private static final String TAG = "SurfaceRenderer";

	public static final float MIN_ALLOWED_ELEVATION_ANGLE_AA = 20;

	private static final double VISIBLE_AREA_Y_MIN_DETECTION_SIZE = 1.025;
	private static final int MAP_RENDER_MESSAGE = OsmAndConstants.UI_HANDLER_MAP_VIEW + 7;
	private static final int MAX_FRAME_RATE = 20;
	public static final int PINCH_TO_ZOOM_ITERATION_DELAY = 200;

	private final CarContext carContext;
	private final CarSurfaceView surfaceView;
	private final Object mapRatioOwner = new Object();
	@Nullable
	private OsmandMapTileView mapView;
	private final Handler handler;
	private final AtomicReference<PointI> pendingMapCenter = new AtomicReference<>();

	@Nullable
	private AtlasMapRendererView offscreenMapRendererView;
	@Nullable
	private Surface surface;
	@Nullable
	private SurfaceContainer surfaceContainer;

	@Nullable
	private Rect visibleArea;
	@Nullable
	private Rect stableArea;

	private float cachedRatioY = 0f;
	private float cachedDefaultRatioY = 0f;

	private boolean darkMode;

	private SurfaceRendererCallback callback;

	public void setCallback(@Nullable SurfaceRendererCallback callback) {
		this.callback = callback;
	}

	public void removeCallback(@NonNull SurfaceRendererCallback callback) {
		if (this.callback == callback) {
			this.callback = null;
		}
	}

	public interface SurfaceRendererCallback {
		void onFrameRendered(@NonNull Canvas canvas, @NonNull Rect visibleArea, @NonNull Rect stableArea);
		void onElevationChanging(float angle);

		default void onMapClick(float x, float y) {
		}
	}

	private void changeVisibleArea(@NonNull Rect visibleArea) {
		Log.i(TAG, "Visible area changed " + surface + ". stableArea: "
				+ stableArea + " visibleArea:" + visibleArea);
		SurfaceRenderer.this.visibleArea = visibleArea;
		if (!visibleArea.isEmpty() && mapView != null && surfaceContainer != null) {
			MapDisplayPositionManager displayPositionManager = getDisplayPositionManager();

			int visibleAreaHeight = visibleArea.height();
			int containerWidth = surfaceContainer.getWidth();
			int containerHeight = surfaceContainer.getHeight();

			int centerX = visibleArea.centerX();
			float ratioY = cachedRatioY;
			float defaultRatioY = displayPositionManager.getNavigationMapPosition().getRatioY();
			if (defaultRatioY != cachedDefaultRatioY || (float) containerHeight / visibleAreaHeight > VISIBLE_AREA_Y_MIN_DETECTION_SIZE) {
				float centerY = (visibleAreaHeight * defaultRatioY) + visibleArea.top;
				ratioY = centerY / containerHeight;
				cachedRatioY = ratioY;
				cachedDefaultRatioY = defaultRatioY;
			}
			displayPositionManager.setCustomMapRatio((float) centerX / containerWidth, ratioY, mapRatioOwner);
			if (offscreenMapRendererView != null) {
				pendingMapCenter.set(new PointI(centerX, (int) (ratioY * containerHeight)));
				offscreenMapRendererView.requestRender();
			}
			mapView.refreshMap();
		}
		renderFrame();
	}

	public final SurfaceCallback mSurfaceCallback = new SurfaceCallback() {
		@Override
		public void onSurfaceAvailable(@NonNull SurfaceContainer surfaceContainer) {
			synchronized (SurfaceRenderer.this) {
				Log.i(TAG, "Surface available " + surfaceContainer);
				if (surface != null) {
					surface.release();
				}

				SurfaceRenderer.this.surfaceContainer = surfaceContainer;
				surface = surfaceContainer.getSurface();
				surfaceView.setSurfaceParams(surfaceContainer.getWidth(), surfaceContainer.getHeight(), surfaceContainer.getDpi());

				if (visibleArea != null) {
					changeVisibleArea(visibleArea);
				}

				darkMode = isNightMode();
				OsmandMapTileView mapView = SurfaceRenderer.this.mapView;
				if (mapView != null) {
					mapView.setupRenderingView();
				}
				renderFrame();
			}
		}

		@Override
		public void onVisibleAreaChanged(@NonNull Rect visibleArea) {
			synchronized (SurfaceRenderer.this) {
				changeVisibleArea(visibleArea);
			}
		}

		@Override
		public void onStableAreaChanged(@NonNull Rect stableArea) {
			synchronized (SurfaceRenderer.this) {
				Log.i(TAG, "Stable area changed " + surface + ". stableArea: "
						+ stableArea + " visibleArea:" + visibleArea);
				SurfaceRenderer.this.stableArea = stableArea;
				renderFrame();
			}
		}

		@Override
		public void onSurfaceDestroyed(@NonNull SurfaceContainer surfaceContainer) {
			synchronized (SurfaceRenderer.this) {
				Log.i(TAG, "Surface destroyed");
				SurfaceRenderer.this.surfaceContainer = null;
				pendingMapCenter.set(null);
				if (surface != null) {
					surface.release();
					surface = null;
				}
				OsmandMapTileView mapView = SurfaceRenderer.this.mapView;
				if (mapView != null) {
					getDisplayPositionManager().restoreMapRatio(mapRatioOwner);
					mapView.setupRenderingView();
				}
			}
		}

		@Override
		@RequiresCarApi(5)
		public void onClick(float x, float y) {
			SurfaceRendererCallback callback = SurfaceRenderer.this.callback;
			if (callback != null) {
				callback.onMapClick(x, y);
			}
		}

		@Override
		public void onScroll(float distanceX, float distanceY) {
			synchronized (SurfaceRenderer.this) {
				OsmandMapTileView mapView = SurfaceRenderer.this.mapView;
				if (mapView != null) {
					mapView.scrollMap(distanceX, distanceY);
				}
			}
		}

		@Override
		public void onFling(float velocityX, float velocityY) {
			OsmandMapTileView mapView = SurfaceRenderer.this.mapView;
			if (mapView != null) {
				mapView.flingMap(0, 0, velocityX, velocityY);
			}
		}

		long lastScaleTime = 0;
		Boolean lastZoomDirection;

		@Override
		public void onScale(float focusX, float focusY, float scaleFactor) {
			boolean zoomDirection = scaleFactor > 1;
			if (System.currentTimeMillis() - lastScaleTime > PINCH_TO_ZOOM_ITERATION_DELAY || lastZoomDirection == null || lastZoomDirection != zoomDirection) {
				handleScale(focusX, focusY, scaleFactor);
				lastScaleTime = System.currentTimeMillis();
				lastZoomDirection = zoomDirection;
			}
		}
	};

	public SurfaceRenderer(@NonNull CarContext carContext, @NonNull Lifecycle lifecycle) {
		this.handler = new Handler();
		this.carContext = carContext;
		this.surfaceView = new CarSurfaceView(carContext, this);
		lifecycle.addObserver(this);
	}

	private void sendRenderFrameMsg() {
		if (!handler.hasMessages(MAP_RENDER_MESSAGE)) {
			Message msg = Message.obtain(handler, () -> {
				handler.removeMessages(MAP_RENDER_MESSAGE);
				renderFrame();
			});
			msg.what = MAP_RENDER_MESSAGE;
			handler.sendMessage(msg);
		}
	}

	@Override
	public void onCreate(@NonNull LifecycleOwner owner) {
		Log.i(TAG, "SurfaceRenderer created");
		try {
			carContext.getCarService(AppManager.class).setSurfaceCallback(mSurfaceCallback);
		} catch (SecurityException | HostException e) {
			Log.e(TAG, "setSurfaceCallback failed ", e);
		}
	}

	/**
	 * Callback called when the car configuration changes.
	 */
	public void onCarConfigurationChanged() {
		boolean newDarkMode = isNightMode();
		if (darkMode != newDarkMode && mapView != null) {
			mapView.refreshMap(true);
		}
		renderFrame();
	}

	@Override
	public void onUpdateFrame(MapRendererView mapRendererView) {
		// Move the vanishing point and the map target together before the core prepares this frame.
		PointI center = pendingMapCenter.getAndSet(null);
		if (center != null) {
			int x = center.getX();
			int halfWidth = Math.max(x, mapRendererView.getWindowWidth() - x);
			mapRendererView.setViewport(new AreaI(0, x - halfWidth, mapRendererView.getWindowHeight(), x + halfWidth), false);
			mapRendererView.setMapTarget(center, mapRendererView.getTarget());
		}
	}

	/**
	 * Callback called when OpenGL rendering result is ready and needs to be drawn on output canvas.
	 */
	@Override
	public void onFrameReady(MapRendererView mapRendererView) {
		//renderFrame();
		sendRenderFrameMsg();
	}

	/**
	 * Handles the map zoom-in and zoom-out events.
	 */
	public void handleScale(float focusX, float focusY, float scaleFactor) {
		synchronized (this) {
			float x = focusX;
			float y = focusY;
			Rect visibleArea = this.visibleArea;
			if (visibleArea != null) {
				// If a focal point value is negative, use the center point of the visible area.
				if (x < 0) {
					x = visibleArea.centerX();
				}
				if (y < 0) {
					y = visibleArea.centerY();
				}
			}
			OsmandMapTileView mapView = this.mapView;
			if (mapView != null) {
				if (scaleFactor > 1) {
					mapView.zoomInAndAdjustTiltAngle();
				} else if (scaleFactor < 1) {
					mapView.zoomOutAndAdjustTiltAngle();
				}
			}
		}
	}

	/**
	 * Handles the map 2D/3D button press events.
	 */
	public void handleTilt() {
		synchronized (this) {
			if (mapView != null && mapView.getAnimatedDraggingThread() != null && offscreenMapRendererView != null) {
				int adjustedTiltAngle = mapView.getAdjustedTiltAngle(mapView.getZoom(), true);
				float newAngle = mapView.getElevationAngle() < DEFAULT_ELEVATION_ANGLE ? DEFAULT_ELEVATION_ANGLE : adjustedTiltAngle;
				getApp().getSettings().setLastKnownMapElevation(newAngle);
				mapView.getAnimatedDraggingThread().startTilting(newAngle, 0.0f);
			}
		}
	}

	/**
	 * Handles the map re-centering events.
	 */
	public void handleRecenter() {
		OsmandMapTileView mapView = this.mapView;
		if (mapView != null) {
			mapView.backToLocation();
		}
	}

	/**
	 * Updates the location coordinate string drawn on the surface.
	 */
	public void updateLocation(@Nullable Location location) {
		//renderFrame();
	}

	@NonNull
	private MapDisplayPositionManager getDisplayPositionManager() {
		return getApp().getMapViewTrackingUtilities().getMapDisplayPositionManager();
	}

	@NonNull
	private OsmandApplication getApp() {
		return (OsmandApplication) carContext.getApplicationContext();
	}

	@Nullable
	public OsmandMapTileView getMapView() {
		return mapView;
	}

	public void setMapView(@Nullable OsmandMapTileView mapView) {
		if (mapView == null) {
			stopOffscreenRenderer();
			return;
		}
		this.mapView = mapView;
		if (surface != null) {
			mapView.setView(surfaceView);
		}
		// The renderer needs only the native core, like the phone map (OsmandMapTileView.setupRenderingView):
		// waiting for the whole app init would show the non-OpenGL map with 2D icons for several seconds
		if (getApp().isApplicationInitializing() && !NativeCoreContext.isInit()) {
			getApp().getAppInitializer().addListener(new AppInitializeListener() {
				@Override
				public void onProgress(@NonNull AppInitializer init, @NonNull AppInitEvents event) {
					if (event == AppInitEvents.NATIVE_OPEN_GL_INITIALIZED) {
						init.removeListener(this);
						setupOffscreenRenderer();
					}
				}

				@Override
				public void onFinish(@NonNull AppInitializer init) {
					init.removeListener(this);
					setupOffscreenRenderer();
				}
			});
		} else
			setupOffscreenRenderer();
	}

	public synchronized void setupOffscreenRenderer() {
		Log.i(TAG, "setupOffscreenRenderer");
		if (mapView == null) {
			return;
		}
		if (getApp().useOpenGlRenderer()) {
			if (surface != null && surface.isValid()) {
				if (offscreenMapRendererView != null) {
					MapRendererContext mapRendererContext = NativeCoreContext.getMapRendererContext();
					if (mapRendererContext != null && mapRendererContext.getMapRendererView() != offscreenMapRendererView) {
						// The context doesn't refer to the view anymore: either the phone took its
						// renderer over, or recreateAndroidAutoRenderer() dropped it. In the latter
						// case the renderer is still alive and nothing else is going to stop it
						if (mapView != null && mapView.getMapRenderer() == offscreenMapRendererView) {
							mapView.detachMapRenderer();
						}
						offscreenMapRendererView.stopRenderer();
						offscreenMapRendererView = null;
					}
				}
				// The offscreen pixel buffer keeps the size it was created with, so a new surface
				// of another size or density needs a new view, which takes the renderer over
				AtlasMapRendererView resizedRendererView = null;
				if (offscreenMapRendererView != null && isOffscreenRendererSizeChanged(offscreenMapRendererView)) {
					Log.i(TAG, "Offscreen renderer " + offscreenMapRendererView.getWindowWidth() + "x"
							+ offscreenMapRendererView.getWindowHeight() + " is recreated for " + getWidth() + "x" + getHeight());
					resizedRendererView = offscreenMapRendererView;
					offscreenMapRendererView = null;
				}
				if (offscreenMapRendererView == null) {
					MapRendererContext mapRendererContext = NativeCoreContext.getMapRendererContext();
					if (mapRendererContext != null) {
						MapRendererView mapRendererView = null;
						if (mapView != null && mapView.getMapRenderer() != null) {
							mapView.detachMapRenderer();
						}
						if (mapRendererContext.getMapRendererView() != null) {
							mapRendererView = mapRendererContext.getMapRendererView();
							mapRendererContext.setMapRendererView(null);
						}
						NativeCoreContext.setMapRendererContext(getApp(), surfaceView.getDensity());
						mapRendererContext = NativeCoreContext.getMapRendererContext();
						if (mapRendererContext != null) {
							offscreenMapRendererView = new AtlasMapRendererView(carContext);

							boolean enableMSAA = getApp().getSettings().ENABLE_MSAA.get();

							mapRendererContext.presetMapRendererOptions(offscreenMapRendererView, enableMSAA);
							offscreenMapRendererView.setupRenderer(carContext, getWidth(), getHeight(), mapRendererView);
							offscreenMapRendererView.setMinZoomLevel(ZoomLevel.swigToEnum(mapView.getMinZoom()));
							offscreenMapRendererView.setMaxZoomLevel(ZoomLevel.swigToEnum(mapView.getMaxZoom()));
							offscreenMapRendererView.setAzimuth(0);
							offscreenMapRendererView.setFlatEarth(!getApp().getSettings().SPHERICAL_MAP.get());
							offscreenMapRendererView.removeAllSymbolsProviders();
							offscreenMapRendererView.resumeSymbolsUpdate();
							offscreenMapRendererView.setSymbolsUpdateInterval(SYMBOLS_UPDATE_INTERVAL);
							offscreenMapRendererView.setSymbolsFade(getApp().getSettings().BATTERY_SAVING_MODE.get() ? 0 : 300, -1);
							offscreenMapRendererView.setMaximumFrameRate(MAX_FRAME_RATE);
							mapRendererContext.setMapRendererView(offscreenMapRendererView);
							mapView.setMinAllowedElevationAngle(MIN_ALLOWED_ELEVATION_ANGLE_AA);
							float elevationAngle = mapView.normalizeElevationAngle(getApp().getSettings().getLastKnownMapElevation());
							mapView.setMapRenderer(offscreenMapRendererView, false);
							mapView.setElevationAngle(elevationAngle);
							mapView.addElevationListener(this);
							getApp().getOsmandMap().getMapLayers().updateMapSource(mapView, null);
							PluginsHelper.refreshLayers(getApp(), null);
							offscreenMapRendererView.addListener(this);
							mapView.getAnimatedDraggingThread().toggleAnimations();

							if (visibleArea != null) {
								changeVisibleArea(visibleArea);
							}
						}
					}
				}
				if (resizedRendererView != null) {
					// After a handover this only lets the old view go, otherwise it also stops its renderer
					resizedRendererView.stopRenderer();
				}
			}
		} else if (visibleArea != null && hasSurface()) {
			changeVisibleArea(visibleArea);
		}
	}

	private boolean isOffscreenRendererSizeChanged(@NonNull AtlasMapRendererView rendererView) {
		MapRendererContext mapRendererContext = NativeCoreContext.getMapRendererContext();
		return rendererView.getWindowWidth() != getWidth() || rendererView.getWindowHeight() != getHeight()
				|| (mapRendererContext != null && mapRendererContext.getDensity() != surfaceView.getDensity());
	}

	public boolean isCarTiltApplied() {
		OsmandMapTileView mapView = this.mapView;
		AtlasMapRendererView rendererView = offscreenMapRendererView;
		return rendererView != null && mapView != null && mapView.getMapRenderer() == rendererView;
	}

	public synchronized void stopOffscreenRenderer() {
		Log.i(TAG, "stopOffscreenRenderer");
		pendingMapCenter.set(null);
		if (offscreenMapRendererView != null) {
			if (mapView != null) {
				mapView.removeElevationListener(this);
				mapView.getAnimatedDraggingThread().toggleAnimations();
				if (mapView.getMapRenderer() == offscreenMapRendererView) {
					mapView.detachMapRenderer();
				}
			}
			MapRendererContext mapRendererContext = NativeCoreContext.getMapRendererContext();
			if (mapRendererContext != null) {
				mapRendererContext.suspendMapRendererView(offscreenMapRendererView);
			}
			offscreenMapRendererView = null;
		}
		// The car session can stop without onSurfaceDestroyed(). Ignore late callbacks
		// and release our position before the phone reattaches the shared map.
		mapView = null;
		getDisplayPositionManager().restoreMapRatio(mapRatioOwner);
	}

	public int getWidth() {
		return surfaceView.getWidth();
	}

	public int getHeight() {
		return surfaceView.getHeight();
	}

	public int getDpi() {
		return surfaceView.getDpi();
	}

	public float getDensity() {
		return surfaceView.getDensity();
	}

	public boolean hasSurface() {
		return surface != null && surface.isValid();
	}

	public boolean hasOffscreenRenderer() {
		return offscreenMapRendererView != null;
	}

	public void renderFrame() {
		if (mapView == null || surface == null || !surface.isValid()) {
			// Surface is not available, or has been destroyed, skip this frame.
			return;
		}
		DrawSettings drawSettings = new DrawSettings(isNightMode(), false);
		RotatedTileBox tileBox = mapView.getRotatedTileBox();
		try {
			renderFrame(tileBox, drawSettings);
		} catch (Exception ignored) {
			// Ignored
		}
	}

	public void renderFrame(RotatedTileBox tileBox, DrawSettings drawSettings) {
		if (mapView == null || surface == null || !surface.isValid()) {
			// Surface is not available, or has been destroyed, skip this frame.
			return;
		}
		Canvas canvas = surface.lockCanvas(null);
		try {
			canvas.drawColor(Color.LTGRAY);
			boolean newDarkMode = isNightMode();
			boolean updateVectorRendering = drawSettings.isUpdateVectorRendering() || darkMode != newDarkMode;
			darkMode = newDarkMode;
			drawSettings = new DrawSettings(newDarkMode, updateVectorRendering);
			if (offscreenMapRendererView != null) {
				canvas.drawBitmap(offscreenMapRendererView.getBitmap(), 0, 0, null);
			}
			mapView.drawOverMap(canvas, tileBox, drawSettings);
			SurfaceRendererCallback callback = this.callback;
			if (callback != null) {
				Rect visibleArea = this.visibleArea;
				Rect stableArea = this.stableArea;
				if (visibleArea != null && stableArea != null) {
					callback.onFrameRendered(canvas, visibleArea, stableArea);
				}
			}
		} finally {
			surface.unlockCanvasAndPost(canvas);
		}
	}


	@Nullable
	public Rect getVisibleArea() {
		return visibleArea;
	}

	public double getVisibleAreaWidth() {
		return visibleArea != null ? visibleArea.width() : 0f;
	}

	private boolean isNightMode() {
		OsmandApplication app = (OsmandApplication) carContext.getApplicationContext();
		return app.getDaynightHelper().isNightModeForCar(carContext);
	}

	public float getCachedRatioY() {
		return cachedRatioY;
	}

	@Override
	public void onElevationChanging(float angle) {
		SurfaceRendererCallback callback = this.callback;
		if (callback != null) {
			callback.onElevationChanging(angle);
		}
	}

	@Override
	public void onStopChangingElevation(float angle) {
	}
}
