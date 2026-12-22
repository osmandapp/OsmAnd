package net.osmand.plus.views.layers;

import static net.osmand.data.FavouritePoint.DEFAULT_BACKGROUND_TYPE;
import static net.osmand.data.FavouritePoint.DEFAULT_UI_ICON_ID;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PointF;
import android.util.Pair;

import androidx.annotation.ColorInt;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import net.osmand.PlatformUtil;
import net.osmand.core.android.MapRendererView;
import net.osmand.core.jni.PointI;
import net.osmand.core.jni.TextRasterizer;
import net.osmand.data.BackgroundType;
import net.osmand.data.FavouritePoint;
import net.osmand.data.LatLon;
import net.osmand.data.PointDescription;
import net.osmand.data.QuadRect;
import net.osmand.data.QuadTree;
import net.osmand.data.RotatedTileBox;
import net.osmand.data.SpecialPointType;
import net.osmand.plus.R;
import net.osmand.plus.mapmarkers.MapMarker;
import net.osmand.plus.mapmarkers.MapMarkersGroup;
import net.osmand.plus.mapmarkers.MapMarkersHelper;
import net.osmand.plus.myplaces.favorites.FavoriteGroup;
import net.osmand.plus.myplaces.favorites.FavouritesHelper;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.utils.NativeUtilities;
import net.osmand.plus.views.OsmandMapTileView;
import net.osmand.plus.views.PointImageDrawable;
import net.osmand.plus.views.PointImageUtils;
import net.osmand.plus.views.layers.ContextMenuLayer.ApplyMovedObjectCallback;
import net.osmand.plus.views.layers.ContextMenuLayer.IContextMenuProvider;
import net.osmand.plus.views.layers.ContextMenuLayer.IMoveObjectProvider;
import net.osmand.plus.views.layers.MapTextLayer.MapTextProvider;
import net.osmand.plus.views.layers.base.OsmandMapLayer;
import net.osmand.plus.views.layers.core.FavoritesTileProvider;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;

import org.apache.commons.logging.Log;

import java.util.ArrayList;
import java.util.List;

public class FavouritesLayer extends OsmandMapLayer implements IContextMenuProvider,
		IMoveObjectProvider, MapTextProvider<FavouritePoint> {

	private static final int START_ZOOM = 6;
	private static final Log LOG = PlatformUtil.getLog(FavouritesLayer.class);

	private FavouritesHelper favouritesHelper;
	private MapMarkersHelper mapMarkersHelper;
	protected List<FavouritePoint> cache = new ArrayList<>();
	private MapTextLayer textLayer;
	@ColorInt
	private int defaultColor;
	@ColorInt
	private int grayColor;
	private OsmandSettings settings;
	private ContextMenuLayer contextMenuLayer;
	private boolean showFavorites;
	private boolean showHiddenParking;
	private float textScale = 1f;
	private boolean textVisible;
	private boolean nightMode;
	private boolean changeMarkerPositionMode;
	private long favoritesChangedTime;

	public CustomMapObjects<FavouritePoint> customObjectsDelegate;

	//OpenGl
	private FavoritesTileProvider favoritesMapLayerProvider;

	private PointCirclesDrawer circlesDrawer;

	public FavouritesLayer(@NonNull Context ctx) {
		super(ctx);
	}

	@Override
	public void initLayer(@NonNull OsmandMapTileView view) {
		super.initLayer(view);

		circlesDrawer = new PointCirclesDrawer(view.getDensity());
		settings = view.getApplication().getSettings();
		favouritesHelper = view.getApplication().getFavoritesHelper();
		mapMarkersHelper = view.getApplication().getMapMarkersHelper();
		textLayer = view.getLayerByClass(MapTextLayer.class);
		defaultColor = ContextCompat.getColor(getContext(), R.color.color_favorite);
		grayColor = ContextCompat.getColor(getContext(), R.color.color_favorite_gray);
		contextMenuLayer = view.getLayerByClass(ContextMenuLayer.class);
	}

	@Override
	protected void cleanupResources() {
		super.cleanupResources();
		clearFavorites();
	}

	@Override
	public boolean drawInScreenPixels() {
		return true;
	}

	@Override
	public void onDraw(Canvas canvas, RotatedTileBox tileBox, DrawSettings settings) {
		if (contextMenuLayer.getMoveableObject() instanceof FavouritePoint) {
			if (!changeMarkerPositionMode) {
				changeMarkerPositionMode = true;
				showFavorites();
			}
		} else if (changeMarkerPositionMode) {
			changeMarkerPositionMode = false;
			showFavorites();
		}
	}

	@Override
	public void onPrepareBufferImage(Canvas canvas, RotatedTileBox tileBox, DrawSettings settings) {
		super.onPrepareBufferImage(canvas, tileBox, settings);
		boolean nightMode = settings != null && settings.isNightMode();
		boolean nightModeChanged = this.nightMode != nightMode;
		this.nightMode = nightMode;
		float textScale = getTextScale();
		boolean textScaleChanged = this.textScale != textScale;
		this.textScale = textScale;
		boolean textVisible = isTextVisible();
		boolean textVisibleChanged = this.textVisible != textVisible;
		this.textVisible = textVisible;
		boolean showFavorites = this.settings.SHOW_FAVORITES.get() || customObjectsDelegate != null;
		boolean showFavoritesChanged = !Algorithms.objectEquals(this.showFavorites, showFavorites);
		this.showFavorites = showFavorites;
		long favoritesChangedTime = favouritesHelper.getLastModifiedTime();
		boolean favoritesChanged = this.favoritesChangedTime != favoritesChangedTime;
		this.favoritesChangedTime = favoritesChangedTime;

		cache.clear();
		if (hasMapRenderer()) {
			if (mapActivityInvalidated || invalidated || mapRendererChanged || nightModeChanged || showFavoritesChanged
					|| favoritesChanged || textScaleChanged || textVisibleChanged
					|| (customObjectsDelegate != null && customObjectsDelegate.isChanged())) {
				showFavorites();
				if (customObjectsDelegate != null) {
					customObjectsDelegate.acceptChanges();
				}
				invalidated = false;
				mapRendererChanged = false;
			}
		} else {
			if (showFavorites && favouritesHelper.isFavoritesLoaded()) {
				if (tileBox.getZoom() >= START_ZOOM || customObjectsDelegate != null) {
					float iconSize = getIconSize(view.getApplication());
					QuadTree<QuadRect> boundIntersections = initBoundIntersections(tileBox);

					drawCircles(canvas, tileBox);

					// request to load
					QuadRect latLonBounds = tileBox.getLatLonBounds();
					List<LatLon> fullObjectsLatLon = new ArrayList<>();
					List<LatLon> smallObjectsLatLon = new ArrayList<>();
					if (customObjectsDelegate != null) {
						drawPoints(customObjectsDelegate.getMapObjects(), latLonBounds, false, tileBox, boundIntersections, iconSize, canvas,
								fullObjectsLatLon, smallObjectsLatLon);
					} else {
						for (FavoriteGroup group : getFavoriteGroups()) {
							drawPoints(group.getPoints(), latLonBounds, isSynced(group), tileBox, boundIntersections, iconSize, canvas,
									fullObjectsLatLon, smallObjectsLatLon);
						}
					}
					this.fullObjectsLatLon = fullObjectsLatLon;
					this.smallObjectsLatLon = smallObjectsLatLon;
				}
			}
			if (textVisible) {
				textLayer.putData(this, cache);
			}
		}
		mapActivityInvalidated = false;
	}

	private void drawCircles(@NonNull Canvas canvas, @NonNull RotatedTileBox tileBox) {
		circlesDrawer.clear(null);
		collectCircles();
		circlesDrawer.draw(canvas, tileBox);
	}

	private void collectCircles() {
		if (customObjectsDelegate != null) {
			collectCircles(customObjectsDelegate.getMapObjects(), false);
		} else if (settings.SHOW_FAVORITES.get() && favouritesHelper.isFavoritesLoaded()) {
			for (FavoriteGroup group : getFavoriteGroups()) {
				collectCircles(new ArrayList<>(group.getPoints()), isSynced(group));
			}
		}
	}

	private void collectCircles(@NonNull List<FavouritePoint> points, boolean synced) {
		for (FavouritePoint point : points) {
			if (point.getCircle().isVisible() && isPointVisibleOnMap(point) && point != contextMenuLayer.getMoveableObject()) {
				if (isSyncedPoint(point, synced)) {
					MapMarker marker = mapMarkersHelper.getMapMarker(point);
					if (marker == null || marker.history) {
						continue;
					}
				}
				circlesDrawer.add(point.getLatitude(), point.getLongitude(), point.getCircle(),
						favouritesHelper.getColorWithCategory(point, defaultColor));
			}
		}
	}

	private void drawPoints(List<FavouritePoint> pointsToDraw, QuadRect latLonBounds, boolean synced, RotatedTileBox tileBox,
	                        QuadTree<QuadRect> boundIntersections, float iconSize, Canvas canvas,
	                        List<LatLon> fullObjectsLatLon, List<LatLon> smallObjectsLatLon) {
		List<Pair<FavouritePoint, MapMarker>> fullObjects = new ArrayList<>();

		for (FavouritePoint favoritePoint : pointsToDraw) {
			double lat = favoritePoint.getLatitude();
			double lon = favoritePoint.getLongitude();
			if (isPointVisibleOnMap(favoritePoint) && favoritePoint != contextMenuLayer.getMoveableObject()
					&& lat >= latLonBounds.bottom && lat <= latLonBounds.top
					&& lon >= latLonBounds.left && lon <= latLonBounds.right) {
				MapMarker marker = null;
				if (isSyncedPoint(favoritePoint, synced)) {
					marker = mapMarkersHelper.getMapMarker(favoritePoint);
					if (marker == null || marker.history && !view.getSettings().KEEP_PASSED_MARKERS_ON_MAP.get()) {
						continue;
					}
				}
				cache.add(favoritePoint);
				float x = tileBox.getPixXFromLatLon(lat, lon);
				float y = tileBox.getPixYFromLatLon(lat, lon);

				if (intersects(boundIntersections, x, y, iconSize, iconSize)) {
					@ColorInt
					int color;
					if (marker != null && marker.history) {
						color = grayColor;
					} else {
						color = favouritesHelper.getColorWithCategory(favoritePoint, defaultColor);
					}
					PointImageDrawable pointImageDrawable = PointImageUtils.getFromPoint(
							getContext(), color, true, favoritePoint);
					pointImageDrawable.drawSmallPoint(canvas, x, y, textScale);
					smallObjectsLatLon.add(new LatLon(lat, lon));
				} else {
					fullObjects.add(new Pair<>(favoritePoint, marker));
					fullObjectsLatLon.add(new LatLon(lat, lon));
				}
			}
		}
		for (Pair<FavouritePoint, MapMarker> pair : fullObjects) {
			FavouritePoint favoritePoint = pair.first;
			float x = tileBox.getPixXFromLatLon(favoritePoint.getLatitude(), favoritePoint.getLongitude());
			float y = tileBox.getPixYFromLatLon(favoritePoint.getLatitude(), favoritePoint.getLongitude());
			drawBigPoint(canvas, favoritePoint, x, y, pair.second, textScale);
		}

	}

	/**
	 * Set by the Parking position plugin from updateLayers(): true while the plugin is active.
	 */
	public void setShowHiddenParking(boolean showHiddenParking) {
		if (this.showHiddenParking != showHiddenParking) {
			this.showHiddenParking = showHiddenParking;
			invalidated = true;
		}
	}

	/**
	 * The parking favorite stays on the map while the Parking position plugin is active,
	 * even if its folder is hidden. Other points follow the visibility of their folder.
	 */
	private boolean isPointVisibleOnMap(@NonNull FavouritePoint point) {
		return point.isVisible() || showHiddenParking && point.getSpecialPointType() == SpecialPointType.PARKING;
	}

	public boolean hasPointOnMapAt(@NonNull LatLon latLon) {
		for (FavouritePoint point : favouritesHelper.getFavouritePoints()) {
			if (isPointVisibleOnMap(point) && MapUtils.areLatLonEqual(latLon, point.getLatitude(), point.getLongitude())) {
				return true;
			}
		}
		return false;
	}

	private boolean isSyncedPoint(@NonNull FavouritePoint point, boolean synced) {
		// A hidden synced folder has no markers, so the parking point shown despite it is drawn as a plain favorite
		return synced && point.isVisible();
	}

	private boolean isSynced(@NonNull FavoriteGroup group) {
		MapMarkersGroup markersGroup = mapMarkersHelper.getMarkersGroup(group);
		return markersGroup != null && !markersGroup.isDisabled();
	}

	private void drawBigPoint(Canvas canvas, FavouritePoint favoritePoint, float x, float y,
	                          @Nullable MapMarker marker, float textScale) {
		PointImageDrawable drawable = createBigPointIcon(favoritePoint, marker);
		boolean history = marker != null && marker.history;
		drawable.drawPoint(canvas, x, y, textScale, history);
	}

	@NonNull
	private PointImageDrawable createBigPointIcon(@NonNull FavouritePoint favoritePoint,
	                                              @Nullable MapMarker marker) {
		int pointColor = favouritesHelper.getColorWithCategory(favoritePoint, defaultColor);
		int iconId = favoritePoint.getOverlayIconId(getContext());
		BackgroundType backgroundType = favoritePoint.getBackgroundType();
		boolean synced = marker != null;
		return createFavoriteIcon(pointColor, iconId, backgroundType, synced);
	}

	@NonNull
	public PointImageDrawable createHomeIcon() {
		return createSpecialIcon(SpecialPointType.HOME);
	}

	@NonNull
	public PointImageDrawable createWorkIcon() {
		return createSpecialIcon(SpecialPointType.WORK);
	}

	@NonNull
	public PointImageDrawable createParkingIcon() {
		return createSpecialIcon(SpecialPointType.PARKING);
	}

	@NonNull
	public PointImageDrawable createSpecialIcon(@NonNull SpecialPointType pointType) {
		int iconId = pointType.getIconId(getContext());
		int pointColor = favouritesHelper.getParkingIconColor();
		return createFavoriteIcon(pointColor, iconId, DEFAULT_BACKGROUND_TYPE, false);
	}

	@NonNull
	public PointImageDrawable createDefaultFavoriteIcon(@ColorInt int pointColor) {
		return createFavoriteIcon(pointColor, DEFAULT_UI_ICON_ID, DEFAULT_BACKGROUND_TYPE, false);
	}

	@NonNull
	public PointImageDrawable createFavoriteIcon(@ColorInt int pointColor, @DrawableRes int iconId,
	                                             @NonNull BackgroundType bgType, boolean synced) {
		return PointImageUtils.getOrCreate(getContext(), pointColor, true, synced, iconId, bgType);
	}

	private List<FavoriteGroup> getFavoriteGroups() {
		return new ArrayList<>(favouritesHelper.getFavoriteGroups());
	}

	public synchronized void showFavorites() {
		MapRendererView mapRenderer = getMapRenderer();
		if (mapRenderer == null) {
			return;
		}
		clearFavorites();
		favoritesMapLayerProvider = createFavoritesProvider(nightMode, 1f);
		if (favoritesMapLayerProvider != null) {
			favoritesMapLayerProvider.drawSymbols(mapRenderer);
		}
		collectCircles();
		circlesDrawer.draw(mapRenderer, getPointsOrder());
	}

	/**
	 * OpenGL. Creates the provider of the favorites: for this layer, or for a map on another screen, whose
	 * icons and captions are {@code scale} times as large. Null when the favorites are not shown.
	 */
	@Nullable
	public FavoritesTileProvider createFavoritesProvider(boolean nightMode, float scale) {
		float textScale = getTextScale() * scale;
		float density = view.getDensity();
		TextRasterizer.Style textStyle = MapTextLayer.getTextStyle(getContext(), nightMode, textScale, density);
		FavoritesTileProvider provider = new FavoritesTileProvider(getContext(), getPointsOrder(), isTextVisible(),
				textStyle, density * scale);
		if (customObjectsDelegate != null) {
			showFavoritePoints(provider, textScale, false, customObjectsDelegate.getMapObjects());
		} else if (settings.SHOW_FAVORITES.get() && favouritesHelper.isFavoritesLoaded()) {
			for (FavoriteGroup group : getFavoriteGroups()) {
				showFavoritePoints(provider, textScale, isSynced(group), new ArrayList<>(group.getPoints()));
			}
		} else {
			return null;
		}
		return provider;
	}

	private void showFavoritePoints(@NonNull FavoritesTileProvider provider, float textScale, boolean synced,
	                                @NonNull List<FavouritePoint> points) {
		for (FavouritePoint favoritePoint : points) {
			if (isPointVisibleOnMap(favoritePoint) && favoritePoint != contextMenuLayer.getMoveableObject()) {
				MapMarker marker = null;
				if (isSyncedPoint(favoritePoint, synced)) {
					marker = mapMarkersHelper.getMapMarker(favoritePoint);
					if (marker == null || marker.history && !view.getSettings().KEEP_PASSED_MARKERS_ON_MAP.get()) {
						continue;
					}
				}
				int color;
				if ((marker != null && marker.history)) {
					color = grayColor;
				} else {
					color = favouritesHelper.getColorWithCategory(favoritePoint, defaultColor);
				}
				provider.addToData(favoritePoint, color, true, marker != null, textScale);
			}
		}
	}

	public void clearFavorites() {
		MapRendererView mapRenderer = getMapRenderer();
		if (mapRenderer != null) {
			circlesDrawer.clear(mapRenderer);
		}
		if (mapRenderer == null || favoritesMapLayerProvider == null) {
			return;
		}
		favoritesMapLayerProvider.clearSymbols(mapRenderer);
		favoritesMapLayerProvider = null;
	}

	@Override
	public boolean onLongPressEvent(@NonNull PointF point, @NonNull RotatedTileBox tileBox) {
		return false;
	}

	private void collectFavoritesFromPoint(@NonNull MapSelectionResult result) {
		List<FavouritePoint> favouritePoints = favouritesHelper.getFavouritePoints();
		if (Algorithms.isEmpty(favouritePoints)) {
			return;
		}
		PointF point = result.getPoint();
		RotatedTileBox tb = result.getTileBox();
		MapRendererView mapRenderer = getMapRenderer();
		float radius = getScaledTouchRadius(getApplication(), tb.getDefaultRadiusPoi()) * TOUCH_RADIUS_MULTIPLIER;
		List<PointI> touchPolygon31 = null;
		if (mapRenderer != null) {
			touchPolygon31 = NativeUtilities.getPolygon31FromPixelAndRadius(mapRenderer, point, radius);
			if (touchPolygon31 == null) {
				return;
			}
		}

		for (FavouritePoint favouritePoint : favouritePoints) {
			if (!isPointVisibleOnMap(favouritePoint)) {
				continue;
			}

			double lat = favouritePoint.getLatitude();
			double lon = favouritePoint.getLongitude();

			boolean add = mapRenderer != null
					? NativeUtilities.isPointInsidePolygon(lat, lon, touchPolygon31)
					: tb.isLatLonNearPixel(lat, lon, point.x, point.y, radius);
			if (add) {
				result.collect(favouritePoint, this);
			}
		}
	}

	@Override
	public PointDescription getObjectName(Object o) {
		if (o instanceof FavouritePoint) {
			return ((FavouritePoint) o).getPointDescription(getContext());
		}
		return null;
	}

	@Override
	public void collectObjectsFromPoint(@NonNull MapSelectionResult result, @NonNull MapSelectionRules rules) {
		if (settings.SHOW_FAVORITES.get() && result.getTileBox().getZoom() >= START_ZOOM) {
			collectFavoritesFromPoint(result);
		}
	}

	@Override
	public LatLon getObjectLocation(Object o) {
		if (o instanceof FavouritePoint) {
			return new LatLon(((FavouritePoint) o).getLatitude(), ((FavouritePoint) o).getLongitude());
		}
		return null;
	}

	@Override
	public LatLon getTextLocation(FavouritePoint o) {
		return new LatLon(o.getLatitude(), o.getLongitude());
	}

	@Override
	public int getTextShift(FavouritePoint o, RotatedTileBox rb) {
		return (int) (16 * rb.getDensity() * getTextScale());
	}

	@Override
	public String getText(FavouritePoint o) {
		return PointDescription.getSimpleName(o, getContext());
	}

	@Override
	public boolean isTextVisible() {
		return settings.SHOW_POI_LABEL.get();
	}

	@Override
	public boolean isFakeBoldText() {
		return false;
	}

	@Override
	public boolean isObjectMovable(Object o) {
		return o instanceof FavouritePoint;
	}

	@Override
	public Object getMoveableObjectIcon(@NonNull Object o) {
		if (o instanceof FavouritePoint objectInMotion) {
			MapMarker mapMarker = mapMarkersHelper.getMapMarker(objectInMotion);
			return createBigPointIcon(objectInMotion, mapMarker);
		}
		return null;
	}

	@Override
	public void applyNewObjectPosition(@NonNull Object o,
									   @NonNull LatLon position,
									   @Nullable ApplyMovedObjectCallback callback) {
		boolean result = false;
		if (o instanceof FavouritePoint) {
			favouritesHelper.editFavourite((FavouritePoint) o, position.getLatitude(), position.getLongitude());
			favouritesHelper.lookupAddress((FavouritePoint) o);
			result = true;
		}
		if (callback != null) {
			callback.onApplyMovedObject(result, o);
		}
	}

	public void setCustomMapObjects(List<FavouritePoint> favouritePoints) {
		if (customObjectsDelegate != null) {
			customObjectsDelegate.setCustomMapObjects(favouritePoints);
			getApplication().getOsmandMap().refreshMap();
		}
	}
}


