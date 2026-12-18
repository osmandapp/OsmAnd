package net.osmand.plus.track;

import static net.osmand.ColorPalette.LIGHT_GREY;
import static net.osmand.plus.routing.ColoringStyleAlgorithms.isAvailableForDrawingTrack;

import android.util.Pair;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.shared.ColorPalette;
import net.osmand.shared.gpx.ColoringPurpose;
import net.osmand.shared.gpx.GpxFile;
import net.osmand.shared.gpx.GpxTrackAnalysis;
import net.osmand.shared.gpx.primitives.TrkSegment;
import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.card.color.ColoringStyle;
import net.osmand.shared.palette.data.PaletteSortMode;
import net.osmand.shared.palette.domain.PaletteItem;
import net.osmand.shared.palette.domain.category.GradientPaletteCategory;
import net.osmand.shared.routing.ColoringType;
import net.osmand.plus.track.helpers.SelectedGpxFile;
import net.osmand.render.RenderingRulesStorage;
import net.osmand.shared.gpx.GradientScaleType;
import net.osmand.shared.routing.RouteColorize;
import net.osmand.shared.routing.RouteColorize.ColorizationType;
import net.osmand.shared.routing.RouteColorize.RouteColorizationPoint;
import net.osmand.router.RouteSegmentResult;
import net.osmand.router.RouteStatisticsHelper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class CachedTrack {

	private final OsmandApplication app;

	private final SelectedGpxFile selectedGpxFile;

	private final Map<Integer, List<RouteSegmentResult>> routeCache = new ConcurrentHashMap<>();
	private final Map<String, List<TrkSegment>> simplifiedSegmentsCache = new HashMap<>();
	private final Map<String, List<TrkSegment>> nonSimplifiedSegmentsCache = new HashMap<>();
	private final Set<String> usedPaletteNames = new HashSet<>();
	private final boolean currentTrack;

	private CachedTrackParams params;
	private Set<String> availableColoringTypes;
	private boolean forceUpdate;
	private float profileSpeed;

	public CachedTrack(@NonNull OsmandApplication app, @NonNull SelectedGpxFile selectedGpxFile) {
		this.app = app;
		this.selectedGpxFile = selectedGpxFile;
		this.currentTrack = selectedGpxFile.isShowCurrentTrack();
		this.params = new CachedTrackParams(selectedGpxFile.getGpxFileToDisplay().getModifiedTime(),
				selectedGpxFile.hasFilters(), selectedGpxFile.isJoinSegments(), selectedGpxFile.getPointsToDisplayCount());
	}

	@NonNull
	public SelectedGpxFile getSelectedGpxFile() {
		return selectedGpxFile;
	}

	@NonNull
	public CachedTrackParams getCachedTrackParams() {
		return params;
	}

	@Nullable
	public List<RouteSegmentResult> getCachedRouteSegments(int nonEmptySegmentIdx) {
		clearOutdatedCache();
		return routeCache.get(nonEmptySegmentIdx);
	}

	public void setCachedRouteSegments(@NonNull List<RouteSegmentResult> routeSegments, int nonEmptySegmentIdx) {
		routeCache.put(nonEmptySegmentIdx, routeSegments);
	}

	public void onPaletteUpdated(@NonNull String paletteName) {
		if (usedPaletteNames.contains(paletteName)) {
			forceUpdate = true;
		}
	}

	@NonNull
	public List<TrkSegment> getAllNonSimplifiedCachedTrackSegments() {
		List<TrkSegment> result = new ArrayList<>();
		for (List<TrkSegment> segments : nonSimplifiedSegmentsCache.values()) {
			result.addAll(segments);
		}
		return result;
	}

	@NonNull
	public List<TrkSegment> getTrackSegments(@Nullable GradientScaleType scaleType,
	                                         @Nullable GradientScaleType outlineScaleType,
	                                         @NonNull String paletteName,
	                                         @Nullable String pointTag) {
		if (selectedGpxFile.isFiltering()) {
			return Collections.emptyList();
		}
		boolean cleared = clearOutdatedCache() | clearOutdatedColors();
		String trackId = scaleType + "_" + paletteName + "_" + outlineScaleType + "_" + pointTag;
		List<TrkSegment> segments = nonSimplifiedSegmentsCache.get(trackId);

		if (shouldUpdateSegments(segments, cleared)) {
			GpxTrackAnalysis analysis = null;
			if (scaleType != null || outlineScaleType != null) {
				analysis = currentTrack ? selectedGpxFile.getTrackAnalysisToDisplay(app)
						: selectedGpxFile.getAvailableFullTrackAnalysisToDisplay(app);
				if (analysis == null) {
					selectedGpxFile.requestFullTrackAnalysisToDisplay(app);
					return selectedGpxFile.getPointsToDisplay();
				}
			}
			RouteColorize colorization = scaleType != null
					? createGpxColorization(scaleType, paletteName, analysis, pointTag) : null;
			RouteColorize outlineColorization = outlineScaleType != null
					? createGpxColorization(outlineScaleType, paletteName, analysis, null) : null;

			Pair<GradientScaleType, List<RouteColorizationPoint>> lineColors = null;
			Pair<GradientScaleType, List<RouteColorizationPoint>> outlineColors = null;
			if (colorization != null) {
				lineColors = new Pair<>(scaleType, colorization.getResult());
			}
			if (outlineColorization != null) {
				outlineColors = new Pair<>(outlineScaleType, outlineColorization.getResult());
			}
			segments = buildAndUpdateSegments(segments, lineColors, outlineColors);
			nonSimplifiedSegmentsCache.put(trackId, segments);
			usedPaletteNames.add(paletteName);
		}

		return segments;
	}

	@NonNull
	public List<TrkSegment> getSimplifiedTrackSegments(int zoom,
	                                                   @NonNull GradientScaleType scaleType,
	                                                   @NonNull String paletteName,
	                                                   @Nullable String pointTag) {
		if (selectedGpxFile.isFiltering()) {
			return Collections.emptyList();
		}
		boolean cleared = clearOutdatedCache() | clearOutdatedColors();
		String trackId = zoom + "_" + scaleType + "_" + paletteName + "_" + pointTag;
		List<TrkSegment> segments = simplifiedSegmentsCache.get(trackId);

		if (shouldUpdateSegments(segments, cleared)) {
			GpxTrackAnalysis analysis = currentTrack ? selectedGpxFile.getTrackAnalysisToDisplay(app)
					: selectedGpxFile.getAvailableFullTrackAnalysisToDisplay(app);
			if (analysis == null) {
				selectedGpxFile.requestFullTrackAnalysisToDisplay(app);
				return selectedGpxFile.getPointsToDisplay();
			}
			RouteColorize colorization = createGpxColorization(scaleType, paletteName, analysis, pointTag);
			List<RouteColorizationPoint> colorsOfPoints = colorization.getSimplifiedResult(zoom);
			segments = buildAndUpdateSegments(segments, Pair.create(scaleType, colorsOfPoints), null);
			simplifiedSegmentsCache.put(trackId, segments);
			usedPaletteNames.add(paletteName);
		}

		return segments;
	}

	private boolean shouldUpdateSegments(@Nullable List<TrkSegment> segments, boolean changed) {
		return segments == null || (changed && currentTrack);
	}

	@NonNull
	private List<TrkSegment> buildAndUpdateSegments(@Nullable List<TrkSegment> oldSegments,
			@Nullable Pair<GradientScaleType, List<RouteColorizationPoint>> lineColors,
			@Nullable Pair<GradientScaleType, List<RouteColorizationPoint>> outlineColors) {
		List<TrkSegment> newSegments = createColoredSegments(lineColors, outlineColors);
		if (currentTrack && oldSegments != null && oldSegments.size() == newSegments.size()) {
			for (int i = 0; i < oldSegments.size(); i++) {
				oldSegments.get(i).getPoints().clear();
				oldSegments.get(i).getPoints().addAll(newSegments.get(i).getPoints());
			}
			return oldSegments;
		}
		return newSegments;
	}

	private boolean clearOutdatedCache() {
		GpxFile gpxFile = selectedGpxFile.getGpxFileToDisplay();
		boolean useFilteredGpx = selectedGpxFile.hasFilters();
		boolean useJoinSegments = selectedGpxFile.isJoinSegments();
		long pointsCount = selectedGpxFile.getPointsToDisplayCount();

		if (useFilteredGpx != params.useFilteredGpx() || useJoinSegments != params.useJoinSegments()
				|| gpxFile.getModifiedTime() != params.modifiedTime() || pointsCount != params.pointsCount()
				|| forceUpdate) {
			forceUpdate = false;
			boolean keepSegmentsCache = currentTrack && pointsCount >= params.pointsCount();
			params = new CachedTrackParams(gpxFile.getModifiedTime(), useFilteredGpx, useJoinSegments, pointsCount);

			clearCaches(keepSegmentsCache);

			return true;
		}
		return false;
	}

	/**
	 * The speed scale reaches the profile default speed: rebuild the colours when it changes
	 * (Travel speed settings, another profile), as the legend shows the new scale at once.
	 */
	private boolean clearOutdatedColors() {
		float speed = app.getSettings().DEFAULT_SPEED.get();
		if (speed != profileSpeed) {
			profileSpeed = speed;
			nonSimplifiedSegmentsCache.clear();
			simplifiedSegmentsCache.clear();
			return true;
		}
		return false;
	}

	@NonNull
	private RouteColorize createGpxColorization(@NonNull GradientScaleType scaleType,
	                                           @NonNull String gradientPalette,
	                                           @NonNull GpxTrackAnalysis trackAnalysis,
	                                           @Nullable String pointTag) {
		GpxFile gpxFile = selectedGpxFile.getGpxFileToDisplay();
		ColorizationType colorizationType = scaleType.toColorizationType();
		GradientPaletteCategory category = scaleType.toPaletteCategory();

		boolean fixedValues = false;
		ColorPalette colorPalette = null;

		// a point value is colored by a palette of its own (named by its attribute), else split into groups
		PaletteItem item = pointTag != null
				? GradientPaletteCategory.Companion.pointValuePalette(app.getPaletteRepository().getPaletteItems(category.getId(), PaletteSortMode.ORIGINAL_ORDER), pointTag, gradientPalette)
				: app.getPaletteRepository().findPaletteItem(category.getId(), gradientPalette);
		if (item instanceof PaletteItem.Gradient gradient) {
			fixedValues = gradient.isFixed();
			colorPalette = gradient.getColorPalette();
		}

		return new RouteColorize(gpxFile, trackAnalysis, colorizationType, pointTag, colorPalette, profileSpeed, fixedValues);
	}

	@NonNull
	private List<TrkSegment> createColoredSegments(@Nullable Pair<GradientScaleType, List<RouteColorizationPoint>> lineColors,
	                                               @Nullable Pair<GradientScaleType, List<RouteColorizationPoint>> outlineColors) {
		GpxFile gpxFile = selectedGpxFile.getGpxFileToDisplay();
		boolean joinSegments = selectedGpxFile.isJoinSegments();
		ColorizationType colorizationType = lineColors != null ? lineColors.first.toColorizationType() : null;
		ColorizationType outlineColorizationType = outlineColors != null ? outlineColors.first.toColorizationType() : null;

		List<TrkSegment> simplifiedSegments = new ArrayList<>();
		int id = 0;
		int colorPointIdx = 0;
		int size = Math.max(lineColors != null ? lineColors.second.size() : 0, outlineColors != null ? outlineColors.second.size() : 0);

		List<TrkSegment> segments = gpxFile.getNonEmptyTrkSegments(false);
		for (int i = 0; i < segments.size(); i++) {
			TrkSegment segment = segments.get(i);

			// Such segments are not processed by colorization
			if (segment.getPoints().size() < 2) {
				continue;
			}

			TrkSegment simplifiedSegment = new TrkSegment();
			simplifiedSegments.add(simplifiedSegment);
			for (WptPt pt : segment.getPoints()) {
				if (colorPointIdx >= size) {
					return simplifiedSegments;
				}
				RouteColorizationPoint point = lineColors != null && lineColors.second.size() > colorPointIdx ? lineColors.second.get(colorPointIdx) : null;
				RouteColorizationPoint outlinePoint = outlineColors != null && outlineColors.second.size() > colorPointIdx ? outlineColors.second.get(colorPointIdx) : null;
				if (point != null && point.getId() == id || outlinePoint != null && outlinePoint.getId() == id) {
					simplifiedSegment.getPoints().add(pt);

					if (point != null && colorizationType != null) {
						pt.setColor(colorizationType, point.getPrimaryColor());
					}
					if (outlinePoint != null && outlineColorizationType != null) {
						pt.setColor(outlineColorizationType, outlinePoint.getPrimaryColor());
					}
					colorPointIdx++;
				}
				id++;
			}
			if (joinSegments) {
				if (i + 1 < segments.size()) {
					simplifiedSegments.add(createStraightSegment(colorizationType, outlineColorizationType, segments, i));
				}
			}
		}
		return simplifiedSegments;
	}

	@NonNull
	private TrkSegment createStraightSegment(@Nullable ColorizationType colorizationType,
	                                         @Nullable ColorizationType outlineColorizationType,
	                                         @NonNull List<TrkSegment> segments, int segIdx) {
		TrkSegment straightSegment = new TrkSegment();
		WptPt currentSegmentLastPoint = segments.get(segIdx).getPoints().get(segments.get(segIdx).getPoints().size() - 1);
		WptPt nextSegmentFirstPoint = segments.get(segIdx + 1).getPoints().get(0);
		WptPt firstPoint = new WptPt(currentSegmentLastPoint);
		WptPt lastPoint = new WptPt(nextSegmentFirstPoint);

		if (colorizationType != null) {
			firstPoint.setColor(colorizationType, ColorPalette.Companion.getLIGHT_GREY());
			lastPoint.setColor(colorizationType, ColorPalette.Companion.getLIGHT_GREY());
		}
		if (outlineColorizationType != null) {
			firstPoint.setColor(outlineColorizationType, LIGHT_GREY);
			lastPoint.setColor(outlineColorizationType, LIGHT_GREY);
			firstPoint.setColor(outlineColorizationType, LIGHT_GREY);
			lastPoint.setColor(outlineColorizationType, LIGHT_GREY);
		}
		straightSegment.getPoints().add(firstPoint);
		straightSegment.getPoints().add(lastPoint);
		return straightSegment;
	}

	public boolean isColoringTypeAvailable(@NonNull ColoringType coloringType, @Nullable String routeInfoAttribute) {
		if (coloringType.isPointValue()) {
			return isAvailableForDrawingTrack(app, new ColoringStyle(coloringType, routeInfoAttribute), selectedGpxFile);
		}
		if (params.modifiedTime() != selectedGpxFile.getGpxFileToDisplay().getModifiedTime() || availableColoringTypes == null) {
			availableColoringTypes = listAvailableColoringTypes();
		}
		return availableColoringTypes.contains(coloringType.getName(routeInfoAttribute));
	}

	@NonNull
	private Set<String> listAvailableColoringTypes() {
		Set<String> availableColoringTypes = new HashSet<>();
		availableColoringTypes.addAll(listAvailableStaticColoringTypes());
		availableColoringTypes.addAll(listAvailableRouteInfoAttributes());
		return availableColoringTypes;
	}

	@NonNull
	private Set<String> listAvailableStaticColoringTypes() {
		Set<String> availableStaticTypes = new HashSet<>();
		for (ColoringType coloringType : ColoringType.Companion.valuesOf(ColoringPurpose.TRACK)) {
			if (!coloringType.hasAttribute()
					&& isAvailableForDrawingTrack(app, new ColoringStyle(coloringType), selectedGpxFile)) {
				availableStaticTypes.add(coloringType.getName(null));
			}
		}
		return availableStaticTypes;
	}

	@NonNull
	private Set<String> listAvailableRouteInfoAttributes() {
		Set<String> availableRouteInfoAttributes = new HashSet<>();
		RenderingRulesStorage currentRenderer = app.getRendererRegistry().getCurrentSelectedRenderer();
		RenderingRulesStorage defaultRenderer = app.getRendererRegistry().defaultRender();
		List<String> rendererRouteInfoAttribute =
				RouteStatisticsHelper.getRouteStatisticAttrsNames(currentRenderer, defaultRenderer, true);

		for (String routeInfoAttribute : rendererRouteInfoAttribute) {
			ColoringStyle coloringStyle = new ColoringStyle(ColoringType.ALTITUDE, routeInfoAttribute);
			if (isAvailableForDrawingTrack(app, coloringStyle, selectedGpxFile)) {
				availableRouteInfoAttributes.add(routeInfoAttribute);
			}
		}

		return availableRouteInfoAttributes;
	}

	private void clearCaches(boolean keepSegmentsCache) {
		if (!keepSegmentsCache) {
			nonSimplifiedSegmentsCache.clear();
			simplifiedSegmentsCache.clear();
		}
		usedPaletteNames.clear();
		routeCache.clear();
	}
}
