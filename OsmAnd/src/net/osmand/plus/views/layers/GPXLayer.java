package net.osmand.plus.views.layers;

import static net.osmand.plus.configmap.ConfigureMapMenu.CURRENT_TRACK_COLOR_ATTR;
import static net.osmand.plus.configmap.ConfigureMapMenu.CURRENT_TRACK_WIDTH_ATTR;
import static net.osmand.plus.track.GpxSplitType.NO_SPLIT;

import android.content.Context;
import android.graphics.*;
import android.graphics.Paint.Align;
import android.graphics.Paint.Style;
import android.graphics.PointF;
import android.graphics.PorterDuff.Mode;
import android.graphics.drawable.Drawable;
import android.os.AsyncTask;
import android.util.Pair;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import net.osmand.PlatformUtil;
import net.osmand.core.android.MapRendererContext;
import net.osmand.core.android.MapRendererView;
import net.osmand.core.jni.*;
import net.osmand.core.jni.GpxAdditionalIconsProvider.SplitLabel;
import net.osmand.data.LatLon;
import net.osmand.data.PointDescription;
import net.osmand.data.QuadRect;
import net.osmand.data.QuadTree;
import net.osmand.data.RotatedTileBox;
import net.osmand.plus.ChartPointsHelper;
import net.osmand.plus.OsmAndTaskManager;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.charts.TrackChartPoints;
import net.osmand.plus.mapcontextmenu.controllers.SelectedGpxMenuController.SelectedGpxPoint;
import net.osmand.plus.mapmarkers.MapMarker;
import net.osmand.plus.mapmarkers.MapMarkersGroup;
import net.osmand.plus.mapmarkers.MapMarkersHelper;
import net.osmand.plus.render.OsmandDashPathEffect;
import net.osmand.plus.render.OsmandRenderer;
import net.osmand.plus.render.OsmandRenderer.RenderingContext;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.settings.backend.preferences.CommonPreference;
import net.osmand.plus.shared.SharedUtil;
import net.osmand.plus.track.CachedTrack;
import net.osmand.plus.track.CachedTrackParams;
import net.osmand.plus.track.Gpx3DLinePositionType;
import net.osmand.plus.track.Gpx3DVisualizationType;
import net.osmand.plus.track.Track3DStyle;
import net.osmand.plus.track.TrackDrawInfo;
import net.osmand.plus.track.TrackLabelType;
import net.osmand.plus.track.TrackLabelValues;
import net.osmand.plus.track.TrackMainLabel;
import net.osmand.plus.track.fragments.GpsFilterFragment;
import net.osmand.plus.track.fragments.TrackAppearanceFragment;
import net.osmand.plus.track.fragments.TrackMenuFragment;
import net.osmand.plus.track.helpers.*;
import net.osmand.plus.track.helpers.GpxDisplayHelper.GpxSplitParams;
import net.osmand.plus.track.helpers.ParseGpxRouteTask.ParseGpxRouteListener;
import net.osmand.plus.track.helpers.save.SaveGpxHelper;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.utils.FileUtils.RenameCallback;
import net.osmand.plus.utils.NativeUtilities;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.plus.views.OsmandMapTileView;
import net.osmand.plus.views.PointImageDrawable;
import net.osmand.plus.views.PointImageUtils;
import net.osmand.plus.views.Renderable.CurrentTrack;
import net.osmand.plus.views.Renderable.DashedPaths;
import net.osmand.plus.views.Renderable.RenderableSegment;
import net.osmand.plus.views.Renderable.StandardTrack;
import net.osmand.plus.views.corenative.NativeCoreContext;
import net.osmand.plus.views.layers.ContextMenuLayer.ApplyMovedObjectCallback;
import net.osmand.plus.views.layers.ContextMenuLayer.IContextMenuProvider;
import net.osmand.plus.views.layers.ContextMenuLayer.IContextMenuProviderSelection;
import net.osmand.plus.views.layers.ContextMenuLayer.IMoveObjectProvider;
import net.osmand.plus.views.layers.MapTextLayer.MapTextProvider;
import net.osmand.plus.views.layers.base.OsmandMapLayer;
import net.osmand.plus.views.layers.core.LocationPointsTileProvider;
import net.osmand.plus.views.layers.core.WptPtTileProvider;
import net.osmand.plus.views.layers.geometry.GpxGeometryWay;
import net.osmand.plus.views.layers.geometry.GpxGeometryWayContext;
import net.osmand.render.RenderingRuleProperty;
import net.osmand.render.RenderingRuleSearchRequest;
import net.osmand.render.RenderingRulesStorage;
import net.osmand.router.RouteSegmentResult;
import net.osmand.shared.data.KQuadRect;
import net.osmand.shared.gpx.*;
import net.osmand.shared.gpx.GpxDbHelper;
import net.osmand.shared.gpx.enums.GpxLineStyleType;
import net.osmand.shared.gpx.primitives.TrkSegment;
import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.shared.io.KFile;
import net.osmand.shared.palette.data.PaletteChangeEvent;
import net.osmand.shared.routing.ColoringType;
import net.osmand.shared.routing.Gpx3DWallColorType;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;

import org.apache.commons.logging.Log;

import java.io.File;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class GPXLayer extends OsmandMapLayer implements IContextMenuProvider, IMoveObjectProvider,
		MapTextProvider<WptPt>, RenameCallback, IContextMenuProviderSelection {

	private static final Log log = PlatformUtil.getLog(GPXLayer.class);

	private static final int DEFAULT_WIDTH_MULTIPLIER = 7;
	private static final int START_ZOOM = 7;
	private static final int MAX_SUPPORTED_TRACK_WIDTH_DP = 48;
	private static final long MANY_POINTS_VISIBLE_WARNING_THRESHOLD = 500_000L;
	private static final int INVALID_EXTRA_ID = -1;
	private static final int GPX_TRACK_ORDER = 1_000;
	private static final int SPLIT_LABEL_EXTRA_ID_START = 1_000_000_000;

	private Paint paint;
	private Paint borderPaint;
	private Paint shadowPaint;

	private int cachedHash;
	@ColorInt
	private int cachedColor;
	private float defaultTrackWidth;
	private final Map<String, Float> cachedTrackWidth = new HashMap<>();
	private final Map<String, Gpx3DVisualizationType> cachedTracksWith3dVisualization = new HashMap<>();
	private final Map<String, Gpx3DLinePositionType> cachedTracksWith3dLinePosition = new HashMap<>();
	private final Map<String, Float> cachedTracksVerticalExaggeration = new HashMap<>();
	private final Map<String, Float> cachedTracksElevation = new HashMap<>();
	private final Map<String, Integer> cachedTracksColors = new HashMap<>();

	private Drawable startPointIcon;
	private Drawable finishPointIcon;
	private Drawable startAndFinishIcon;
	private Bitmap startPointImage;
	private Bitmap finishPointImage;
	private Bitmap startAndFinishImage;
	private Bitmap highlightedPointImage;
	private float textScale = 1f;
	private boolean nightMode;
	private boolean changeMarkerPositionModeCached;

	private ChartPointsHelper chartPointsHelper;
	private GpxAppearanceHelper appearanceHelper;
	private TrackChartPoints trackChartPoints;
	private List<LatLon> xAxisPointsCached = new ArrayList<>();

	private OsmandApplication app;
	private OsmandSettings settings;
	private GpxDbHelper gpxDbHelper;
	private GpxDisplayHelper gpxDisplayHelper;
	private MapMarkersHelper mapMarkersHelper;
	private GpxSelectionHelper selectedGpxHelper;

	private final Map<String, ParseGpxRouteTask> parseGpxRouteTasks = new ConcurrentHashMap<>();
	private final ExecutorService parseGpxRouteSingleThreadExecutor = Executors.newSingleThreadExecutor();

	private Map<SelectedGpxFile, Long> visibleGPXFilesMap = new HashMap<>();
	private final Map<String, TrackDbItems> trackDbItems = new HashMap<>();
	private int trackDbItemsVersion = -1;
	private List<SelectedGpxFile> trackDbItemsSelection;
	private final Map<String, CachedTrack> segmentsCache = new ConcurrentHashMap<>();
	private final Map<String, Set<TrkSegment>> renderedSegmentsCache = new ConcurrentHashMap<>();
	private SelectedGpxFile tmpVisibleTrack;

	private final List<WptPt> pointsCache = new ArrayList<>();
	private Map<WptPt, SelectedGpxFile> pointFileMap = new HashMap<>();
	private MapTextLayer textLayer;
	public CustomMapObjects<SelectedGpxFile> customObjectsDelegate;

	private Paint paintOuterRect;
	private Paint paintInnerRect;

	private Paint paintTextIcon;
	private Paint paintBubble;
	private Paint paintBubbleStroke;
	private Paint paintBubbleText;
	private Paint paintBubbleDivider;
	private final Map<Integer, Bitmap> bubbleIcons = new HashMap<>();

	private GpxGeometryWayContext wayContext;

	private OsmandRenderer osmandRenderer;

	//OpenGl
	private List<GpxAdditionalIconsProvider> additionalIconsProviders = new ArrayList<>();
	private final Map<Integer, SelectedGpxPoint> splitLabelPointsByExtraId = new HashMap<>();
	private int nextSplitLabelExtraId = SPLIT_LABEL_EXTRA_ID_START;
	private int startFinishPointsCountCached;
	private int splitLabelsCountCached;
	private int pointCountCached;
	private int hiddenGroupsCountCached;
	private boolean textVisibleCached;
	private WptPtTileProvider pointsTileProvider;
	private LocationPointsTileProvider trackChartPointsProvider;
	private MapMarkersCollection highlightedPointCollection;
	@Nullable
	private MapMarkersCollection labelBubblesCollection;
	private String labelBubblesKeyCached;
	private net.osmand.core.jni.MapMarker highlightedPointMarker;
	private LatLon highlightedPointLocationCached;
	private long trackMarkersChangedTime;
	private boolean manyPointsWarningShown;

	private ContextMenuLayer contextMenuLayer;

	@ColorInt
	private int visitedColor;
	@ColorInt
	private int defPointColor;
	@ColorInt
	private int grayColor;
	@ColorInt
	private int disabledColor;
	@ColorInt
	private int altitudeAscColor;
	private int altitudeFlatColor;
	@ColorInt
	private int altitudeDescColor;

	private CommonPreference<String> defaultColorPref;
	private CommonPreference<String> defaultWidthPref;

	public GPXLayer(@NonNull Context ctx) {
		super(ctx);
	}

	@Override
	public void initLayer(@NonNull OsmandMapTileView view) {
		super.initLayer(view);

		app = view.getApplication();
		settings = app.getSettings();
		gpxDbHelper = app.getGpxDbHelper();
		gpxDisplayHelper = app.getGpxDisplayHelper();
		mapMarkersHelper = app.getMapMarkersHelper();
		selectedGpxHelper = app.getSelectedGpxHelper();
		osmandRenderer = app.getResourceManager().getRenderer().getRenderer();
		chartPointsHelper = new ChartPointsHelper(getContext());
		appearanceHelper = new GpxAppearanceHelper(app);

		defaultColorPref = settings.getCustomRenderProperty(CURRENT_TRACK_COLOR_ATTR).cache();
		defaultWidthPref = settings.getCustomRenderProperty(CURRENT_TRACK_WIDTH_ATTR).cache();

		initUI();
	}

	public void setTrackChartPoints(@Nullable TrackChartPoints trackChartPoints) {
		this.trackChartPoints = trackChartPoints;
	}

	public int getSegmentsCacheHash() {
		return segmentsCache.hashCode();
	}

	public boolean isInTrackAppearanceMode() {
		return appearanceHelper.isInTrackAppearanceMode();
	}

	public void setTrackDrawInfo(@Nullable TrackDrawInfo trackDrawInfo) {
		appearanceHelper.setTrackDrawInfo(trackDrawInfo);
	}

	private void initUI() {
		paint = new Paint();
		paint.setStyle(Style.STROKE);
		paint.setAntiAlias(true);

		borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		borderPaint.setStyle(Style.STROKE);
		borderPaint.setStrokeJoin(Paint.Join.ROUND);
		borderPaint.setStrokeCap(Paint.Cap.ROUND);
		borderPaint.setColor(0x80000000);

		shadowPaint = new Paint();
		shadowPaint.setStyle(Style.STROKE);
		shadowPaint.setAntiAlias(true);

		paintTextIcon = new Paint();
		paintTextIcon.setTextSize(10 * view.getDensity());
		paintTextIcon.setTextAlign(Align.CENTER);
		paintTextIcon.setFakeBoldText(true);
		paintTextIcon.setAntiAlias(true);

		textLayer = view.getLayerByClass(MapTextLayer.class);

		paintBubble = new Paint(Paint.ANTI_ALIAS_FLAG);
		paintBubble.setStyle(Style.FILL);
		paintBubble.setColor(0xFFFFFFFF);
		paintBubbleStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
		paintBubbleStroke.setStyle(Style.STROKE);
		paintBubbleStroke.setStrokeWidth(1.5f * view.getDensity());
		paintBubbleText = new Paint(Paint.ANTI_ALIAS_FLAG);
		paintBubbleText.setColor(0xFF212121);
		paintBubbleText.setFakeBoldText(true);
		paintBubbleDivider = new Paint(Paint.ANTI_ALIAS_FLAG);
		paintBubbleDivider.setColor(0x33000000);
		paintBubbleDivider.setStrokeWidth(view.getDensity());

		paintInnerRect = new Paint();
		paintInnerRect.setStyle(Style.FILL);
		paintInnerRect.setAntiAlias(true);
		paintOuterRect = new Paint();
		paintOuterRect.setStyle(Style.STROKE);
		paintOuterRect.setAntiAlias(true);
		paintOuterRect.setStrokeWidth(3);
		paintOuterRect.setAlpha(255);

		UiUtilities iconsCache = app.getUIUtilities();
		startPointIcon = iconsCache.getIcon(R.drawable.map_track_point_start);
		finishPointIcon = iconsCache.getIcon(R.drawable.map_track_point_finish);
		startAndFinishIcon = iconsCache.getIcon(R.drawable.map_track_point_start_finish);

		contextMenuLayer = view.getLayerByClass(ContextMenuLayer.class);

		visitedColor = ContextCompat.getColor(app, R.color.color_ok);
		defPointColor = ContextCompat.getColor(app, R.color.gpx_color_point);
		grayColor = ContextCompat.getColor(app, R.color.color_favorite_gray);
		disabledColor = ContextCompat.getColor(app, R.color.gpx_disabled_color);
		altitudeAscColor = ContextCompat.getColor(app, R.color.gpx_altitude_asc);
		altitudeDescColor = ContextCompat.getColor(app, R.color.gpx_altitude_desc);
		altitudeFlatColor = ContextCompat.getColor(app, R.color.gpx_altitude_flat);

		wayContext = new GpxGeometryWayContext(getContext(), view.getDensity());

		appearanceHelper.setDisabledColor(ColorUtilities.getColorWithAlpha(disabledColor, 0.5f));
	}

	@Override
	protected void updateResources() {
		super.updateResources();
		initUI();
	}

	@Override
	public void onDraw(Canvas canvas, RotatedTileBox tileBox, DrawSettings settings) {
	}

	@Override
	public void onPrepareBufferImage(Canvas canvas, RotatedTileBox tileBox, DrawSettings settings) {
		super.onPrepareBufferImage(canvas, tileBox, settings);
		List<SelectedGpxFile> visibleGPXFiles;
		if (customObjectsDelegate != null) {
			visibleGPXFiles = customObjectsDelegate.getMapObjects();
		} else {
			visibleGPXFiles = new ArrayList<>(selectedGpxHelper.getSelectedGPXFiles());
		}
		boolean tmpVisibleTrackChanged = updateTmpVisibleTrack(visibleGPXFiles);

		pointsCache.clear();
		removeCachedUnselectedTracks(visibleGPXFiles);

		Map<SelectedGpxFile, Long> visibleGPXFilesMap = new HashMap<>();
		boolean pointsModified = false;
		long pointsToDisplayCount = 0;
		for (SelectedGpxFile selectedGpxFile : visibleGPXFiles) {
			pointsToDisplayCount += selectedGpxFile.getPointsToDisplayCount();
			Long pointsModifiedTime = this.visibleGPXFilesMap.get(selectedGpxFile);
			long newPointsModifiedTime = selectedGpxFile.getPointsModifiedTime();
			if (pointsModifiedTime == null || pointsModifiedTime != newPointsModifiedTime) {
				pointsModified = true;
			}
			visibleGPXFilesMap.put(selectedGpxFile, newPointsModifiedTime);
		}
		this.visibleGPXFilesMap = visibleGPXFilesMap;
		showManyPointsVisibleWarningIfNeeded(pointsToDisplayCount);

		boolean nightMode = settings != null && settings.isNightMode();
		boolean nightModeChanged = this.nightMode != nightMode;
		this.nightMode = nightMode;
		long trackMarkersChangedTime = mapMarkersHelper.getTrackMarkersModifiedTime();
		boolean trackMarkersChanged = this.trackMarkersChangedTime != trackMarkersChangedTime;
		this.trackMarkersChangedTime = trackMarkersChangedTime;
		MapRendererView mapRenderer = getMapRenderer();
		if (mapRenderer != null) {
			boolean forceUpdate = updateBitmaps() || nightModeChanged || pointsModified || tmpVisibleTrackChanged || mapRendererChanged;
			if (mapRendererChanged) {
				clearSelectedFilesSegments();
			}
			if (!visibleGPXFiles.isEmpty()) {
				drawSelectedFilesSegments(canvas, tileBox, visibleGPXFiles, settings);
			}
			drawXAxisPointsOpenGl(trackChartPoints, mapRenderer, tileBox);
			drawSelectedFilesSplitsOpenGl(mapRenderer, tileBox, visibleGPXFiles, forceUpdate);
			drawSelectedFilesPointsOpenGl(mapRenderer, tileBox, visibleGPXFiles, forceUpdate || trackMarkersChanged);
			mapRendererChanged = false;
		} else {
			if (!visibleGPXFiles.isEmpty()) {
				Map<RenderableSegment, DashedPaths> dashedPathsForArrows =
						drawSelectedFilesSegments(canvas, tileBox, visibleGPXFiles, settings);
				canvas.rotate(-tileBox.getRotate(), tileBox.getCenterPixelX(), tileBox.getCenterPixelY());
				drawXAxisPoints(trackChartPoints, canvas, tileBox);
				drawDirectionArrows(canvas, tileBox, visibleGPXFiles, dashedPathsForArrows);
				drawSelectedFilesSplits(canvas, tileBox, visibleGPXFiles);
				drawSelectedFilesPoints(canvas, tileBox, visibleGPXFiles);
				drawSelectedFilesStartEndPoints(canvas, tileBox, visibleGPXFiles);
			}
			if (textLayer != null && isTextVisible()) {
				textLayer.putData(this, pointsCache);
			}
		}
		cleanupOldRenderedSegments(visibleGPXFiles);

		setInvalidated(false);
		mapActivityInvalidated = false;
	}

	public void onPaletteChanged(@NonNull PaletteChangeEvent event) {
		if (event instanceof PaletteChangeEvent.Updated updated) {
			String paletteName = updated.getItem().getId();
			for (CachedTrack cachedTrack : segmentsCache.values()) {
				cachedTrack.onPaletteUpdated(paletteName);
			}
		}
	}

	private boolean updateTmpVisibleTrack(@NonNull List<SelectedGpxFile> visibleGPXFiles) {
		boolean tmpVisibleTrackChanged = false;
		SelectedGpxFile selectedGpxFile = getTmpVisibleTrack(visibleGPXFiles);
		if (selectedGpxFile != null) {
			visibleGPXFiles.add(selectedGpxFile);
			tmpVisibleTrackChanged = tmpVisibleTrack != selectedGpxFile;
			tmpVisibleTrack = selectedGpxFile;

			if (tmpVisibleTrackChanged) {
				CachedTrack cachedTrack = segmentsCache.remove(selectedGpxFile.getGpxFile().getPath());
				if (hasMapRenderer() && cachedTrack != null) {
					resetSymbolProviders(selectedGpxFile.getPointsToDisplay());
					resetSymbolProviders(cachedTrack.getAllNonSimplifiedCachedTrackSegments());
				}
			}
		}
		return tmpVisibleTrackChanged;
	}

	@Nullable
	private SelectedGpxFile getTmpVisibleTrack(@NonNull List<SelectedGpxFile> selectedGpxFiles) {
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			SelectedGpxFile selectedGpxFile = null;
			TrackMenuFragment fragment = mapActivity.getFragmentsHelper().getTrackMenuFragment();
			if (fragment != null) {
				selectedGpxFile = fragment.getSelectedGpxFile();
			}
			TrackAppearanceFragment appearanceFragment = mapActivity.getFragmentsHelper().getTrackAppearanceFragment();
			if (appearanceFragment != null) {
				selectedGpxFile = appearanceFragment.getSelectedGpxFile();
			}
			GpsFilterFragment gpsFilterFragment = mapActivity.getFragmentsHelper().getGpsFilterFragment();
			if (gpsFilterFragment != null) {
				selectedGpxFile = gpsFilterFragment.getSelectedGpxFile();
			}
			if (selectedGpxFile != null && !containsTrack(selectedGpxFiles, selectedGpxFile)) {
				return selectedGpxFile;
			}
		}
		return null;
	}

	// Another copy of a track already drawn, such as the one Android Auto's TracksScreen loads, is not drawn again:
	// the rendered segments are kept per path, so two copies would remove each other's line on every frame
	private static boolean containsTrack(@NonNull List<SelectedGpxFile> selectedGpxFiles,
	                                     @NonNull SelectedGpxFile selectedGpxFile) {
		String path = selectedGpxFile.getGpxFile().getPath();
		for (SelectedGpxFile file : selectedGpxFiles) {
			if (file == selectedGpxFile || !Algorithms.isEmpty(path) && path.equals(file.getGpxFile().getPath())) {
				return true;
			}
		}
		return false;
	}

	private void showManyPointsVisibleWarningIfNeeded(long total) {
		if (!manyPointsWarningShown && total > MANY_POINTS_VISIBLE_WARNING_THRESHOLD) {
			app.showToastMessage(R.string.gpx_too_many_points_visible_warning);
			manyPointsWarningShown = true;
		}
	}

	private boolean updatePaints(int color, String width, boolean routePoints, boolean currentTrack, DrawSettings drawSettings, RotatedTileBox tileBox) {
		RenderingRulesStorage rrs = app.getRendererRegistry().getCurrentSelectedRenderer();
		if (rrs == null) {
			return false;
		}
		boolean nightMode = drawSettings != null && drawSettings.isNightMode();
		int hash;
		if (!hasMapRenderer()) {
			hash = calculateHash(rrs, cachedTrackWidth, routePoints, nightMode, tileBox.getMapDensity(), tileBox.getZoom(),
					defaultColorPref.get(), defaultWidthPref.get());
		} else {
			hash = calculateHash(rrs, cachedTrackWidth, routePoints, nightMode, tileBox.getMapDensity(),
					defaultColorPref.get(), defaultWidthPref.get());
		}
		boolean hashChanged = hash != cachedHash;
		if (hashChanged) {
			cachedHash = hash;
			cachedColor = ContextCompat.getColor(app, R.color.gpx_track);
			defaultTrackWidth = DEFAULT_WIDTH_MULTIPLIER * view.getDensity();

			RenderingRuleSearchRequest req = new RenderingRuleSearchRequest(rrs);
			req.setBooleanFilter(rrs.PROPS.R_NIGHT_MODE, nightMode);
			if (defaultColorPref != null && defaultColorPref.isSet()) {
				RenderingRuleProperty ctColor = rrs.PROPS.get(CURRENT_TRACK_COLOR_ATTR);
				if (ctColor != null) {
					req.setStringFilter(ctColor, defaultColorPref.get());
				}
			}
			if (defaultWidthPref != null && defaultWidthPref.isSet()) {
				RenderingRuleProperty ctWidth = rrs.PROPS.get(CURRENT_TRACK_WIDTH_ATTR);
				if (ctWidth != null) {
					req.setStringFilter(ctWidth, defaultWidthPref.get());
				}
			}
			String additional = "";
			if (routePoints) {
				additional = "routePoints=true";
			}
			if (currentTrack) {
				additional = (additional.length() == 0 ? "" : ";") + "currentTrack=true";
			}
			req.setIntFilter(rrs.PROPS.R_MINZOOM, tileBox.getZoom());
			req.setIntFilter(rrs.PROPS.R_MAXZOOM, tileBox.getZoom());
			if (additional.length() > 0) {
				req.setStringFilter(rrs.PROPS.R_ADDITIONAL, additional);
			}
			if (req.searchRenderingAttribute("gpx")) {
				RenderingContext rc = new RenderingContext(getContext());
				rc.setDensityValue((float) tileBox.getMapDensity());
				cachedColor = req.getIntPropertyValue(rrs.PROPS.R_COLOR);
				defaultTrackWidth = rc.getComplexValue(req, req.ALL.R_STROKE_WIDTH);
				osmandRenderer.updatePaint(req, paint, 0, false, rc);

				if (req.isSpecified(rrs.PROPS.R_SHADOW_RADIUS)) {
					int shadowColor = req.getIntPropertyValue(rrs.PROPS.R_SHADOW_COLOR);
					float shadowRadius = rc.getComplexValue(req, rrs.PROPS.R_SHADOW_RADIUS);
					shadowPaint.setColorFilter(new PorterDuffColorFilter(shadowColor, Mode.SRC_IN));
					shadowPaint.setStrokeWidth(paint.getStrokeWidth() + 2 * shadowRadius);
				}
				for (String key : cachedTrackWidth.keySet()) {
					acquireTrackWidth(key, rrs, req, rc);
				}
			} else {
				log.error("Rendering attribute gpx is not found !");
				cachedTrackWidth.replaceAll((k, v) -> defaultTrackWidth);
			}
		}
		paint.setColor(color == 0 ? cachedColor : color);
		paint.setStrokeWidth(getTrackWidth(width, defaultTrackWidth));
		borderPaint.setStrokeWidth(paint.getStrokeWidth() + AndroidUtils.dpToPx(getContext(), 2));
		return hashChanged;
	}

	private void acquireTrackWidth(@NonNull String widthKey, @NonNull RenderingRulesStorage rrs,
	                               @NonNull RenderingRuleSearchRequest req, @NonNull RenderingContext rc) {
		if (!Algorithms.isEmpty(widthKey) && Algorithms.isInt(widthKey)) {
			try {
				int widthDp = Math.min(Integer.parseInt(widthKey), MAX_SUPPORTED_TRACK_WIDTH_DP);
				float widthF = AndroidUtils.dpToPx(app, widthDp);
				cachedTrackWidth.put(widthKey, widthF);
			} catch (NumberFormatException e) {
				log.error(e.getMessage(), e);
				cachedTrackWidth.put(widthKey, defaultTrackWidth);
			}
		} else {
			RenderingRuleProperty ctWidth = rrs.PROPS.get(CURRENT_TRACK_WIDTH_ATTR);
			if (ctWidth != null) {
				req.setStringFilter(ctWidth, widthKey);
			}
			if (req.searchRenderingAttribute("gpx")) {
				float widthF = rc.getComplexValue(req, req.ALL.R_STROKE_WIDTH);
				cachedTrackWidth.put(widthKey, widthF);
			}
		}
	}

	private int calculateHash(Object... o) {
		return Arrays.hashCode(o);
	}

	private boolean isHeightmapsActive() {
		MapRendererContext mapRendererContext = NativeCoreContext.getMapRendererContext();
		if (mapRendererContext != null) {
			return mapRendererContext.isHeightmapsActive();
		}
		return false;
	}

	private void drawSelectedFilesSplits(@NonNull Canvas canvas, @NonNull RotatedTileBox tileBox,
	                                     @NonNull List<SelectedGpxFile> selectedGPXFiles) {
		if (tileBox.getZoom() >= START_ZOOM) {
			for (SelectedGpxFile selectedGpxFile : selectedGPXFiles) {
				List<GpxDisplayGroup> groups = getSplitGroups(selectedGpxFile);
				if (!Algorithms.isEmpty(groups)) {
					GpxFile gpxFile = selectedGpxFile.getGpxFile();
					TrackDbItems trackItems = getTrackDbItems(gpxFile);
					boolean selected = isGpxFileSelected(gpxFile);
					GpxDataItem gpxItem = trackItems.gpxItem();
					GpxDirItem dirItem = trackItems.dirItem();

					int color = appearanceHelper.getTrackColor(gpxFile, cachedColor, gpxItem, dirItem, selected);
					paintInnerRect.setColor(color);
					paintInnerRect.setAlpha(179);

					int contrastColor = ColorUtilities.getContrastColor(app, color, false);
					paintTextIcon.setColor(contrastColor);
					paintOuterRect.setColor(contrastColor);

					List<GpxDisplayItem> items = groups.get(0).getDisplayItems();
					List<TrackLabelType> labelTypes = getPurchasedLabelTypes(gpxFile, gpxItem, dirItem);
					TrackLabelValues labelValues = createLabelValues(selectedGpxFile, items);
					TrackMainLabel mainLabel = TrackMainLabel.resolve(
							appearanceHelper.getSplitLabelMainForTrack(gpxFile, gpxItem, dirItem), labelValues.getSplitType());
					drawSplitItems(canvas, tileBox, items, labelTypes, labelValues, mainLabel, color);
				}
			}
		}
	}

	private void drawSelectedFilesSplitsOpenGl(@NonNull MapRendererView mapRenderer, @NonNull RotatedTileBox tileBox,
	                                           @NonNull List<SelectedGpxFile> selectedGPXFiles, boolean forceUpdate) {
		if (tileBox.getZoom() >= START_ZOOM) {
			boolean changed = forceUpdate;
			boolean heightmapsActive = isHeightmapsActive();
			int startFinishPointsCount = 0;
			int splitLabelsCount = 0;
			for (SelectedGpxFile selectedGpxFile : selectedGPXFiles) {
				GpxFile gpxFile = selectedGpxFile.getGpxFile();
				String path = gpxFile.getPath();
				TrackDbItems trackItems = getTrackDbItems(gpxFile);
				boolean selected = isGpxFileSelected(gpxFile);
				GpxDataItem gpxItem = trackItems.gpxItem();
				GpxDirItem dirItem = trackItems.dirItem();

				Gpx3DLinePositionType trackLinePosition = appearanceHelper.getTrackLinePositionType(gpxFile, gpxItem, dirItem, selected);
				Gpx3DLinePositionType cachedTrackLinePositionType = cachedTracksWith3dLinePosition.get(path);
				Gpx3DVisualizationType trackVisualizationType = appearanceHelper.getTrackVisualizationType(gpxFile, gpxItem, dirItem, selected);
				Gpx3DVisualizationType cachedTrackVisualizationType = cachedTracksWith3dVisualization.get(path);
				float elevationMeters = appearanceHelper.getElevationMeters(gpxFile, gpxItem, dirItem, selected);
				float trackVerticalExaggeration = appearanceHelper.getTrackExaggeration(gpxFile, gpxItem, dirItem, selected);
				Float cachedTrackElevationMeters = cachedTracksElevation.get(path);
				Float cachedTrackVerticalExaggeration = cachedTracksVerticalExaggeration.get(path);
				int trackColor = appearanceHelper.getTrackColor(gpxFile, cachedColor, gpxItem, dirItem, selected);
				Integer cachedTrackColor = cachedTracksColors.get(path);

				if (cachedTrackVisualizationType != trackVisualizationType
						|| cachedTrackElevationMeters == null || elevationMeters != cachedTrackElevationMeters
						|| cachedTrackVerticalExaggeration == null || trackVerticalExaggeration != cachedTrackVerticalExaggeration
						|| trackLinePosition != cachedTrackLinePositionType
						|| !Algorithms.objectEquals(trackColor, cachedTrackColor)) {
					cachedTracksWith3dVisualization.put(path, trackVisualizationType);
					cachedTracksVerticalExaggeration.put(path, trackVerticalExaggeration);
					cachedTracksWith3dLinePosition.put(path, trackLinePosition);
					cachedTracksElevation.put(path, elevationMeters);
					cachedTracksColors.put(path, trackColor);
					changed = true;
				}
				if (appearanceHelper.isShowStartFinishForTrack(gpxFile, gpxItem, dirItem, selected)) {
					List<TrkSegment> segments = selectedGpxFile.getStartFinishSegments();
					for (TrkSegment segment : segments) {
						if (segment.getPoints().size() >= 2) {
							startFinishPointsCount += 2;
						}
					}
				}
				List<GpxDisplayGroup> groups = getSplitGroups(selectedGpxFile);
				if (!Algorithms.isEmpty(groups)) {
					List<GpxDisplayItem> items = groups.get(0).getDisplayItems();
					for (GpxDisplayItem item : items) {
						if (item.getLabelName(app) != null) {
							splitLabelsCount++;
						}
					}
				}
			}
			changed |= startFinishPointsCount != startFinishPointsCountCached;
			changed |= splitLabelsCount != splitLabelsCountCached;
			String bubblesKey = getLabelBubblesKey(selectedGPXFiles, tileBox);
			changed |= !Algorithms.objectEquals(bubblesKey, labelBubblesKeyCached);
			labelBubblesKeyCached = bubblesKey;
			if (!changed && !mapActivityInvalidated && !invalidated) {
				return;
			}
			startFinishPointsCountCached = startFinishPointsCount;
			splitLabelsCountCached = splitLabelsCount;
			clearSelectedFilesSplits();

			QListFloat startFinishHeights = new QListFloat();
			for (SelectedGpxFile selectedGpxFile : selectedGPXFiles) {
				QListPointI startFinishPoints = new QListPointI();
				QListInt startFinishExtraIds = new QListInt();
				SplitLabelList splitLabels = new SplitLabelList();

				GpxFile gpxFile = selectedGpxFile.getGpxFile();
				TrackDbItems trackItems = getTrackDbItems(gpxFile);
				boolean selected = isGpxFileSelected(gpxFile);
				GpxDataItem gpxItem = trackItems.gpxItem();
				GpxDirItem dirItem = trackItems.dirItem();

				Track3DStyle track3DStyle = appearanceHelper.getTrack3DStyle(gpxFile, gpxItem, dirItem, selected);
				Gpx3DLinePositionType trackLinePosition = track3DStyle.getLinePositionType();
				Gpx3DVisualizationType visualizationType = track3DStyle.getVisualizationType();

				if (appearanceHelper.isShowStartFinishForTrack(gpxFile, gpxItem, dirItem, selected)) {
					List<TrkSegment> segments = selectedGpxFile.getStartFinishSegments();
					for (TrkSegment segment : segments) {
						if (segment.getPoints().size() >= 2) {
							WptPt start = segment.getPoints().get(0);
							WptPt finish = segment.getPoints().get(segment.getPoints().size() - 1);
							if (visualizationType != Gpx3DVisualizationType.NONE && trackLinePosition == Gpx3DLinePositionType.TOP) {
								startFinishHeights.add((float) Gpx3DVisualizationType.getPointElevation(start, track3DStyle, heightmapsActive));
								startFinishHeights.add((float) Gpx3DVisualizationType.getPointElevation(finish, track3DStyle, heightmapsActive));
							}
							startFinishPoints.add(new PointI(Utilities.get31TileNumberX(start.getLon()), Utilities.get31TileNumberY(start.getLat())));
							startFinishExtraIds.add(INVALID_EXTRA_ID);
							startFinishPoints.add(new PointI(Utilities.get31TileNumberX(finish.getLon()), Utilities.get31TileNumberY(finish.getLat())));
							startFinishExtraIds.add(INVALID_EXTRA_ID);
						}
					}
				}
				List<GpxDisplayGroup> groups = getSplitGroups(selectedGpxFile);
				if (!Algorithms.isEmpty(groups)) {
					int trackColor = appearanceHelper.getTrackColor(gpxFile, cachedColor, gpxItem, dirItem, selected);
					List<GpxDisplayItem> items = groups.get(0).getDisplayItems();
					TrackLabelValues labelValues = createLabelValues(selectedGpxFile, items);
					TrackMainLabel mainLabel = TrackMainLabel.resolve(
							appearanceHelper.getSplitLabelMainForTrack(gpxFile, gpxItem, dirItem), labelValues.getSplitType());
					for (int index = 0; index < items.size(); index++) {
						GpxDisplayItem item = items.get(index);
						WptPt point = item.getLabelPoint();
						String name = labelValues.getMainText(mainLabel, index);
						int color = item.getLabelColor(trackColor, altitudeAscColor, altitudeDescColor, altitudeFlatColor);

						if (name != null) {
							SplitLabel splitLabel;
							int extraId = registerSplitLabel(selectedGpxFile, item);
							PointI point31 = new PointI(Utilities.get31TileNumberX(point.getLon()), Utilities.get31TileNumberY(point.getLat()));
							if (visualizationType == Gpx3DVisualizationType.NONE || trackLinePosition != Gpx3DLinePositionType.TOP) {
								splitLabel = new SplitLabel(point31, name, NativeUtilities.createColorARGB(color, 179), extraId);
							} else {
								float labelHeight = (float) Gpx3DVisualizationType.getPointElevation(point, track3DStyle, heightmapsActive);
								splitLabel = new SplitLabel(point31, name, NativeUtilities.createColorARGB(color, 179), extraId, labelHeight);
							}
							splitLabels.add(splitLabel);
						}
					}
					addLabelBubbles(mapRenderer, tileBox, items, labelValues, mainLabel, gpxFile, gpxItem, dirItem, trackColor);
				}
				if (!startFinishPoints.isEmpty() || !splitLabels.isEmpty()) {
					GpxAdditionalIconsProvider additionalIconsProvider = new GpxAdditionalIconsProvider(getPointsOrder() - selectedGPXFiles.size() - 800, tileBox.getDensity(),
							startFinishPoints, startFinishExtraIds, splitLabels,
							NativeUtilities.createSkImageFromBitmap(startPointImage),
							NativeUtilities.createSkImageFromBitmap(finishPointImage),
							NativeUtilities.createSkImageFromBitmap(startAndFinishImage),
							startFinishHeights,
							track3DStyle.getExaggeration());
					mapRenderer.addSymbolsProvider(additionalIconsProvider);
					additionalIconsProviders.add(additionalIconsProvider);
				}
			}
		} else {
			startFinishPointsCountCached = 0;
			splitLabelsCountCached = 0;
			clearSelectedFilesSplits();
		}
	}

	@Nullable
	private List<GpxDisplayGroup> getSplitGroups(@NonNull SelectedGpxFile selectedGpxFile) {
		TrackDrawInfo drawInfo = appearanceHelper.getTrackDrawInfoForTrack(selectedGpxFile.getGpxFile());
		if (drawInfo != null) {
			// appearance preview: the split being edited is not saved yet
			return drawInfo.getSplitType() != NO_SPLIT.getType() ? selectedGpxFile.getSplitGroups(app) : null;
		}
		GpxDataItem gpxItem = getTrackDbItems(selectedGpxFile.getGpxFile()).gpxItem();
		GpxSplitParams params = gpxItem != null ? gpxDisplayHelper.getGpxSplitParams(gpxItem) : null;
		return params != null && params.splitType() != NO_SPLIT ? selectedGpxFile.getSplitGroups(app) : null;
	}

	private boolean updateBitmaps() {
		if (hasMapRenderer()) {
			float textScale = getTextScale();
			if (this.textScale != textScale || startPointImage == null || mapRendererChanged) {
				this.textScale = textScale;
				recreateBitmaps();
				return true;
			}
		}
		return false;
	}

	private void recreateBitmaps() {
		if (hasMapRenderer()) {
			startPointImage = getScaledBitmap(R.drawable.map_track_point_start);
			finishPointImage = getScaledBitmap(R.drawable.map_track_point_finish);
			startAndFinishImage = getScaledBitmap(R.drawable.map_track_point_start_finish);
			highlightedPointImage = chartPointsHelper.createHighlightedPointBitmap();
			recreateHighlightedPointCollection();
		}
	}

	private TextRasterizer.Style getTextStyle() {
		return MapTextLayer.getTextStyle(getContext(), nightMode, textScale, view.getDensity());
	}

	private void clearSelectedFilesSplits() {
		splitLabelPointsByExtraId.clear();
		nextSplitLabelExtraId = SPLIT_LABEL_EXTRA_ID_START;

		MapRendererView mapRenderer = getMapRenderer();
		if (mapRenderer != null && labelBubblesCollection != null) {
			mapRenderer.removeSymbolsProvider(labelBubblesCollection);
			labelBubblesCollection = null;
		}
		if (mapRenderer != null && !Algorithms.isEmpty(additionalIconsProviders)) {
			List<GpxAdditionalIconsProvider> oldProviders = additionalIconsProviders;
			additionalIconsProviders = new ArrayList<>();
			for (GpxAdditionalIconsProvider provider : oldProviders) {
				mapRenderer.removeSymbolsProvider(provider);
			}
		}
	}

	@Override
	public boolean collectMapSymbolByExtraId(int extraId, @NonNull MapSelectionResult result) {
		return extraId != INVALID_EXTRA_ID && collectSplitLabelByExtraId(extraId, result);
	}

	private boolean collectSplitLabelByExtraId(int extraId, @NonNull MapSelectionResult result) {
		SelectedGpxPoint gpxPoint = splitLabelPointsByExtraId.get(extraId);
		if (gpxPoint == null) {
			return false;
		}
		collectSplitLabel(result, gpxPoint);
		return true;
	}

	private int registerSplitLabel(@NonNull SelectedGpxFile selectedGpxFile, @NonNull GpxDisplayItem item) {
		int extraId = nextSplitLabelExtraId++;
		splitLabelPointsByExtraId.put(extraId, SelectedGpxPoint.createSplitLabel(selectedGpxFile, item.getLabelPoint()));
		return extraId;
	}

	private void collectSplitLabel(@NonNull MapSelectionResult result, @NonNull SelectedGpxPoint gpxPoint) {
		for (SelectedMapObject selectedObject : result.getAllObjects()) {
			if (selectedObject.object() == gpxPoint) {
				return;
			}
		}
		removeCollectedGpxTrackPoints(result);
		result.collect(gpxPoint, this);
	}

	private void removeCollectedGpxTrackPoints(@NonNull MapSelectionResult result) {
		result.getAllObjects().removeIf(selectedObject ->
				selectedObject.provider() == this
						&& selectedObject.object() instanceof SelectedGpxPoint gpxPoint
						&& !gpxPoint.isSplitLabel());
	}

	@Nullable
	@Override
	protected Bitmap getScaledBitmap(int drawableId) {
		return app.getUIUtilities().getScaledBitmap(getMapActivity(), drawableId, textScale);
	}

	@NonNull
	private List<TrackLabelType> getPurchasedLabelTypes(@NonNull GpxFile gpxFile, @Nullable GpxDataItem gpxItem,
	                                                    @Nullable GpxDirItem dirItem) {
		List<TrackLabelType> types = TrackLabelType.parse(appearanceHelper.getSplitLabelsForTrack(gpxFile, gpxItem, dirItem));
		types.removeIf(type -> !TrackLabelValues.isPurchased(app, type));
		return types;
	}

	private void drawSplitItems(@NonNull Canvas canvas, @NonNull RotatedTileBox tileBox,
	                            @NonNull List<GpxDisplayItem> items, @NonNull List<TrackLabelType> labelTypes,
	                            @NonNull TrackLabelValues labelValues, @NonNull TrackMainLabel mainLabel, int trackColor) {
		List<RectF> bubbles = new ArrayList<>();
		QuadRect latLonBounds = tileBox.getLatLonBounds();
		float density = tileBox.getDensity();
		int r = (int) (12 * density);
		paintTextIcon.setTextSize(r);
		int dr = r * 3 / 2;
		float px = -1;
		float py = -1;
		for (int k = 0; k < items.size(); k++) {
			GpxDisplayItem i = items.get(k);
			WptPt point = i.getLabelPoint();
			if (point != null && point.getLat() >= latLonBounds.bottom && point.getLat() <= latLonBounds.top
					&& point.getLon() >= latLonBounds.left && point.getLon() <= latLonBounds.right) {
				float x = tileBox.getPixXFromLatLon(point.getLat(), point.getLon());
				float y = tileBox.getPixYFromLatLon(point.getLat(), point.getLon());
				if (px != -1 || py != -1) {
					if (Math.abs(x - px) <= dr && Math.abs(y - py) <= dr) {
						continue;
					}
				}
				px = x;
				py = y;
				int color = i.getLabelColor(trackColor, altitudeAscColor, altitudeDescColor, altitudeFlatColor);
				String name = labelValues.getMainText(mainLabel, k);
				if (name != null) {
					paintInnerRect.setColor(color);
					paintInnerRect.setAlpha(179);
					int contrastColor = ColorUtilities.getContrastColor(app, color, false);
					paintTextIcon.setColor(contrastColor);
					paintOuterRect.setColor(contrastColor);

					Rect bounds = new Rect();
					paintTextIcon.getTextBounds(name, 0, name.length(), bounds);
					float nameHalfWidth = bounds.width() / 2f;
					float nameHalfHeight = bounds.height() / 2f;
					float d = (float) Math.ceil(density);
					RectF rect = new RectF(x - nameHalfWidth - 2 * d, y - nameHalfHeight - 2 * d,
							x + nameHalfWidth + 3 * d, y + nameHalfHeight + 3 * d);
					canvas.drawRoundRect(rect, 0, 0, paintInnerRect);
					canvas.drawRoundRect(rect, 0, 0, paintOuterRect);
					canvas.drawText(name, x, y + nameHalfHeight, paintTextIcon);
					drawLabelBubble(canvas, tileBox, x, rect.top, k, labelTypes, labelValues, color, bubbles);
				}
			}
		}
	}

	/**
	 * Draws the data bubble of #24997 above a split label (v1). A bubble that would cover an already drawn one
	 * is skipped; the split label itself stays.
	 */
	private void drawLabelBubble(@NonNull Canvas canvas, @NonNull RotatedTileBox tileBox, float x, float anchorY,
	                             int index, @NonNull List<TrackLabelType> types, @NonNull TrackLabelValues values,
	                             int color, @NonNull List<RectF> bubbles) {
		Bitmap bitmap = createLabelBubble(tileBox.getDensity(), index, types, values, color);
		if (bitmap == null) {
			return;
		}
		float density = tileBox.getDensity();
		float bottom = anchorY - density;
		RectF bubble = new RectF(x - bitmap.getWidth() / 2f, bottom - bitmap.getHeight(), x + bitmap.getWidth() / 2f, bottom);
		for (RectF drawn : bubbles) {
			if (RectF.intersects(drawn, bubble)) {
				return;
			}
		}
		bubbles.add(bubble);
		canvas.drawBitmap(bitmap, bubble.left, bubble.top, null);
	}

	/** The bubble as a picture: a white pill with an icon and a value per data type; null when no value is known. */
	@Nullable
	private Bitmap createLabelBubble(float density, int index, @NonNull List<TrackLabelType> types,
	                                 @NonNull TrackLabelValues values, int trackColor) {
		List<TrackLabelType> shown = new ArrayList<>();
		List<String> texts = new ArrayList<>();
		for (TrackLabelType type : types) {
			String value = values.getValue(type, index);
			if (value != null) {
				shown.add(type);
				texts.add(value);
			}
		}
		if (shown.isEmpty()) {
			return null;
		}
		paintBubbleText.setTextSize(12 * density);
		paintBubbleStroke.setColor(trackColor | 0xFF000000);
		float iconSize = 14 * density;
		float iconGap = 3 * density;
		float divider = 6 * density;
		float padding = 7 * density;
		float stroke = paintBubbleStroke.getStrokeWidth();
		float height = 22 * density;
		float width = 2 * padding;
		for (int i = 0; i < shown.size(); i++) {
			width += iconSize + iconGap + paintBubbleText.measureText(texts.get(i));
			if (i > 0) {
				width += 2 * divider;
			}
		}
		float tail = 6 * density;
		Bitmap bitmap = Bitmap.createBitmap((int) Math.ceil(width + stroke), (int) Math.ceil(height + tail + stroke), Bitmap.Config.ARGB_8888);
		Canvas canvas = new Canvas(bitmap);
		RectF bubble = new RectF(stroke / 2, stroke / 2, stroke / 2 + width, stroke / 2 + height);
		float radius = height / 2;
		Path shape = new Path();
		shape.addRoundRect(bubble, radius, radius, Path.Direction.CW);
		Path tailPath = new Path();
		tailPath.moveTo(bubble.centerX() - tail, bubble.bottom - stroke);
		tailPath.lineTo(bubble.centerX(), bubble.bottom + tail);
		tailPath.lineTo(bubble.centerX() + tail, bubble.bottom - stroke);
		tailPath.close();
		shape.op(tailPath, Path.Op.UNION);
		canvas.drawPath(shape, paintBubble);
		canvas.drawPath(shape, paintBubbleStroke);

		float left = bubble.left + padding;
		float centerY = bubble.centerY();
		Rect textBounds = new Rect();
		for (int i = 0; i < shown.size(); i++) {
			if (i > 0) {
				left += divider;
				canvas.drawLine(left, centerY - iconSize / 2, left, centerY + iconSize / 2, paintBubbleDivider);
				left += divider;
			}
			Bitmap icon = getBubbleIcon(shown.get(i).iconId, trackColor, (int) iconSize);
			if (icon != null) {
				canvas.drawBitmap(icon, left, centerY - iconSize / 2, null);
			}
			left += iconSize + iconGap;
			String text = texts.get(i);
			paintBubbleText.getTextBounds(text, 0, text.length(), textBounds);
			canvas.drawText(text, left, centerY - textBounds.exactCenterY(), paintBubbleText);
			left += paintBubbleText.measureText(text);
		}
		return bitmap;
	}

	/** Bubbles are placed per zoom, so a change of zoom or of the chosen data rebuilds them. */
	@NonNull
	private String getLabelBubblesKey(@NonNull List<SelectedGpxFile> files, @NonNull RotatedTileBox tileBox) {
		StringBuilder key = new StringBuilder();
		for (SelectedGpxFile file : files) {
			GpxFile gpxFile = file.getGpxFile();
			TrackDbItems trackItems = getTrackDbItems(gpxFile);
			List<TrackLabelType> types = getPurchasedLabelTypes(gpxFile, trackItems.gpxItem(), trackItems.dirItem());
			if (!types.isEmpty()) {
				key.append(gpxFile.getPath()).append(':').append(TrackLabelType.format(types))
						.append(':').append(appearanceHelper.getSplitLabelMainForTrack(gpxFile, trackItems.gpxItem(), trackItems.dirItem()))
						.append(':').append(file.getAvailableFullTrackAnalysisToDisplay(app) != null).append(';');
			}
		}
		return key.length() > 0 ? key.append(tileBox.getZoom()).toString() : "";
	}

	/**
	 * v2 draws split labels in the core, so the data bubble is a map marker whose picture sits above the label.
	 * Bubbles are thinned at the current zoom the same way as on the canvas.
	 */
	private void addLabelBubbles(@NonNull MapRendererView mapRenderer, @NonNull RotatedTileBox tileBox,
	                             @NonNull List<GpxDisplayItem> items, @NonNull TrackLabelValues values,
	                             @NonNull TrackMainLabel mainLabel, @NonNull GpxFile gpxFile, @Nullable GpxDataItem gpxItem,
	                             @Nullable GpxDirItem dirItem, int trackColor) {
		List<TrackLabelType> types = getPurchasedLabelTypes(gpxFile, gpxItem, dirItem);
		if (types.isEmpty()) {
			return;
		}
		if (labelBubblesCollection == null) {
			labelBubblesCollection = new MapMarkersCollection();
			mapRenderer.addSymbolsProvider(labelBubblesCollection);
		}
		float density = tileBox.getDensity();
		List<RectF> placed = new ArrayList<>();
		RotatedTileBox box = tileBox.copy();
		for (int i = 0; i < items.size(); i++) {
			GpxDisplayItem item = items.get(i);
			int color = item.getLabelColor(trackColor, altitudeAscColor, altitudeDescColor, altitudeFlatColor);
			Bitmap bitmap = createLabelBubble(density, i, types, values, color);
			if (bitmap == null) {
				continue;
			}
			int offset = (int) (13 * density); // the tail touches the top of the core split label
			WptPt point = item.getLabelPoint();
			float x = box.getPixXFromLatLon(point.getLat(), point.getLon());
			float y = box.getPixYFromLatLon(point.getLat(), point.getLon());
			RectF rect = new RectF(x - bitmap.getWidth() / 2f, y - offset - bitmap.getHeight(),
					x + bitmap.getWidth() / 2f, y - offset);
			boolean overlaps = false;
			for (RectF other : placed) {
				if (RectF.intersects(other, rect)) {
					overlaps = true;
					break;
				}
			}
			if (overlaps) {
				continue;
			}
			placed.add(rect);
			MapMarkerBuilder builder = new MapMarkerBuilder();
			builder.setBaseOrder(getPointsOrder() - 900);
			builder.setIsAccuracyCircleSupported(false);
			builder.setPinIcon(NativeUtilities.createSkImageFromBitmap(bitmap));
			builder.setPinIconVerticalAlignment(net.osmand.core.jni.MapMarker.PinIconVerticalAlignment.Top);
			builder.setPinIconHorisontalAlignment(net.osmand.core.jni.MapMarker.PinIconHorisontalAlignment.CenterHorizontal);
			builder.setPinIconOffset(new PointI(0, -offset));
			builder.setPosition(new PointI(Utilities.get31TileNumberX(point.getLon()), Utilities.get31TileNumberY(point.getLat())));
			builder.buildAndAddToCollection(labelBubblesCollection);
		}
	}

	@NonNull
	private TrackLabelValues createLabelValues(@NonNull SelectedGpxFile selectedGpxFile, @NonNull List<GpxDisplayItem> items) {
		GpxTrackAnalysis fullAnalysis = selectedGpxFile.getAvailableFullTrackAnalysisToDisplay(app);
		if (fullAnalysis == null) {
			selectedGpxFile.requestFullTrackAnalysisToDisplay(app);
		}
		return new TrackLabelValues(app, items, fullAnalysis);
	}

	@Nullable
	private Bitmap getBubbleIcon(int iconId, int color, int size) {
		int key = iconId * 31 + color;
		Bitmap bitmap = bubbleIcons.get(key);
		if (bitmap == null || bitmap.getWidth() != size) {
			Drawable drawable = app.getUIUtilities().getPaintedIcon(iconId, color | 0xFF000000);
			if (drawable == null) {
				return null;
			}
			bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
			Canvas iconCanvas = new Canvas(bitmap);
			drawable.setBounds(0, 0, size, size);
			drawable.draw(iconCanvas);
			bubbleIcons.put(key, bitmap);
		}
		return bitmap;
	}

	private void drawDirectionArrows(Canvas canvas, RotatedTileBox tileBox, List<SelectedGpxFile> selectedGPXFiles,
	                                 Map<RenderableSegment, DashedPaths> dashedPathsForArrows) {
		if (!tileBox.isZoomAnimated()) {
			QuadRect correctedQuadRect = getCorrectedQuadRect(tileBox.getLatLonBounds());
			KQuadRect kCorrectedQuadRect = SharedUtil.kQuadRect(correctedQuadRect);
			for (SelectedGpxFile selectedGpxFile : selectedGPXFiles) {
				GpxFile gpxFile = selectedGpxFile.getGpxFile();
				TrackDbItems trackItems = getTrackDbItems(gpxFile);
				boolean selected = isGpxFileSelected(gpxFile);
				GpxDataItem gpxItem = trackItems.gpxItem();
				GpxDirItem dirItem = trackItems.dirItem();

				CachedTrack cachedTrack = getCachedTrack(selectedGpxFile);

				boolean showArrows = appearanceHelper.isShowArrowsForTrack(gpxFile, gpxItem, dirItem, selected);
				String coloringTypeName = appearanceHelper.getAvailableOrDefaultColoringType(cachedTrack, gpxItem, dirItem, selected);
				ColoringType coloringType = ColoringType.Companion.requireValueOf(ColoringPurpose.TRACK, coloringTypeName);
				String gradientColorPalette = appearanceHelper.getTrackGradientPalette(gpxFile, gpxItem, dirItem, selected);

				if (!showArrows || coloringType.isRouteInfoAttribute()
						|| !KQuadRect.Companion.trivialOverlap(kCorrectedQuadRect,
						GpxUtilities.INSTANCE.calculateTrackBounds(selectedGpxFile.getPointsToDisplay()))) {
					continue;
				}
				String width = appearanceHelper.getTrackWidth(gpxFile, defaultWidthPref.get(), gpxItem, dirItem);
				float trackWidth = getTrackWidth(width, defaultTrackWidth);
				int trackColor = appearanceHelper.getTrackColor(gpxFile, cachedColor, gpxItem, dirItem, selected);
				GradientScaleType scaleType = coloringType.toGradientScaleType();
				if (scaleType != null && !selectedGpxFile.isShowCurrentTrack()
						&& selectedGpxFile.getAvailableFullTrackAnalysisToDisplay(app) == null) {
					selectedGpxFile.requestFullTrackAnalysisToDisplay(app);
					scaleType = null;
				}

				List<TrkSegment> segments = scaleType != null
						? getCachedSegments(selectedGpxFile, scaleType, gradientColorPalette, false)
						: selectedGpxFile.getPointsToDisplay();
				for (TrkSegment segment : segments) {
					if (segment.getRenderer() instanceof RenderableSegment renderableSegment) {
						renderableSegment.drawDirectionArrows(canvas, tileBox, correctedQuadRect,
								trackColor, trackWidth, invalidated, dashedPathsForArrows.get(renderableSegment));
					}
				}
			}
		}
	}

	private void drawSelectedFilesStartEndPoints(Canvas canvas, RotatedTileBox tileBox, List<SelectedGpxFile> selectedGPXFiles) {
		if (tileBox.getZoom() >= START_ZOOM) {
			for (SelectedGpxFile selectedGpxFile : selectedGPXFiles) {
				GpxFile gpxFile = selectedGpxFile.getGpxFile();
				TrackDbItems trackItems = getTrackDbItems(gpxFile);
				boolean selected = isGpxFileSelected(gpxFile);
				GpxDataItem gpxItem = trackItems.gpxItem();
				GpxDirItem dirItem = trackItems.dirItem();

				if (appearanceHelper.isShowStartFinishForTrack(gpxFile, gpxItem, dirItem, selected)) {
					List<TrkSegment> segments = selectedGpxFile.getStartFinishSegments();
					for (TrkSegment segment : segments) {
						if (segment.getPoints().size() >= 2) {
							WptPt start = segment.getPoints().get(0);
							WptPt end = segment.getPoints().get(segment.getPoints().size() - 1);
							drawStartEndPoints(canvas, tileBox, start, selectedGpxFile.isShowCurrentTrack() ? null : end);
						}
					}
				}
			}
		}
	}

	private void drawStartEndPoints(@NonNull Canvas canvas, @NonNull RotatedTileBox tileBox, @Nullable WptPt start, @Nullable WptPt end) {
		int startX = start != null ? (int) tileBox.getPixXFromLatLon(start.getLat(), start.getLon()) : 0;
		int startY = start != null ? (int) tileBox.getPixYFromLatLon(start.getLat(), start.getLon()) : 0;
		int endX = end != null ? (int) tileBox.getPixXFromLatLon(end.getLat(), end.getLon()) : 0;
		int endY = end != null ? (int) tileBox.getPixYFromLatLon(end.getLat(), end.getLon()) : 0;

		int iconSize = AndroidUtils.dpToPx(getContext(), 14);
		QuadRect startRectWithoutShadow = calculateRect(startX, startY, iconSize, iconSize);
		QuadRect endRectWithoutShadow = calculateRect(endX, endY, iconSize, iconSize);

		if (start != null && end != null && QuadRect.intersects(startRectWithoutShadow, endRectWithoutShadow)) {
			QuadRect startAndFinishRect = calculateRect(startX, startY, startAndFinishIcon.getIntrinsicWidth(), startAndFinishIcon.getIntrinsicHeight());
			drawPoint(canvas, startAndFinishRect, startAndFinishIcon);
		} else {
			if (start != null) {
				QuadRect startRect = calculateRect(startX, startY, startPointIcon.getIntrinsicWidth(), startPointIcon.getIntrinsicHeight());
				drawPoint(canvas, startRect, startPointIcon);
			}
			if (end != null) {
				QuadRect endRect = calculateRect(endX, endY, finishPointIcon.getIntrinsicWidth(), finishPointIcon.getIntrinsicHeight());
				drawPoint(canvas, endRect, finishPointIcon);
			}
		}
	}

	private void drawPoint(@NonNull Canvas canvas, @NonNull QuadRect rect, @NonNull Drawable icon) {
		icon.setBounds((int) rect.left, (int) rect.top, (int) rect.right, (int) rect.bottom);
		icon.draw(canvas);
	}

	private void drawSelectedFilesPoints(@NonNull Canvas canvas, @NonNull RotatedTileBox tileBox,
	                                     @NonNull List<SelectedGpxFile> selectedGPXFiles) {
		if (tileBox.getZoom() >= START_ZOOM) {
			float textScale = getTextScale();
			float iconSize = getIconSize(app);
			QuadTree<QuadRect> boundIntersections = initBoundIntersections(tileBox);

			List<LatLon> fullObjectsLatLon = new ArrayList<>();
			List<LatLon> smallObjectsLatLon = new ArrayList<>();
			Map<WptPt, SelectedGpxFile> pointFileMap = new HashMap<>();
			Map<WptPt, MapMarker> wptMarkers = null;
			// request to load
			QuadRect latLonBounds = tileBox.getLatLonBounds();
			for (SelectedGpxFile g : selectedGPXFiles) {
				List<Pair<WptPt, MapMarker>> fullObjects = new ArrayList<>();
				int fileColor = getFileColor(g);
				boolean synced = isSynced(g.getGpxFile());
				boolean selected = isGpxFileSelected(g.getGpxFile());
				for (WptPt wpt : getSelectedFilePoints(g)) {
					if (wpt.getLat() >= latLonBounds.bottom && wpt.getLat() <= latLonBounds.top
							&& wpt.getLon() >= latLonBounds.left && wpt.getLon() <= latLonBounds.right
							&& wpt != contextMenuLayer.getMoveableObject() && !isPointHidden(g, wpt)) {
						pointFileMap.put(wpt, g);
						MapMarker marker = null;
						if (synced) {
							if (wptMarkers == null) {
								wptMarkers = mapMarkersHelper.getWptPtMarkers();
							}
							marker = wptMarkers.get(wpt);
							if (marker == null || marker.history && !settings.KEEP_PASSED_MARKERS_ON_MAP.get()) {
								continue;
							}
						}
						pointsCache.add(wpt);
						float x = tileBox.getPixXFromLatLon(wpt.getLat(), wpt.getLon());
						float y = tileBox.getPixYFromLatLon(wpt.getLat(), wpt.getLon());

						if (intersects(boundIntersections, x, y, iconSize, iconSize)) {
							@ColorInt
							int color;
							if (selected) {
								if (marker != null && marker.history) {
									color = grayColor;
								} else {
									color = getPointColor(wpt, fileColor);
								}
							} else {
								color = disabledColor;
							}
							PointImageDrawable pointImageDrawable = PointImageUtils.getFromPoint(getContext(), color,
									true, wpt);
							pointImageDrawable.drawSmallPoint(canvas, x, y, textScale);
							smallObjectsLatLon.add(new LatLon(wpt.getLat(), wpt.getLon()));
						} else {
							fullObjects.add(new Pair<>(wpt, marker));
							fullObjectsLatLon.add(new LatLon(wpt.getLat(), wpt.getLon()));
						}
					}
					if (wpt == contextMenuLayer.getMoveableObject()) {
						pointFileMap.put(wpt, g);
					}
				}
				for (Pair<WptPt, MapMarker> pair : fullObjects) {
					WptPt wpt = pair.first;
					float x = tileBox.getPixXFromLatLon(wpt.getLat(), wpt.getLon());
					float y = tileBox.getPixYFromLatLon(wpt.getLat(), wpt.getLon());
					int pointColor = selected ? getPointColor(wpt, fileColor) : disabledColor;
					drawBigPoint(canvas, wpt, pointColor, x, y, pair.second, textScale);
				}
			}
			if (trackChartPoints != null && trackChartPoints.getHighlightedPoint() != null) {
				LatLon highlightedPoint = trackChartPoints.getHighlightedPoint();
				chartPointsHelper.drawHighlightedPoint(highlightedPoint, canvas, tileBox);
			}
			this.fullObjectsLatLon = fullObjectsLatLon;
			this.smallObjectsLatLon = smallObjectsLatLon;
			this.pointFileMap = pointFileMap;
		}
	}

	private void drawSelectedFilesPointsOpenGl(@NonNull MapRendererView mapRenderer, @NonNull RotatedTileBox tileBox,
	                                           @NonNull List<SelectedGpxFile> selectedGPXFiles, boolean forceUpdate) {
		if (tileBox.getZoom() >= START_ZOOM) {
			if (trackChartPoints != null && trackChartPoints.getHighlightedPoint() != null) {
				LatLon highlightedPoint = trackChartPoints.getHighlightedPoint();
				if (!Algorithms.objectEquals(highlightedPointLocationCached, highlightedPoint)) {
					highlightedPointLocationCached = highlightedPoint;
					setHighlightedPointMarkerLocation(highlightedPoint);
					setHighlightedPointMarkerVisibility(true);
				}
			} else {
				setHighlightedPointMarkerVisibility(false);
			}

			int pointsCount = 0;
			int hiddenGroupsCount = 0;
			for (SelectedGpxFile g : selectedGPXFiles) {
				pointsCount += getSelectedFilePointsSize(g);
				hiddenGroupsCount += g.getHiddenGroupsCount();
			}
			boolean textVisible = isTextVisible();
			boolean changeMarkerPositionMode = contextMenuLayer.isInChangeMarkerPositionMode();
			if (!forceUpdate && pointCountCached == pointsCount
					&& hiddenGroupsCountCached == hiddenGroupsCount
					&& textVisible == textVisibleCached
					&& changeMarkerPositionModeCached == changeMarkerPositionMode
					&& !mapActivityInvalidated && !invalidated) {
				return;
			}
			pointCountCached = pointsCount;
			hiddenGroupsCountCached = hiddenGroupsCount;
			textVisibleCached = textVisible;
			changeMarkerPositionModeCached = changeMarkerPositionMode;
			clearPoints();

			pointsTileProvider = new WptPtTileProvider(getContext(), getPointsOrder() - 300,
					textVisible, getTextStyle(), view.getDensity());

			float textScale = getTextScale();
			Map<WptPt, SelectedGpxFile> pointFileMap = new HashMap<>();
			Map<WptPt, MapMarker> wptMarkers = null;
			for (SelectedGpxFile g : selectedGPXFiles) {
				int fileColor = getFileColor(g);
				boolean synced = isSynced(g.getGpxFile());
				boolean selected = isGpxFileSelected(g.getGpxFile());
				for (WptPt wpt : getSelectedFilePoints(g)) {
					if (wpt != contextMenuLayer.getMoveableObject() && !isPointHidden(g, wpt)) {
						pointFileMap.put(wpt, g);
						MapMarker marker = null;
						if (synced) {
							if (wptMarkers == null) {
								wptMarkers = mapMarkersHelper.getWptPtMarkers();
							}
							marker = wptMarkers.get(wpt);
							if (marker == null || marker.history && !settings.KEEP_PASSED_MARKERS_ON_MAP.get()) {
								continue;
							}
						}
						boolean history = false;
						int color;
						if (selected) {
							if (marker != null && marker.history) {
								color = grayColor;
								history = true;
							} else {
								color = getPointColor(wpt, fileColor);
							}
						} else {
							color = disabledColor;
						}
						pointsTileProvider.addToData(wpt, color, true, marker != null, history, textScale);
					}
					if (wpt == contextMenuLayer.getMoveableObject()) {
						pointFileMap.put(wpt, g);
					}
				}
			}
			this.pointFileMap = pointFileMap;

			if (!pointsTileProvider.getPoints31().isEmpty()) {
				pointsTileProvider.drawSymbols(mapRenderer);
			}
		} else {
			highlightedPointLocationCached = null;
			setHighlightedPointMarkerVisibility(false);
			pointCountCached = 0;
			hiddenGroupsCountCached = 0;
			clearPoints();
		}
	}

	private void setHighlightedPointMarkerLocation(LatLon latLon) {
		MapRendererView mapRenderer = getMapRenderer();
		if (mapRenderer != null && highlightedPointMarker != null) {
			highlightedPointMarker.setPosition(new PointI(MapUtils.get31TileNumberX(latLon.getLongitude()),
					MapUtils.get31TileNumberY(latLon.getLatitude())));
		}
	}

	private void setHighlightedPointMarkerVisibility(boolean visible) {
		if (highlightedPointMarker != null) {
			highlightedPointMarker.setIsHidden(!visible);
		}
	}

	private void clearPoints() {
		MapRendererView mapRenderer = getMapRenderer();
		if (mapRenderer == null || pointsTileProvider == null) {
			return;
		}
		pointsTileProvider.clearSymbols(mapRenderer);
		pointsTileProvider = null;
	}

	private boolean isSynced(@NonNull GpxFile gpxFile) {
		MapMarkersGroup markersGroup = mapMarkersHelper.getMarkersGroup(gpxFile);
		return markersGroup != null && !markersGroup.isDisabled();
	}

	private void drawXAxisPoints(@Nullable TrackChartPoints chartPoints, @NonNull Canvas canvas,
	                             @NonNull RotatedTileBox tileBox) {
		if (chartPoints != null) {
			List<LatLon> xAxisPoints = chartPoints.getXAxisPoints();
			if (!Algorithms.isEmpty(xAxisPoints)) {
				int pointColor = trackChartPoints.getSegmentColor();
				if (pointColor == 0) {
					GpxFile gpxFile = trackChartPoints.getGpx();
					KFile file = new KFile(gpxFile.getPath());
					KFile dir = file.getParentFile();
					boolean selected = isGpxFileSelected(gpxFile);
					GpxDataItem gpxItem = gpxDbHelper.getItem(file);
					GpxDirItem dirItem = dir != null ? gpxDbHelper.getGpxDirItem(dir) : null;
					pointColor = appearanceHelper.getTrackColor(gpxFile, cachedColor, gpxItem, dirItem, selected);
					trackChartPoints.setSegmentColor(pointColor);
				}
				chartPointsHelper.drawXAxisPoints(xAxisPoints, pointColor, canvas, tileBox);
			}
		}
	}

	private void drawXAxisPointsOpenGl(@Nullable TrackChartPoints chartPoints, @NonNull MapRendererView mapRenderer,
	                                   @NonNull RotatedTileBox tileBox) {
		if (chartPoints != null) {
			List<LatLon> xAxisPoints = chartPoints.getXAxisPoints();
			if (Algorithms.objectEquals(xAxisPointsCached, xAxisPoints)
					&& trackChartPointsProvider != null && !mapActivityInvalidated && !invalidated) {
				return;
			}
			xAxisPointsCached = xAxisPoints;
			clearXAxisPoints();
			if (!Algorithms.isEmpty(xAxisPoints)) {
				int pointColor = trackChartPoints.getSegmentColor();
				if (pointColor == 0) {
					GpxFile gpxFile = trackChartPoints.getGpx();
					KFile file = new KFile(gpxFile.getPath());
					KFile dir = file.getParentFile();
					boolean selected = isGpxFileSelected(gpxFile);
					GpxDataItem gpxItem = gpxDbHelper.getItem(file);
					GpxDirItem dirItem = dir != null ? gpxDbHelper.getGpxDirItem(dir) : null;
					pointColor = appearanceHelper.getTrackColor(gpxFile, cachedColor, gpxItem, dirItem, selected);
				}
				Bitmap pointBitmap = chartPointsHelper.createXAxisPointBitmap(pointColor, tileBox.getDensity());
				trackChartPointsProvider = new LocationPointsTileProvider(getPointsOrder() - 500, xAxisPoints, pointBitmap);
				trackChartPointsProvider.drawPoints(mapRenderer);
			}
		} else {
			clearXAxisPoints();
		}
	}

	private void clearXAxisPoints() {
		MapRendererView mapRenderer = getMapRenderer();
		if (mapRenderer != null && trackChartPointsProvider != null) {
			trackChartPointsProvider.clearPoints(mapRenderer);
			trackChartPointsProvider = null;
		}
	}

	private void recreateHighlightedPointCollection() {
		MapRendererView mapRenderer = getMapRenderer();
		if (mapRenderer != null) {
			clearHighlightedPointCollection();

			highlightedPointCollection = new MapMarkersCollection();
			MapMarkerBuilder builder = new MapMarkerBuilder();
			builder.setBaseOrder(getPointsOrder() - 600);
			builder.setIsAccuracyCircleSupported(false);
			builder.setIsHidden(true);
			builder.setPinIcon(NativeUtilities.createSkImageFromBitmap(highlightedPointImage));
			highlightedPointMarker = builder.buildAndAddToCollection(highlightedPointCollection);
			mapRenderer.addSymbolsProvider(highlightedPointCollection);
		}
	}

	private void clearHighlightedPointCollection() {
		MapRendererView mapRenderer = getMapRenderer();
		if (mapRenderer != null && highlightedPointCollection != null) {
			mapRenderer.removeSymbolsProvider(highlightedPointCollection);
			highlightedPointCollection = null;
		}
	}

	private int getFileColor(@NonNull SelectedGpxFile g) {
		return g.getColor() == 0 ? defPointColor : g.getColor();
	}

	private void drawBigPoint(@NonNull Canvas canvas, @Nullable WptPt wpt, int pointColor,
	                          float x, float y, @Nullable MapMarker marker, float textScale) {
		PointImageDrawable drawable = createWaypointIcon(pointColor, wpt, marker);
		boolean history = marker != null && marker.history;
		drawable.drawPoint(canvas, x, y, textScale, history);
	}

	@NonNull
	public PointImageDrawable createWaypointIcon(@ColorInt int pointColor, @Nullable WptPt wpt,
	                                             @Nullable MapMarker marker) {
		return createWaypointIcon(pointColor, wpt, marker != null);
	}

	@NonNull
	public PointImageDrawable createWaypointIcon(@ColorInt int pointColor, @Nullable WptPt wpt, boolean synced) {
		return PointImageUtils.getFromPoint(getContext(), pointColor, true, synced, wpt);
	}

	@NonNull
	public PointImageDrawable createWaypointIcon(@ColorInt int pointColor, boolean synced,
	                                             @NonNull String iconName, @Nullable String bgTypeName) {
		return PointImageUtils.getFromPoint(getContext(), pointColor, true, synced, iconName, bgTypeName);
	}

	@ColorInt
	private int getPointColor(@NonNull WptPt o, @ColorInt int fileColor) {
		boolean visit = isPointVisited(o);
		return visit ? visitedColor : Objects.requireNonNull(o.getColor(fileColor));
	}

	// Returns the dashed paths drawn without a map renderer, the direction arrows are placed on their dashes
	@NonNull
	private Map<RenderableSegment, DashedPaths> drawSelectedFilesSegments(Canvas canvas, RotatedTileBox tileBox,
	                                                                      List<SelectedGpxFile> selectedGPXFiles,
	                                                                      DrawSettings settings) {
		Map<RenderableSegment, DashedPaths> dashedPathsForArrows = new HashMap<>();
		SelectedGpxFile currentTrack = null;
		int baseOrder = getBaseOrder();
		for (SelectedGpxFile selectedGpxFile : selectedGPXFiles) {
			GpxFile gpxFile = selectedGpxFile.getGpxFile();
			TrackDbItems trackItems = getTrackDbItems(gpxFile);
			GpxDataItem gpxItem = trackItems.gpxItem();
			GpxDirItem dirItem = trackItems.dirItem();
			String width = appearanceHelper.getTrackWidth(gpxFile, defaultWidthPref.get(), gpxItem, dirItem);
			cachedTrackWidth.putIfAbsent(width, null);
			if (selectedGpxFile.isShowCurrentTrack()) {
				currentTrack = selectedGpxFile;
			} else {
				drawSelectedFileSegments(selectedGpxFile, false, canvas, tileBox, settings, baseOrder,
						dashedPathsForArrows);
			}
			baseOrder -= GpxGeometryWay.VECTOR_LINES_RESERVED;
		}
		if (currentTrack != null) {
			drawSelectedFileSegments(currentTrack, true, canvas, tileBox, settings, baseOrder,
					dashedPathsForArrows);
		}
		return dashedPathsForArrows;
	}

	private void drawSelectedFileSegments(SelectedGpxFile selectedGpxFile, boolean currentTrack,
	                                      Canvas canvas, RotatedTileBox tileBox, DrawSettings settings,
	                                      int baseOrder, Map<RenderableSegment, DashedPaths> dashedPathsForArrows) {
		boolean hasMapRenderer = hasMapRenderer();
		GpxFile gpxFile = selectedGpxFile.getGpxFileToDisplay();
		String gpxFilePath = gpxFile.getPath();

		boolean visible = isGpxFileVisible(selectedGpxFile, tileBox);
		if (!visible) {
			removeSelectedFilesSegments(gpxFilePath);
			return;
		}
		TrackDbItems trackItems = getTrackDbItems(gpxFile);
		boolean selected = isGpxFileSelected(gpxFile);
		GpxDataItem gpxItem = trackItems.gpxItem();
		GpxDirItem dirItem = trackItems.dirItem();

		CachedTrack cachedTrack = getCachedTrack(selectedGpxFile);
		String coloringTypeName = appearanceHelper.getAvailableOrDefaultColoringType(cachedTrack, gpxItem, dirItem, selected);
		ColoringType coloringType = ColoringType.Companion.requireValueOf(ColoringPurpose.TRACK, coloringTypeName);
		String colorPalette = appearanceHelper.getTrackGradientPalette(gpxFile, gpxItem, dirItem, selected);
		String routeIndoAttribute = ColoringType.Companion.getRouteInfoAttribute(coloringTypeName);

		Track3DStyle track3DStyle = appearanceHelper.getTrack3DStyle(gpxFile, gpxItem, dirItem, selected);
		ColoringType outlineColoringType = ColoringType.Companion.valueOf(track3DStyle.getWallColorType());
		GradientScaleType scaleType = coloringType.toGradientScaleType();
		GradientScaleType outlineScaleType = outlineColoringType != null ? outlineColoringType.toGradientScaleType() : null;
		boolean analysisPending = !currentTrack && (scaleType != null || outlineScaleType != null)
				&& selectedGpxFile.getAvailableFullTrackAnalysisToDisplay(app) == null;
		if (analysisPending) {
			selectedGpxFile.requestFullTrackAnalysisToDisplay(app);
			coloringType = ColoringType.TRACK_SOLID;
			scaleType = null;
			outlineScaleType = null;
			if (outlineColoringType != null && outlineColoringType.isGradient()) {
				outlineColoringType = ColoringType.TRACK_SOLID;
				track3DStyle = new Track3DStyle(track3DStyle.getVisualizationType(), Gpx3DWallColorType.SOLID,
						track3DStyle.getLinePositionType(), track3DStyle.getExaggeration(), track3DStyle.getElevation());
			}
		}

		boolean gradient = scaleType != null || hasMapRenderer && outlineScaleType != null;
		if (!gpxFile.hasTrkPt() && gradient) {
			removeSelectedFilesSegments(gpxFilePath);
			return;
		}

		List<TrkSegment> segments = new ArrayList<>();
		if (gradient) {
			if (hasMapRenderer) {
				segments.addAll(getCachedSegments(selectedGpxFile, scaleType, outlineScaleType, colorPalette));
			} else {
				segments.addAll(getCachedSegments(selectedGpxFile, scaleType, colorPalette, true));
			}
		} else if (coloringType.isTrackSolid() || coloringType.isRouteInfoAttribute()) {
			segments.addAll(selectedGpxFile.getPointsToDisplay());
		}

		List<TrkSegment> oldSegments = new ArrayList<>();
		Set<TrkSegment> renderedSegments = renderedSegmentsCache.get(gpxFilePath);
		if (renderedSegments != null) {
			// segments.contains for every rendered segment made each frame quadratic in the number of segments;
			// the drawn segments rarely change, so they go into a set only when some rendered segment is gone
			if (hasRenderedSegmentsNotIn(segments, renderedSegments)) {
				Set<TrkSegment> segmentsSet = new HashSet<>(segments);
				Iterator<TrkSegment> it = renderedSegments.iterator();
				while (it.hasNext()) {
					TrkSegment renderedSegment = it.next();
					if (!segmentsSet.contains(renderedSegment)) {
						if (renderedSegment.getRenderer() instanceof RenderableSegment renderableSegment) {
							oldSegments.add(renderedSegment);
						} else {
							resetSymbolProviders(renderedSegment);
						}
						it.remove();
					}
				}
			}
		} else {
			renderedSegments = new HashSet<>();
			renderedSegmentsCache.put(gpxFilePath, renderedSegments);
		}
		QuadRect correctedQuadRect = getCorrectedQuadRect(tileBox.getLatLonBounds());
		String actualGpxWidth = appearanceHelper.getTrackWidth(gpxFile, null, gpxItem, dirItem);
		String defaultGpxWidth = appearanceHelper.getTrackWidth(gpxFile, defaultWidthPref.get(), gpxItem, dirItem);
		for (int segmentIdx = 0; segmentIdx < segments.size(); segmentIdx++) {
			TrkSegment ts = segments.get(segmentIdx);
			String width = actualGpxWidth != null ? actualGpxWidth : ts.getWidth(defaultGpxWidth);
			cachedTrackWidth.putIfAbsent(width, null);
			int color = appearanceHelper.getTrackColor(gpxFile, ts.getColor(cachedColor), gpxItem, dirItem, selected);

			boolean newTsRenderer = false;
			if (ts.getRenderer() == null && !ts.getPoints().isEmpty()) {
				List<WptPt> points = ts.getPoints();
				RenderableSegment renderer = currentTrack ? new CurrentTrack(points) : new StandardTrack(points, 17.2);
				renderer.setBorderPaint(borderPaint);
				ts.setRenderer(renderer);
				GpxGeometryWay geometryWay = new GpxGeometryWay(wayContext);
				geometryWay.updateTrack3DStyle(track3DStyle);
				geometryWay.updateColoringType(coloringType);
				geometryWay.updateCustomWidth(paint.getStrokeWidth());

				if (!oldSegments.isEmpty() && oldSegments.get(0).getRenderer() instanceof CurrentTrack track) {
					GpxGeometryWay gpxGeometryWay = track.getGeometryWay();
					if (gpxGeometryWay != null) {
						log.debug("remove oldSegments");
						geometryWay.vectorLinesCollection = gpxGeometryWay.vectorLinesCollection;
						geometryWay.vectorLineArrowsProvider = gpxGeometryWay.vectorLineArrowsProvider;
						geometryWay.updateCustomWidth(gpxGeometryWay.getCustomWidth());
						geometryWay.updateDrawDirectionArrows(gpxGeometryWay.getDrawDirectionArrows());
						oldSegments.remove(0);
					}
				}
				geometryWay.baseOrder = baseOrder--;
				renderer.setGeometryWay(geometryWay);
				newTsRenderer = true;
			}
			boolean updated = updatePaints(color, width, selectedGpxFile.isRoutePoints(), currentTrack, settings, tileBox)
					|| mapActivityInvalidated || invalidated || newTsRenderer || !renderedSegments.contains(ts);
			if (ts.getRenderer() instanceof RenderableSegment renderableSegment) {
				updated |= renderableSegment.setTrackParams(color, width, coloringType, routeIndoAttribute, colorPalette);
				boolean lineStyleAvailable = selected && coloringType.isTrackSolid()
						&& !track3DStyle.getVisualizationType().is3dType();
				GpxLineStyleType lineStyleType = lineStyleAvailable
						? appearanceHelper.getLineStyleTypeForTrack(gpxFile, gpxItem, dirItem)
						: GpxLineStyleType.SOLID;
				boolean showArrows = appearanceHelper.isShowArrowsForTrack(gpxFile, gpxItem, dirItem, selected);
				updated |= renderableSegment.setDrawArrows(showArrows);
				updated |= renderableSegment.setLineStyleType(lineStyleType);
				if (hasMapRenderer || coloringType.isRouteInfoAttribute()) {
					if (coloringType.isRouteInfoAttribute()) {
						updated |= renderableSegment.setRoute(getCachedRouteSegments(cachedTrack, segmentIdx));
					}
					boolean boundsChanged = false;
					if (currentTrack) {
						boundsChanged = renderableSegment.updateBounds();
						updated |= boundsChanged;
					}
					updated |= renderableSegment.setTrack3DStyle(track3DStyle);
					if (updated || !hasMapRenderer) {
						float[] intervals = getLineStyleIntervals(lineStyleType, paint.getStrokeWidth(),
								OsmandDashPathEffect.getIntervals(paint.getPathEffect()));
						boolean recreateSegments = invalidated || boundsChanged;
						renderableSegment.drawGeometry(canvas, tileBox, correctedQuadRect, paint.getColor(),
								paint.getStrokeWidth(), intervals, showArrows, track3DStyle, recreateSegments);
						renderedSegments.add(ts);
					}
				} else {
					DashedPaths dashedPaths = renderableSegment.drawSegment(view.getZoom(),
							getLineStylePaint(paint, lineStyleType), canvas, tileBox);
					if (dashedPaths != null) {
						dashedPathsForArrows.put(renderableSegment, dashedPaths);
					}
				}
			}
		}
		for (TrkSegment oldSegment : oldSegments) {
			resetSymbolProviders(oldSegment);
		}
	}

	// the segments are distinct objects, so every rendered segment is among them exactly when the number of segments
	// found among the rendered ones equals the number of rendered ones; one pass of hash lookups, no allocation
	private static boolean hasRenderedSegmentsNotIn(@NonNull List<TrkSegment> segments,
	                                                @NonNull Set<TrkSegment> renderedSegments) {
		int found = 0;
		for (int i = 0; i < segments.size(); i++) {
			if (renderedSegments.contains(segments.get(i))) {
				found++;
			}
		}
		return found != renderedSegments.size();
	}

	@NonNull
	private List<TrkSegment> getCachedSegments(@NonNull SelectedGpxFile selectedGpxFile,
	                                           @Nullable GradientScaleType scaleType,
	                                           @Nullable GradientScaleType outlineScaleType,
	                                           @NonNull String palette) {
		CachedTrack cachedTrack = getCachedTrack(selectedGpxFile);
		return cachedTrack.getTrackSegments(scaleType, outlineScaleType, palette);
	}

	@NonNull
	private List<TrkSegment> getCachedSegments(@NonNull SelectedGpxFile selectedGpxFile,
	                                           @NonNull GradientScaleType scaleType,
	                                           @NonNull String palette, boolean simplify) {
		CachedTrack cachedTrack = getCachedTrack(selectedGpxFile);
		return simplify
				? cachedTrack.getSimplifiedTrackSegments(view.getZoom(), scaleType, palette)
				: cachedTrack.getTrackSegments(scaleType, null, palette);
	}

	private float getTrackWidth(String width, float defaultTrackWidth) {
		Float trackWidth = cachedTrackWidth.get(width);
		return trackWidth != null ? trackWidth : defaultTrackWidth;
	}

	/**
	 * Database items and normal selection state of a track, kept until the database items or the selection change:
	 * {@link GpxDbHelper#getItem} touches the file system, and every visible track is looked up several times a frame.
	 */
	@NonNull
	private TrackDbItems getTrackDbItems(@NonNull GpxFile gpxFile) {
		int version = gpxDbHelper.getItemsVersion();
		List<SelectedGpxFile> selection = selectedGpxHelper.getSelectedGPXFiles();
		if (version != trackDbItemsVersion || selection != trackDbItemsSelection) {
			trackDbItems.clear();
			trackDbItemsVersion = version;
			trackDbItemsSelection = selection;
		}
		String path = gpxFile.getPath();
		TrackDbItems items = trackDbItems.get(path);
		if (items == null) {
			KFile file = new KFile(path);
			KFile dir = file.getParentFile();
			GpxDataItem gpxItem = gpxDbHelper.getItem(file);
			GpxDirItem dirItem = dir != null ? gpxDbHelper.getGpxDirItem(dir) : null;
			items = new TrackDbItems(gpxItem, dirItem, GpxSelectionHelper.isGpxFileSelected(app, gpxFile));
			trackDbItems.put(path, items);
		}
		return items;
	}

	private record TrackDbItems(@Nullable GpxDataItem gpxItem, @Nullable GpxDirItem dirItem, boolean selected) {
	}

	private boolean isGpxFileSelected(@NonNull GpxFile gpxFile) {
		return customObjectsDelegate != null || getTrackDbItems(gpxFile).selected();
	}

	@NonNull
	private CachedTrack getCachedTrack(@NonNull SelectedGpxFile selectedGpxFile) {
		String path = selectedGpxFile.getGpxFile().getPath();
		CachedTrack cachedTrack = segmentsCache.get(path);
		if (cachedTrack == null) {
			cachedTrack = new CachedTrack(app, selectedGpxFile);
			segmentsCache.put(path, cachedTrack);
		}
		return cachedTrack;
	}

	@NonNull
	public List<RouteSegmentResult> getCachedRouteSegments(@NonNull CachedTrack cachedTrack, int nonEmptySegmentIdx) {
		List<RouteSegmentResult> routeSegments = cachedTrack.getCachedRouteSegments(nonEmptySegmentIdx);
		if (routeSegments == null) {
			loadRouteSegments(cachedTrack, nonEmptySegmentIdx);
		}
		return routeSegments != null ? routeSegments : Collections.emptyList();
	}

	private void loadRouteSegments(@NonNull CachedTrack cachedTrack, int nonEmptySegmentIdx) {
		CachedTrackParams trackParams = cachedTrack.getCachedTrackParams();
		GpxFile gpxFile = cachedTrack.getSelectedGpxFile().getGpxFileToDisplay();

		boolean parsingGpxRoute = isParsingGpxRoute(gpxFile);
		boolean paramsChanged = cachedTrackParamsChanged(gpxFile, trackParams);
		if (paramsChanged) {
			cancelGpxRouteParsing(gpxFile);
		}
		if (paramsChanged || !parsingGpxRoute) {
			ParseGpxRouteListener listener = (routeSegments, success) -> {
				if (success) {
					cachedTrack.setCachedRouteSegments(routeSegments, nonEmptySegmentIdx);
				}
				parseGpxRouteTasks.remove(gpxFile.getPath());
			};
			ParseGpxRouteTask task = new ParseGpxRouteTask(gpxFile, trackParams, nonEmptySegmentIdx, listener);
			parseGpxRouteTasks.put(gpxFile.getPath(), task);
			OsmAndTaskManager.executeTask(task, parseGpxRouteSingleThreadExecutor);
		}
	}

	private boolean cachedTrackParamsChanged(@NonNull GpxFile gpxFile, @NonNull CachedTrackParams params) {
		ParseGpxRouteTask task = parseGpxRouteTasks.get(gpxFile.getPath());
		if (task != null) {
			return !Algorithms.objectEquals(params, task.getCachedTrackParams());
		}
		return false;
	}

	public boolean isParsingGpxRoute(@NonNull GpxFile gpxFile) {
		return parseGpxRouteTasks.containsKey(gpxFile.getPath());
	}

	public void cancelGpxRouteParsing(@NonNull GpxFile gpxFile) {
		ParseGpxRouteTask task = parseGpxRouteTasks.get(gpxFile.getPath());
		if (task != null && task.getStatus() == AsyncTask.Status.RUNNING) {
			task.cancel(false);
		}
	}

	private boolean isPointVisited(WptPt o) {
		boolean visit = false;
		String visited = o.getExtensionsToRead().get("VISITED_KEY");
		if (visited != null && !visited.equals("0")) {
			visit = true;
		}
		return visit;
	}

	private List<WptPt> getSelectedFilePoints(@NonNull SelectedGpxFile g) {
		return g.getGpxFile().getPointsList();
	}

	private int getSelectedFilePointsSize(@NonNull SelectedGpxFile g) {
		return g.getGpxFile().getPointsSize();
	}

	private boolean isPointHidden(SelectedGpxFile selectedGpxFile, WptPt point) {
		return selectedGpxFile.isGroupHidden(point.getCategory());
	}

	public void collectWptFromPoint(@NonNull MapSelectionResult result) {
		PointF point = result.getPoint();
		RotatedTileBox tb = result.getTileBox();
		MapRendererView mapRenderer = getMapRenderer();
		float radius = getScaledTouchRadius(app, tb.getDefaultRadiusPoi()) * TOUCH_RADIUS_MULTIPLIER;
		List<PointI> touchPolygon31 = null;
		if (mapRenderer != null) {
			touchPolygon31 = NativeUtilities.getPolygon31FromPixelAndRadius(mapRenderer, point, radius);
			if (touchPolygon31 == null) {
				return;
			}
		}

		List<SelectedGpxFile> visibleGpxFiles = new ArrayList<>(selectedGpxHelper.getSelectedGPXFiles());
		for (SelectedGpxFile g : visibleGpxFiles) {
			List<WptPt> pts = getSelectedFilePoints(g);
			for (WptPt waypoint : pts) {
				if (isPointHidden(g, waypoint)) {
					continue;
				}

				boolean add = mapRenderer != null
						? NativeUtilities.isPointInsidePolygon(waypoint.getLat(), waypoint.getLon(), touchPolygon31)
						: tb.isLatLonNearPixel(waypoint.getLat(), waypoint.getLon(), point.x, point.y, radius);
				if (add) {
					result.collect(waypoint, this);
				}
			}
		}
	}

	public void collectTracksFromPoint(@NonNull MapSelectionResult result, boolean showTrackPointMenu) {
		List<SelectedGpxFile> selectedGpxFiles = new ArrayList<>(selectedGpxHelper.getSelectedGPXFiles());
		if (selectedGpxFiles.isEmpty()) {
			return;
		}
		PointF point = result.getPoint();
		RotatedTileBox tb = result.getTileBox();
		MapRendererView mapRenderer = getMapRenderer();
		int radius = getScaledTouchRadius(app, tb.getDefaultRadiusPoi());
		List<PointI> touchPolygon31 = null;
		if (mapRenderer != null) {
			touchPolygon31 = NativeUtilities.getPolygon31FromPixelAndRadius(mapRenderer, point, radius);
			if (touchPolygon31 == null) {
				return;
			}
		}

		LatLon latLonFromPixel = null;

		for (SelectedGpxFile selectedGpxFile : selectedGpxFiles) {
			if (!isGpxFileVisible(selectedGpxFile, tb)) {
				continue;
			}

			Pair<WptPt, WptPt> line = null;
			for (TrkSegment segment : selectedGpxFile.getPointsToDisplay()) {
				line = mapRenderer != null
						? GpxUtils.findLineInPolygon31(touchPolygon31, segment.getPoints())
						: GpxUtils.findLineNearPoint(tb, segment.getPoints(), radius, (int) point.x, (int) point.y);
				if (line != null) {
					break;
				}
			}
			if (line != null) {
				if (latLonFromPixel == null) {
					latLonFromPixel = NativeUtilities.getLatLonFromElevatedPixel(mapRenderer, tb, point.x, point.y);
				}
				result.collect(GpxUtils.createSelectedGpxPoint(selectedGpxFile, line.first, line.second, latLonFromPixel,
						showTrackPointMenu), this);
			}
		}
	}

	@Override
	public PointDescription getObjectName(Object o) {
		if (o instanceof WptPt) {
			return new PointDescription(PointDescription.POINT_TYPE_WPT, ((WptPt) o).getName());
		} else if (o instanceof SelectedGpxPoint) {
			SelectedGpxFile selectedGpxFile = ((SelectedGpxPoint) o).getSelectedGpxFile();
			GpxFile gpxFile = selectedGpxFile.getGpxFile();

			String name;
			if (selectedGpxFile.isShowCurrentTrack()) {
				name = getContext().getString(R.string.shared_string_currently_recording_track);
			} else if (!Algorithms.isEmpty(gpxFile.getArticleTitle())) {
				name = gpxFile.getArticleTitle();
			} else {
				name = GpxHelper.INSTANCE.getGpxTitle(Algorithms.getFileWithoutDirs(gpxFile.getPath()));
			}
			return new PointDescription(PointDescription.POINT_TYPE_GPX, name);
		}
		return null;
	}

	@Override
	public int getOrder(Object o) {
		return o instanceof SelectedGpxPoint ? GPX_TRACK_ORDER : 0;
	}

	@Override
	public void setSelectedObject(Object o) {
	}

	@Override
	public void clearSelectedObject() {
	}

	private void removeCachedUnselectedTracks(List<SelectedGpxFile> selectedGpxFiles) {
		Set<String> selectedTracksPaths = new HashSet<>();
		for (SelectedGpxFile gpx : selectedGpxFiles) {
			selectedTracksPaths.add(gpx.getGpxFile().getPath());
		}
		List<SelectedGpxFile> unselectedGpxFiles = new ArrayList<>();
		for (SelectedGpxFile gpx : visibleGPXFilesMap.keySet()) {
			if (!selectedTracksPaths.contains(gpx.getGpxFile().getPath())) {
				unselectedGpxFiles.add(gpx);
			}
		}
		for (SelectedGpxFile gpx : unselectedGpxFiles) {
			resetSymbolProviders(gpx.getPointsToDisplay());
		}
		Set<String> cachedTracksPaths = segmentsCache.keySet();
		for (Iterator<String> iterator = cachedTracksPaths.iterator(); iterator.hasNext(); ) {
			String cachedTrackPath = iterator.next();
			boolean trackHidden = !selectedTracksPaths.contains(cachedTrackPath);
			if (trackHidden) {
				if (hasMapRenderer()) {
					CachedTrack cachedTrack = segmentsCache.get(cachedTrackPath);
					if (cachedTrack != null) {
						resetSymbolProviders(cachedTrack.getAllNonSimplifiedCachedTrackSegments());
					}
				}
				iterator.remove();
			}
		}
	}

	private void resetSymbolProviders(@NonNull TrkSegment segment) {
		if (segment.getRenderer() instanceof RenderableSegment renderableSegment) {
			GpxGeometryWay geometryWay = renderableSegment.getGeometryWay();
			if (geometryWay != null && geometryWay.hasMapRenderer()) {
				geometryWay.resetSymbolProviders();
			}
		}
	}

	private void resetSymbolProviders(@NonNull List<TrkSegment> segments) {
		for (TrkSegment segment : segments) {
			resetSymbolProviders(segment);
		}
	}

	private boolean isGpxFileVisible(@NonNull SelectedGpxFile selectedGpxFile, @NonNull RotatedTileBox tileBox) {
		MapRendererView mapRenderer = getMapRenderer();
		return mapRenderer != null ? mapRenderer.isAreaVisible(selectedGpxFile.getAreaToDisplay()) :
				QuadRect.trivialOverlap(tileBox.getLatLonBounds(), selectedGpxFile.getBoundsToDisplay());
	}

	@Override
	public boolean disableSingleTap() {
		return isInTrackAppearanceMode();
	}

	@Override
	public boolean disableLongPressOnMap(PointF point, RotatedTileBox tileBox) {
		if (isInTrackAppearanceMode()) {
			return true;
		}
		if (tileBox.getZoom() >= START_ZOOM) {
			MapSelectionResult result = new MapSelectionResult(app, tileBox, point);
			collectTracksFromPoint(result, false);
			return !result.isEmpty();
		}
		return false;
	}

	@Override
	public void collectObjectsFromPoint(@NonNull MapSelectionResult result, @NonNull MapSelectionRules rules) {
		if (result.getTileBox().getZoom() >= START_ZOOM) {
			collectWptFromPoint(result);

			if (!rules.isOnlyTouchableObjects() && !rules.isOnlyPoints()) {
				collectTracksFromPoint(result, false);
			}
		}
	}

	@Override
	public LatLon getObjectLocation(Object o) {
		if (o instanceof WptPt) {
			return new LatLon(((WptPt) o).getLat(), ((WptPt) o).getLon());
		} else if (o instanceof SelectedGpxPoint) {
			WptPt point = ((SelectedGpxPoint) o).getSelectedPoint();
			return new LatLon(point.getLat(), point.getLon());
		}
		return null;
	}

	@Override
	public boolean drawInScreenPixels() {
		return false;
	}

	@Override
	public boolean onLongPressEvent(@NonNull PointF point, @NonNull RotatedTileBox tileBox) {
		if (tileBox.getZoom() >= START_ZOOM) {
			MapSelectionResult result = new MapSelectionResult(app, tileBox, point);
			collectTracksFromPoint(result, true);

			List<SelectedMapObject> objects = result.getAllObjects();
			if (!Algorithms.isEmpty(objects)) {
				LatLon latLon = NativeUtilities.getLatLonFromElevatedPixel(getMapRenderer(), tileBox, point);
				if (objects.size() == 1) {
					SelectedGpxPoint gpxPoint = (SelectedGpxPoint) objects.get(0).object();
					contextMenuLayer.showContextMenu(latLon, getObjectName(gpxPoint), gpxPoint, null);
				} else if (objects.size() > 1) {
					contextMenuLayer.showContextMenuForSelectedObjects(latLon, objects);
				}
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean showMenuAction(@Nullable Object object) {
		MapActivity mapActivity = view.getMapActivity();
		if (mapActivity != null) {
			if (object instanceof SelectedGpxPoint gpxPoint) {
				if (gpxPoint.shouldShowTrackPointMenu()) {
					WptPt wptPt = gpxPoint.getSelectedPoint();
					LatLon latLon = new LatLon(wptPt.getLat(), wptPt.getLon());
					contextMenuLayer.showContextMenu(latLon, getObjectName(gpxPoint), gpxPoint, null);
				} else {
					SelectedGpxFile selectedGpxFile = gpxPoint.getSelectedGpxFile();
					TrackMenuFragment.showInstance(mapActivity, selectedGpxFile, gpxPoint);
				}
				return true;
			}
		}
		return false;
	}

	@Override
	public LatLon getTextLocation(WptPt o) {
		return new LatLon(o.getLat(), o.getLon());
	}

	@Override
	public int getTextShift(WptPt o, RotatedTileBox rb) {
		return (int) (16 * rb.getDensity() * getTextScale());
	}

	@Override
	public String getText(WptPt o) {
		return o.getName();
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
		return o instanceof WptPt;
	}

	@Override
	public Object getMoveableObjectIcon(@NonNull Object o) {
		if (o instanceof WptPt wptPt) {
			SelectedGpxFile gpxFile = pointFileMap.get(wptPt);
			if (gpxFile != null) {
				MapMarker mapMarker = mapMarkersHelper.getMapMarker(wptPt);
				int fileColor = getFileColor(gpxFile);
				int pointColor = getPointColor(wptPt, fileColor);
				return createWaypointIcon(pointColor, wptPt, mapMarker);
			}
		}
		return null;
	}

	@Override
	public void applyNewObjectPosition(@NonNull Object o, @NonNull LatLon latLon,
	                                   @Nullable ApplyMovedObjectCallback callback) {
		if (o instanceof WptPt wptPt) {
			SelectedGpxFile selectedGpxFile = pointFileMap.get(wptPt);
			if (selectedGpxFile != null) {
				GpxFile gpxFile = selectedGpxFile.getGpxFile();
				if (gpxFile.isShowCurrentTrack()) {
					app.getSavingTrackHelper().updatePointData(wptPt, latLon.getLatitude(), latLon.getLongitude(),
							wptPt.getDesc(), wptPt.getName(), wptPt.getCategory(), wptPt.getColor(),
							wptPt.getIconName(), wptPt.getBackgroundType());

					if (callback != null) {
						callback.onApplyMovedObject(true, wptPt);
					}
				} else {
					WptPt newPoint = new WptPt(latLon.getLatitude(), latLon.getLongitude(), wptPt.getDesc(),
							wptPt.getName(), wptPt.getCategory(), Algorithms.colorToString(wptPt.getColor()),
							wptPt.getIconName(), wptPt.getBackgroundType());

					gpxFile.updateWptPt(wptPt, newPoint, true);
					SaveGpxHelper.saveGpx(new File(gpxFile.getPath()), gpxFile, errorMessage -> {
						if (callback != null) {
							callback.onApplyMovedObject(errorMessage == null, wptPt);
						}
					});
				}
				syncGpx(gpxFile);
			}
		} else if (callback != null) {
			callback.onApplyMovedObject(false, o);
		}
	}

	@Override
	protected void cleanupResources() {
		super.cleanupResources();
		clearSelectedFilesSegments();
		clearXAxisPoints();
		clearPoints();
		clearSelectedFilesSplits();
	}

	private void cleanupOldRenderedSegments(@NonNull List<SelectedGpxFile> selectedGPXFiles) {
		if (!Algorithms.isEmpty(renderedSegmentsCache)) {
			Set<String> selectedPaths = new HashSet<>();
			for (SelectedGpxFile selectedGpxFile : selectedGPXFiles) {
				selectedPaths.add(selectedGpxFile.getGpxFile().getPath());
			}
			List<String> pathsToRemove = new ArrayList<>();
			for (String path : renderedSegmentsCache.keySet()) {
				if (!selectedPaths.contains(path)) {
					pathsToRemove.add(path);
				}
			}
			for (String path : pathsToRemove) {
				removeSelectedFilesSegments(path);
			}
		}
	}

	@Override
	public void fileRenamed(@NonNull File src, @NonNull File dest) {
		String oldPath = src.getAbsolutePath();
		String newPath = dest.getAbsolutePath();

		Set<TrkSegment> segments = renderedSegmentsCache.remove(oldPath);
		if (segments != null) {
			renderedSegmentsCache.put(newPath, segments);
		}
		CachedTrack cachedTrack = segmentsCache.remove(oldPath);
		if (cachedTrack != null) {
			segmentsCache.put(newPath, cachedTrack);
		}
	}

	private void removeSelectedFilesSegments(@NonNull String path) {
		Set<TrkSegment> renderedSegments = renderedSegmentsCache.remove(path);
		if (renderedSegments != null) {
			for (TrkSegment renderedSegment : renderedSegments) {
				resetSymbolProviders(renderedSegment);
			}
			renderedSegments.clear();
		}
		segmentsCache.remove(path);
	}

	private void clearSelectedFilesSegments() {
		segmentsCache.clear();
		if (hasMapRenderer()) {
			for (Set<TrkSegment> segments : renderedSegmentsCache.values()) {
				for (TrkSegment segment : segments) {
					resetSymbolProviders(segment);
				}
			}
		}
	}

	private void syncGpx(GpxFile gpxFile) {
		MapMarkersGroup group = app.getMapMarkersHelper().getMarkersGroup(gpxFile);
		if (group != null) {
			mapMarkersHelper.runSynchronization(group);
		}
	}

	public void setCustomMapObjects(List<SelectedGpxFile> gpxFiles) {
		if (customObjectsDelegate != null) {
			customObjectsDelegate.setCustomMapObjects(gpxFiles);
			getApplication().getOsmandMap().refreshMap();
		}
	}

	@Nullable
	private float[] getLineStyleIntervals(@NonNull GpxLineStyleType lineStyleType, float strokeWidth,
	                                      @Nullable float[] defaultIntervals) {
		float interval = Math.max(strokeWidth, 1f);
		return switch (lineStyleType) {
			case SOLID -> defaultIntervals;
			case DASHED -> new float[] {interval * 0.75f, interval * 1.75f};
			case DOTTED -> new float[] {0.1f, interval};
		};
	}

	@NonNull
	private Paint getLineStylePaint(@NonNull Paint source, @NonNull GpxLineStyleType lineStyleType) {
		float[] intervals = getLineStyleIntervals(lineStyleType, source.getStrokeWidth(), null);
		if (intervals == null) {
			return source;
		}
		Paint paint = new Paint(source);
		paint.setPathEffect(new OsmandDashPathEffect(intervals, 0));
		return paint;
	}
}
