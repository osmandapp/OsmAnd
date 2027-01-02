package net.osmand.plus.views;

import android.graphics.Point;
import android.graphics.Rect;
import android.view.Display;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.Location;
import net.osmand.data.QuadRect;
import net.osmand.data.RotatedTileBox;
import net.osmand.map.MapTileDownloader.IMapDownloaderCallback;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.activities.MapActivityActions;
import net.osmand.plus.auto.NavigationSession;
import net.osmand.plus.auto.SurfaceRenderer;
import net.osmand.plus.base.MapViewTrackingUtilities;
import net.osmand.plus.helpers.TargetPoint;
import net.osmand.plus.resources.ResourceManager;
import net.osmand.plus.routing.RoutingHelper;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.util.CollectionUtils;

import java.util.ArrayList;
import java.util.List;

public class OsmandMap {

	private static final float ROUTE_OVERVIEW_FIT_PERCENT = 0.85f;

	private final OsmandApplication app;

	private final MapViewTrackingUtilities mapViewTrackingUtilities;
	private final OsmandMapTileView mapView;
	private final MapLayers mapLayers;
	private final MapActivityActions mapActions;
	private final IMapDownloaderCallback downloaderCallback;

	private List<RenderingViewSetupListener> renderingViewSetupListeners = new ArrayList<>();

	public interface RenderingViewSetupListener {

		void onSetupRenderingView();
	}

	public void addRenderingViewSetupListener(@NonNull RenderingViewSetupListener listener) {
		if (!renderingViewSetupListeners.contains(listener)) {
			renderingViewSetupListeners = CollectionUtils.addToList(renderingViewSetupListeners, listener);
		}
	}

	public void removeRenderingViewSetupListener(@NonNull RenderingViewSetupListener listener) {
		renderingViewSetupListeners = CollectionUtils.removeFromList(renderingViewSetupListeners, listener);
	}

	public OsmandMap(@NonNull OsmandApplication app) {
		this.app = app;
		mapViewTrackingUtilities = app.getMapViewTrackingUtilities();
		mapActions = new MapActivityActions(app);

		int width;
		int height;
		NavigationSession carNavigationSession = app.getCarNavigationSession();
		if (carNavigationSession == null) {
			Display display = AndroidUtils.getDisplay(app);
			Point screenDimensions = new Point(0, 0);
			display.getSize(screenDimensions);
			width = screenDimensions.x;
			height = screenDimensions.y - AndroidUtils.getStatusBarHeight(app);
		} else {
			SurfaceRenderer surface = carNavigationSession.getNavigationCarSurface();
			width = surface != null ? surface.getWidth() : 100;
			height = surface != null ? surface.getHeight() : 100;
		}
		mapView = new OsmandMapTileView(app, width, height);
		mapLayers = new MapLayers(app);

		// to not let it gc
		downloaderCallback = request -> {
			if (request != null && !request.error && request.fileToSave != null) {
				ResourceManager mgr = app.getResourceManager();
				mgr.tileDownloaded(request);
			}
			if (request == null || !request.error) {
				mapView.tileDownloaded(request);
			}
		};
		app.getResourceManager().getMapTileDownloader().addDownloaderCallback(downloaderCallback);
	}

	@NonNull
	public OsmandApplication getApp() {
		return app;
	}

	@NonNull
	public OsmandMapTileView getMapView() {
		return mapView;
	}

	@NonNull
	public MapLayers getMapLayers() {
		return mapLayers;
	}

	@NonNull
	public MapActivityActions getMapActions() {
		return mapActions;
	}

	public void refreshMap() {
		mapView.refreshMap();
	}

	public void refreshMap(boolean updateVectorRendering) {
		mapView.refreshMap(updateVectorRendering);
	}

	public void setMapLocation(double lat, double lon) {
		mapView.setLatLon(lat, lon);
		mapViewTrackingUtilities.locationChanged(lat, lon, this);
	}

	public void setupRenderingView() {
		OsmandMapTileView mapView = app.getOsmandMap().getMapView();
		NavigationSession navigationSession = app.getCarNavigationSession();
		NavigationSession.logDiag("setupRenderingView session=" + System.identityHashCode(navigationSession)
				+ " started=" + (navigationSession != null && navigationSession.hasStarted())
				+ " mapActivity=" + (mapView.getMapActivity() != null));
		if (navigationSession != null) {
			if (navigationSession.hasStarted()) {
				navigationSession.setMapView(mapView);
				app.getMapViewTrackingUtilities().setMapView(mapView);
			} else {
				navigationSession.setMapView(null);
				if (mapView.getMapActivity() == null) {
					app.getMapViewTrackingUtilities().setMapView(null);
				}
			}
		} else if (mapView.getMapActivity() == null) {
			app.getMapViewTrackingUtilities().setMapView(null);
		}
		for (RenderingViewSetupListener listener : renderingViewSetupListeners) {
			listener.onSetupRenderingView();
		}
	}

	public float getTextScale() {
		float scale = app.getSettings().TEXT_SCALE.get();
		return scale * getCarDensityScaleCoef();
	}

	public float getOriginalTextScale() {
		return app.getSettings().TEXT_SCALE.get();
	}

	/**
	 * Map magnifier of the surface the map is currently drawn on: Android Auto keeps its own value
	 * once it was changed on the head unit, otherwise both displays follow the phone setting.
	 * Every consumer of the magnifier must use this, so that the phone and the head unit values
	 * never leak into each other.
	 */
	public static float getMapDensitySettings(@NonNull OsmandApplication app) {
		OsmandSettings settings = app.getSettings();
		// may be called while OsmandMap is still being constructed
		OsmandMap osmandMap = app.getOsmandMap();
		if (osmandMap != null && osmandMap.mapView != null && osmandMap.mapView.isCarView()
				&& settings.AA_MAP_DENSITY.isSet()) {
			return settings.AA_MAP_DENSITY.get();
		}
		return settings.MAP_DENSITY.get();
	}

	public float getMapDensity() {
		return getMapDensitySettings(app);
	}

	public float getCarDensityScaleCoef() {
		OsmandMapTileView mapView = app.getOsmandMap().getMapView();
		if (mapView.isCarView()) {
			float carViewDensity = mapView.getCarViewDensity();
			float density = mapView.getDensity();
			return carViewDensity / density;
		}
		return 1f;
	}

	/**
	 * While a car session is running the map is the car one: it can show 2D just for a route preview,
	 * and the car screens save the tilt themselves when the user changes it.
	 */
	public void saveLastKnownMapElevation(@NonNull ApplicationMode appMode) {
		NavigationSession carNavigationSession = app.getCarNavigationSession();
		if (carNavigationSession == null || !carNavigationSession.hasStarted()) {
			app.getSettings().setLastKnownMapElevation(appMode, mapView.getElevationAngle());
		}
	}

	public void fitCurrentRouteToMap(boolean portrait, int leftBottomPaddingPx) {
		QuadRect rect = getRouteRect(app.getRoutingHelper().getCurrentCalculatedRoute());
		if (rect != null) {
			RotatedTileBox tb = getMapView().getRotatedTileBox();
			int tileBoxWidthPx = 0;
			int tileBoxHeightPx = 0;
			if (!portrait) {
				tileBoxWidthPx = tb.getPixWidth() - leftBottomPaddingPx;
			} else {
				tileBoxHeightPx = tb.getPixHeight() - leftBottomPaddingPx;
			}
			getMapView().fitRectToMap(rect.left, rect.right, rect.top, rect.bottom,
					tileBoxWidthPx, tileBoxHeightPx, AndroidUtils.getStatusBarHeight(app));
		}
	}

	public void fitRemainingRouteToMap() {
		QuadRect rect = getRouteRect(app.getRoutingHelper().getRoute().getRouteLocations());
		if (rect != null) {
			OsmandMapTileView mapView = getMapView();
			RotatedTileBox tb = mapView.getRotatedTileBox();
			int areaTop = 0;
			int areaBottom = tb.getPixHeight();
			if (mapView.getMapActivity() != null) {
				areaTop = AndroidUtils.getStatusBarHeight(app);
				for (Rect covered : mapLayers.getMapInfoLayer().getCoveredScreenRects()) {
					if (covered.isEmpty()) {
						continue;
					}
					if (covered.centerY() < tb.getPixHeight() / 2) {
						areaTop = Math.max(areaTop, covered.bottom);
					} else {
						areaBottom = Math.min(areaBottom, covered.top);
					}
				}
			}
			int marginTopPx = (areaTop + areaBottom) / 2 - tb.getCenterPixelY();
			int marginLeftPx = tb.getPixWidth() / 2 - tb.getCenterPixelX();
			mapView.fitRectToMap(tb, rect.left, rect.right, rect.top, rect.bottom, tb.getPixWidth(),
					areaBottom - areaTop, marginTopPx, marginLeftPx, false, ROUTE_OVERVIEW_FIT_PERCENT, false);
		}
	}

	@Nullable
	private QuadRect getRouteRect(@NonNull List<Location> list) {
		RoutingHelper rh = app.getRoutingHelper();
		Location lt = rh.getLastProjection();
		if (lt == null) {
			lt = app.getTargetPointsHelper().getPointToStartLocation();
		}
		if (lt != null) {
			double left = lt.getLongitude(), right = lt.getLongitude();
			double top = lt.getLatitude(), bottom = lt.getLatitude();
			for (Location l : list) {
				left = Math.min(left, l.getLongitude());
				right = Math.max(right, l.getLongitude());
				top = Math.max(top, l.getLatitude());
				bottom = Math.min(bottom, l.getLatitude());
			}
			List<TargetPoint> targetPoints = app.getTargetPointsHelper().getIntermediatePointsWithTarget();
			if (rh.getRoute().hasMissingMaps()) {
				TargetPoint pointToStart = app.getTargetPointsHelper().getPointToStart();
				if (pointToStart != null) {
					targetPoints.add(pointToStart);
				}
			}
			for (TargetPoint l : targetPoints) {
				left = Math.min(left, l.getLongitude());
				right = Math.max(right, l.getLongitude());
				top = Math.max(top, l.getLatitude());
				bottom = Math.min(bottom, l.getLatitude());
			}
			return new QuadRect(left, top, right, bottom);
		}
		return null;
	}
}
