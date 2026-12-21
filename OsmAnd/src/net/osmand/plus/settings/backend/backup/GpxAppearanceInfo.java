package net.osmand.plus.settings.backend.backup;

import static net.osmand.plus.plugins.srtm.SRTMPlugin.MIN_VERTICAL_EXAGGERATION;
import static net.osmand.shared.gpx.GpxParameter.*;
import static net.osmand.shared.gpx.GpxUtilities.COLORING_TYPE_EXTENSION;
import static net.osmand.shared.gpx.GpxUtilities.COLOR_NAME_EXTENSION;
import static net.osmand.shared.gpx.GpxUtilities.COLOR_PALETTE_EXTENSION;
import static net.osmand.shared.gpx.GpxUtilities.ELEVATION_METERS_EXTENSION;
import static net.osmand.shared.gpx.GpxUtilities.GRADIENT_SCALE_TYPE_EXTENSION;
import static net.osmand.shared.gpx.GpxUtilities.IS_JOIN_SEGMENTS_EXTENSION;
import static net.osmand.shared.gpx.GpxUtilities.LINE_3D_VISUALIZATION_BY_TYPE_EXTENSION;
import static net.osmand.shared.gpx.GpxUtilities.LINE_3D_VISUALIZATION_POSITION_TYPE_EXTENSION;
import static net.osmand.shared.gpx.GpxUtilities.LINE_3D_VISUALIZATION_WALL_COLOR_TYPE_EXTENSION;
import static net.osmand.shared.gpx.GpxUtilities.LINE_STYLE_EXTENSION;
import static net.osmand.shared.gpx.GpxUtilities.LINE_WIDTH_EXTENSION;
import static net.osmand.shared.gpx.GpxUtilities.SHOW_ARROWS_EXTENSION;
import static net.osmand.shared.gpx.GpxUtilities.SHOW_START_FINISH_EXTENSION;
import static net.osmand.shared.gpx.GpxUtilities.SPLIT_INTERVAL_EXTENSION;
import static net.osmand.shared.gpx.GpxUtilities.SPLIT_TYPE_EXTENSION;
import static net.osmand.shared.gpx.GpxUtilities.VERTICAL_EXAGGERATION_SCALE_EXTENSION;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.track.Gpx3DLinePositionType;
import net.osmand.plus.track.Gpx3DVisualizationType;
import net.osmand.plus.track.GpxSplitType;
import net.osmand.shared.gpx.ColoringPurpose;
import net.osmand.shared.gpx.DataItem;
import net.osmand.shared.gpx.GpxDataItem;
import net.osmand.shared.gpx.GpxTrackAnalysis;
import net.osmand.shared.gpx.GpxUtilities;
import net.osmand.shared.gpx.GradientScaleType;
import net.osmand.shared.gpx.enums.GpxLineStyleType;
import net.osmand.shared.routing.ColoringType;
import net.osmand.shared.routing.Gpx3DWallColorType;
import net.osmand.shared.util.KAlgorithms;
import net.osmand.util.Algorithms;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class GpxAppearanceInfo {
	public static final String TAG_TIME_SPAN = "time_span";
	public static final String TAG_WPT_POINTS = "wpt_points";
	public static final String TAG_TOTAL_DISTANCE = "total_distance";
	public static final String TAG_SMOOTHING_THRESHOLD = "smoothing_threshold";
	public static final String TAG_MIN_FILTER_SPEED = "min_filter_speed";
	public static final String TAG_MAX_FILTER_SPEED = "max_filter_speed";
	public static final String TAG_MIN_FILTER_ALTITUDE = "min_filter_altitude";
	public static final String TAG_MAX_FILTER_ALTITUDE = "max_filter_altitude";
	public static final String TAG_MAX_FILTER_HDOP = "max_filter_hdop";

	public static final Set<String> gpxAppearanceTags = createGpxAppearanceTags();

	public static boolean isGpxAppearanceTag(@NonNull String tag) {
		return gpxAppearanceTags.contains(tag);
	}

	@NonNull
	private static Set<String> createGpxAppearanceTags() {
		Set<String> tags = new HashSet<>(GpxUtilities.GPX_APPEARANCE_EXTENSIONS);
		Collections.addAll(tags, TAG_TIME_SPAN, TAG_WPT_POINTS, TAG_TOTAL_DISTANCE, GRADIENT_SCALE_TYPE_EXTENSION,
				TAG_SMOOTHING_THRESHOLD, TAG_MIN_FILTER_SPEED, TAG_MAX_FILTER_SPEED, TAG_MIN_FILTER_ALTITUDE,
				TAG_MAX_FILTER_ALTITUDE, TAG_MAX_FILTER_HDOP, IS_JOIN_SEGMENTS_EXTENSION);
		return Collections.unmodifiableSet(tags);
	}

	public String width;
	public String coloringType;
	public String gradientPaletteName;
	public Integer color;
	public Integer splitType;
	public Double splitInterval;
	public Boolean showArrows;
	public String lineStyle;
	public Boolean showStartFinish;

	public Long timeSpan;
	public Integer wptPoints;
	public Float totalDistance;

	public Double smoothingThreshold;
	public Double minFilterSpeed;
	public Double maxFilterSpeed;
	public Double minFilterAltitude;
	public Double maxFilterAltitude;
	public Double maxFilterHdop;
	private Gpx3DVisualizationType trackVisualizationType;
	private Gpx3DWallColorType trackWallColorType;
	private Gpx3DLinePositionType trackLinePositionType;
	private Float verticalExaggeration;
	private Float elevationMeters;

	public GpxAppearanceInfo(@NonNull JSONObject json) {
		fromJson(json);
	}

	public GpxAppearanceInfo(@NonNull OsmandApplication app, @NonNull DataItem item) {
		color = item.getParameter(COLOR);
		width = item.getParameter(WIDTH);
		showArrows = item.getParameter(SHOW_ARROWS);
		lineStyle = item.getParameter(LINE_STYLE);
		showStartFinish = item.getParameter(SHOW_START_FINISH);
		splitType = item.getParameter(SPLIT_TYPE);
		splitInterval = item.getParameter(SPLIT_INTERVAL);
		coloringType = item.getParameter(COLORING_TYPE);
		gradientPaletteName = item.getParameter(COLOR_PALETTE);

		trackVisualizationType = item.hasParameter(TRACK_VISUALIZATION_TYPE) ? Gpx3DVisualizationType.get3DVisualizationType(item.getParameter(TRACK_VISUALIZATION_TYPE)) : null;
		trackWallColorType = item.hasParameter(TRACK_3D_WALL_COLORING_TYPE) ? Gpx3DWallColorType.Companion.get3DWallColorType(item.getParameter(TRACK_3D_WALL_COLORING_TYPE)) : null;
		trackLinePositionType = item.hasParameter(TRACK_3D_LINE_POSITION_TYPE) ? Gpx3DLinePositionType.get3DLinePositionType(item.getParameter(TRACK_3D_LINE_POSITION_TYPE)) : null;
		verticalExaggeration = item.hasParameter(ADDITIONAL_EXAGGERATION) ? ((Double) item.getParameter(ADDITIONAL_EXAGGERATION)).floatValue() : null;
		elevationMeters = item.hasParameter(ELEVATION_METERS) ? ((Double) item.getParameter(ELEVATION_METERS)).floatValue() : null;

		if (item instanceof GpxDataItem gpxDataItem) {
			GpxTrackAnalysis analysis = gpxDataItem.getAnalysis();
			if (analysis != null) {
				timeSpan = analysis.getTimeSpan();
				wptPoints = analysis.getWptPoints();
				totalDistance = analysis.getTotalDistance();
			}
		}
		smoothingThreshold = item.getParameter(SMOOTHING_THRESHOLD);
		minFilterSpeed = item.getParameter(MIN_FILTER_SPEED);
		maxFilterSpeed = item.getParameter(MAX_FILTER_SPEED);
		minFilterAltitude = item.getParameter(MIN_FILTER_ALTITUDE);
		maxFilterAltitude = item.getParameter(MAX_FILTER_ALTITUDE);
		maxFilterHdop = item.getParameter(MAX_FILTER_HDOP);
	}

	public void toJson(@NonNull JSONObject json) throws JSONException {
		if (color != null && color != 0) {
			writeParam(json, COLOR_NAME_EXTENSION, KAlgorithms.INSTANCE.colorToString(color));
		}
		writeParam(json, LINE_WIDTH_EXTENSION, width);
		writeParam(json, SHOW_ARROWS_EXTENSION, showArrows);
		writeParam(json, LINE_STYLE_EXTENSION, lineStyle);
		writeParam(json, SHOW_START_FINISH_EXTENSION, showStartFinish);
		if (splitType != null) {
			writeParam(json, SPLIT_TYPE_EXTENSION, GpxSplitType.getSplitTypeByTypeId(splitType).getTypeName());
		}
		writeParam(json, SPLIT_INTERVAL_EXTENSION, splitInterval);
		writeParam(json, COLORING_TYPE_EXTENSION, coloringType);
		writeParam(json, COLOR_PALETTE_EXTENSION, gradientPaletteName);

		if (trackVisualizationType != null) {
			writeParam(json, LINE_3D_VISUALIZATION_BY_TYPE_EXTENSION, trackVisualizationType.getTypeName());
		}
		if (trackWallColorType != null) {
			writeParam(json, LINE_3D_VISUALIZATION_WALL_COLOR_TYPE_EXTENSION, trackWallColorType.getTypeName());
		}
		if (trackLinePositionType != null) {
			writeParam(json, LINE_3D_VISUALIZATION_POSITION_TYPE_EXTENSION, trackLinePositionType.getTypeName());
		}
		writeParam(json, VERTICAL_EXAGGERATION_SCALE_EXTENSION, verticalExaggeration);
		writeParam(json, ELEVATION_METERS_EXTENSION, elevationMeters);

		writeParam(json, TAG_TIME_SPAN, timeSpan);
		writeParam(json, TAG_WPT_POINTS, wptPoints);
		writeParam(json, TAG_TOTAL_DISTANCE, totalDistance);

		writeValidDouble(json, TAG_SMOOTHING_THRESHOLD, smoothingThreshold);
		writeValidDouble(json, TAG_MIN_FILTER_SPEED, minFilterSpeed);
		writeValidDouble(json, TAG_MAX_FILTER_SPEED, maxFilterSpeed);
		writeValidDouble(json, TAG_MIN_FILTER_ALTITUDE, minFilterAltitude);
		writeValidDouble(json, TAG_MAX_FILTER_ALTITUDE, maxFilterAltitude);
		writeValidDouble(json, TAG_MAX_FILTER_HDOP, maxFilterHdop);
	}

	public void setParameters(@NonNull DataItem dataItem) {
		dataItem.setParameter(COLOR, color);
		dataItem.setParameter(WIDTH, width);
		dataItem.setParameter(SHOW_ARROWS, showArrows);
		dataItem.setParameter(LINE_STYLE, lineStyle);
		dataItem.setParameter(SHOW_START_FINISH, showStartFinish);
		if (splitType != null) {
			dataItem.setParameter(SPLIT_TYPE, GpxSplitType.getSplitTypeByTypeId(splitType).getType());
		}
		dataItem.setParameter(SPLIT_INTERVAL, splitInterval);
		dataItem.setParameter(COLORING_TYPE, coloringType);
		dataItem.setParameter(COLOR_PALETTE, gradientPaletteName);
	}

	private void fromJson(@NonNull JSONObject json) {
		if (json.has(COLOR_NAME_EXTENSION)) {
			color = GpxUtilities.INSTANCE.parseColor(json.optString(COLOR_NAME_EXTENSION));
		}
		if (json.has(LINE_WIDTH_EXTENSION)) {
			width = json.optString(LINE_WIDTH_EXTENSION);
		}
		if (json.has(SHOW_ARROWS_EXTENSION)) {
			showArrows = json.optBoolean(SHOW_ARROWS_EXTENSION);
		}
		if (json.has(LINE_STYLE_EXTENSION)) {
			lineStyle = GpxLineStyleType.Companion.getLineStyleType(json.optString(LINE_STYLE_EXTENSION)).getTypeName();
		}
		if (json.has(SHOW_START_FINISH_EXTENSION)) {
			showStartFinish = json.optBoolean(SHOW_START_FINISH_EXTENSION);
		}
		if (json.has(SPLIT_TYPE_EXTENSION)) {
			splitType = GpxSplitType.getSplitTypeByName(json.optString(SPLIT_TYPE_EXTENSION)).getType();
		}
		if (json.has(SPLIT_INTERVAL_EXTENSION)) {
			splitInterval = json.optDouble(SPLIT_INTERVAL_EXTENSION);
		}

		if (json.has(COLORING_TYPE_EXTENSION)) {
			String coloringTypeStr = json.optString(COLORING_TYPE_EXTENSION);
			if (ColoringType.Companion.valueOf(ColoringPurpose.TRACK, coloringTypeStr) != null) {
				coloringType = coloringTypeStr;
			}
		}
		if (coloringType == null && json.has(GRADIENT_SCALE_TYPE_EXTENSION)) {
			GradientScaleType scaleType = getScaleType(json.optString(GRADIENT_SCALE_TYPE_EXTENSION));
			ColoringType coloringType = ColoringType.Companion.valueOf(scaleType);
			this.coloringType = coloringType != null ? coloringType.getName(null) : null;
		}
		if (json.has(COLOR_PALETTE_EXTENSION)) {

			gradientPaletteName = json.optString(COLOR_PALETTE_EXTENSION);
		}
		if (json.has(LINE_3D_VISUALIZATION_BY_TYPE_EXTENSION)) {
			String trackVisualizationType = json.optString(LINE_3D_VISUALIZATION_BY_TYPE_EXTENSION);
			this.trackVisualizationType = Gpx3DVisualizationType.get3DVisualizationType(trackVisualizationType);
		}
		if (json.has(LINE_3D_VISUALIZATION_WALL_COLOR_TYPE_EXTENSION)) {
			String trackWallColorType = json.optString(LINE_3D_VISUALIZATION_WALL_COLOR_TYPE_EXTENSION);
			this.trackWallColorType = Gpx3DWallColorType.Companion.get3DWallColorType(trackWallColorType);
		}
		if (json.has(LINE_3D_VISUALIZATION_POSITION_TYPE_EXTENSION)) {
			String trackLinePositionType = json.optString(LINE_3D_VISUALIZATION_POSITION_TYPE_EXTENSION);
			this.trackLinePositionType = Gpx3DLinePositionType.get3DLinePositionType(trackLinePositionType);
		}
		if (json.has(VERTICAL_EXAGGERATION_SCALE_EXTENSION)) {
			verticalExaggeration = (float) json.optDouble(VERTICAL_EXAGGERATION_SCALE_EXTENSION, MIN_VERTICAL_EXAGGERATION);
		}
		if (json.has(ELEVATION_METERS_EXTENSION)) {
			elevationMeters = (float) json.optDouble(ELEVATION_METERS_EXTENSION);
		}
		if (json.has(TAG_TIME_SPAN)) {
			timeSpan = json.optLong(TAG_TIME_SPAN);
		}
		if (json.has(TAG_WPT_POINTS)) {
			wptPoints = json.optInt(TAG_WPT_POINTS);
		}
		if (json.has(TAG_TOTAL_DISTANCE)) {
			totalDistance = (float) json.optDouble(TAG_TOTAL_DISTANCE);
		}
		if (json.has(TAG_SMOOTHING_THRESHOLD)) {
			smoothingThreshold = json.optDouble(TAG_SMOOTHING_THRESHOLD);
		}
		if (json.has(TAG_MIN_FILTER_SPEED)) {
			minFilterSpeed = json.optDouble(TAG_MIN_FILTER_SPEED);
		}
		if (json.has(TAG_MAX_FILTER_SPEED)) {
			maxFilterSpeed = json.optDouble(TAG_MAX_FILTER_SPEED);
		}
		if (json.has(TAG_MIN_FILTER_ALTITUDE)) {
			minFilterAltitude = json.optDouble(TAG_MIN_FILTER_ALTITUDE);
		}
		if (json.has(TAG_MAX_FILTER_ALTITUDE)) {
			maxFilterAltitude = json.optDouble(TAG_MAX_FILTER_ALTITUDE);
		}
		if (json.has(TAG_MAX_FILTER_HDOP)) {
			maxFilterHdop = json.optDouble(TAG_MAX_FILTER_HDOP);
		}
	}

	private static GradientScaleType getScaleType(String name) {
		if (!Algorithms.isEmpty(name)) {
			try {
				return GradientScaleType.valueOf(name);
			} catch (IllegalStateException e) {
				SettingsHelper.LOG.error("Failed to read gradientScaleType", e);
			}
		}
		return null;
	}

	private static void writeParam(@NonNull JSONObject json, @NonNull String name,
			@Nullable Object value) throws JSONException {
		if (value instanceof Integer) {
			if ((Integer) value != 0) {
				json.putOpt(name, value);
			}
		} else if (value instanceof Long) {
			if ((Long) value != 0) {
				json.putOpt(name, value);
			}
		} else if (value instanceof Double) {
			if ((Double) value != 0.0 && !Double.isNaN((Double) value)) {
				json.putOpt(name, value);
			}
		} else if (value instanceof String) {
			if (!Algorithms.isEmpty((String) value)) {
				json.putOpt(name, value);
			}
		} else if (value != null) {
			json.putOpt(name, value);
		}
	}

	private static void writeValidDouble(@NonNull JSONObject json, @NonNull String name,
			double value) throws JSONException {
		if (!Double.isNaN(value)) {
			json.putOpt(name, value);
		}
	}
}