package net.osmand.plus.views.layers;

import android.hardware.GeomagneticField;
import android.util.Pair;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.Location;
import net.osmand.core.android.MapRendererView;
import net.osmand.data.LatLon;
import net.osmand.plus.OsmAndTaskManager;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.settings.enums.DistanceByTapBearing;
import net.osmand.plus.utils.HeightsResolverTask;
import net.osmand.plus.utils.NativeUtilities;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.util.MapUtils;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Builds the label of a measured line from the Distance by tap settings: distance, then optional bearing
 * and elevation difference from {@code from} to {@code to}. Used by the Distance by tap ruler and by
 * the line to the map center in Plan a route.
 */
public class DistanceByTapLabelFormatter {

	private static final String LABEL_SEPARATOR = " \u00B7 ";
	private static final int MAX_CACHED_HEIGHTS = 16;

	private final OsmandApplication app;
	private final Runnable onHeightsResolved;

	// Elevation differences resolved from the terrain files when the renderer has no heightmap for the ends
	private final Map<Pair<LatLon, LatLon>, Double> resolvedDiffs = new LinkedHashMap<>(MAX_CACHED_HEIGHTS, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Entry<Pair<LatLon, LatLon>, Double> eldest) {
			return size() > MAX_CACHED_HEIGHTS;
		}
	};
	private final Set<Pair<LatLon, LatLon>> resolving = new HashSet<>();

	public DistanceByTapLabelFormatter(@NonNull OsmandApplication app, @NonNull Runnable onHeightsResolved) {
		this.app = app;
		this.onHeightsResolved = onHeightsResolved;
	}

	@NonNull
	public String getText(@Nullable MapRendererView mapRenderer, @NonNull LatLon from, @NonNull LatLon to) {
		OsmandSettings settings = app.getSettings();
		StringBuilder text = new StringBuilder(OsmAndFormatter.getFormattedDistance((float) MapUtils.getDistance(from, to), app));

		DistanceByTapBearing bearingType = settings.DISTANCE_BY_TAP_BEARING.get();
		if (bearingType != DistanceByTapBearing.OFF) {
			text.append(LABEL_SEPARATOR).append(OsmAndFormatter.getFormattedAzimuth(getBearing(from, to, bearingType), app));
		}
		if (settings.DISTANCE_BY_TAP_SHOW_ELEVATION.get()) {
			Double diff = getElevationDifference(mapRenderer, from, to);
			if (diff != null) {
				String sign = diff >= 0 ? "+" : "-";
				text.append(LABEL_SEPARATOR).append(sign).append(OsmAndFormatter.getFormattedAlt(Math.abs(diff), app));
			}
		}
		return text.toString();
	}

	private float getBearing(@NonNull LatLon from, @NonNull LatLon to, @NonNull DistanceByTapBearing bearingType) {
		float[] results = new float[2];
		Location.distanceBetween(from.getLatitude(), from.getLongitude(), to.getLatitude(), to.getLongitude(), results);
		float bearing = results[1];
		if (bearingType == DistanceByTapBearing.MAGNETIC) {
			GeomagneticField field = new GeomagneticField((float) from.getLatitude(), (float) from.getLongitude(),
					0, System.currentTimeMillis());
			bearing -= field.getDeclination();
		}
		while (bearing < 0) {
			bearing += 360;
		}
		while (bearing >= 360) {
			bearing -= 360;
		}
		return bearing;
	}

	/**
	 * Terrain height of {@code to} minus terrain height of {@code from}, in meters. Both ends use the terrain
	 * (heightmap / SRTM data), not the GPS altitude, so the difference does not depend on the GPS error.
	 * Returns null while the heights are being resolved or when there is no terrain data for them.
	 */
	@Nullable
	private Double getElevationDifference(@Nullable MapRendererView mapRenderer, @NonNull LatLon from, @NonNull LatLon to) {
		Double fromHeight = NativeUtilities.getAltitudeForLatLon(mapRenderer, from);
		Double toHeight = NativeUtilities.getAltitudeForLatLon(mapRenderer, to);
		if (fromHeight != null && toHeight != null) {
			return toHeight - fromHeight;
		}
		Pair<LatLon, LatLon> key = Pair.create(from, to);
		if (resolvedDiffs.containsKey(key)) {
			return resolvedDiffs.get(key);
		}
		if (resolving.isEmpty()) {
			resolving.add(key);
			HeightsResolverTask task = new HeightsResolverTask(Arrays.asList(from, to), heights -> {
				resolving.remove(key);
				boolean valid = heights != null && heights.length == 2 && isValidHeight(heights[0]) && isValidHeight(heights[1]);
				resolvedDiffs.put(key, valid ? (double) (heights[1] - heights[0]) : null);
				onHeightsResolved.run();
			});
			OsmAndTaskManager.executeTask(task);
		}
		return null;
	}

	private static boolean isValidHeight(float height) {
		return !Float.isNaN(height) && height > NativeUtilities.MIN_ALTITUDE_VALUE;
	}
}
