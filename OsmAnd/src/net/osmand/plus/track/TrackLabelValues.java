package net.osmand.plus.track;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.inapp.InAppPurchaseUtils;
import net.osmand.plus.track.helpers.GpxDisplayItem;
import net.osmand.plus.track.helpers.TrackDisplayGroup;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.plus.utils.OsmAndFormatterParams;
import net.osmand.shared.gpx.GpxTrackAnalysis;
import net.osmand.shared.gpx.PointAttributes;
import net.osmand.shared.gpx.primitives.TrkSegment.SegmentSlopeType;
import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.util.Algorithms;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Formats the values of {@link TrackLabelType} for the split items of one track.
 * The label of a distance / time split sits at the end of its interval; an uphill / downhill label
 * sits at the start of its part. Either way the values describe that interval or part.
 */
public class TrackLabelValues {

	private final OsmandApplication app;
	private final List<GpxDisplayItem> items;
	private final boolean uphillDownhill;
	@Nullable
	private final GpxTrackAnalysis fullAnalysis;
	/** Climbs, descents and flat parts are numbered separately, through all segments of the track. */
	private final int[] slopeNumber;
	private final float[] itemStartDistance;
	private final float[] itemEndDistance;
	@Nullable
	private final float[] pointDistance;
	private final DateFormat timeFormat;

	public TrackLabelValues(@NonNull OsmandApplication app, @NonNull List<GpxDisplayItem> items,
	                        @Nullable GpxTrackAnalysis fullAnalysis) {
		this.app = app;
		this.items = items;
		this.fullAnalysis = fullAnalysis;
		this.uphillDownhill = !items.isEmpty() && items.get(0).isSplitUphillDownhill();
		this.timeFormat = android.text.format.DateFormat.getTimeFormat(app);

		slopeNumber = new int[items.size()];
		java.util.Map<SegmentSlopeType, Integer> counters = new java.util.EnumMap<>(SegmentSlopeType.class);
		for (int i = 0; i < items.size(); i++) {
			GpxTrackAnalysis analysis = items.get(i).analysis;
			SegmentSlopeType slopeType = analysis != null ? analysis.getSegmentSlopeType() : null;
			if (slopeType != null) {
				int number = counters.getOrDefault(slopeType, 0) + 1;
				counters.put(slopeType, number);
				slopeNumber[i] = number;
			}
		}
		itemStartDistance = new float[items.size()];
		itemEndDistance = new float[items.size()];
		float distance = 0;
		for (int i = 0; i < items.size(); i++) {
			GpxTrackAnalysis analysis = items.get(i).analysis;
			itemStartDistance[i] = distance;
			distance += analysis != null ? analysis.getTotalDistance() : 0;
			itemEndDistance[i] = distance;
		}
		if (fullAnalysis != null && !fullAnalysis.getPointAttributes().isEmpty()) {
			List<PointAttributes> attributes = fullAnalysis.getPointAttributes();
			pointDistance = new float[attributes.size()];
			float sum = 0;
			for (int i = 0; i < attributes.size(); i++) {
				sum += attributes.get(i).getDistance();
				pointDistance[i] = sum;
			}
		} else {
			pointDistance = null;
		}
	}

	/** Whether the track has data for this type at all, so it can be offered in the list. */
	public static boolean hasData(@NonNull OsmandApplication app, @NonNull TrackLabelType type,
	                              @Nullable GpxTrackAnalysis analysis) {
		if (analysis == null) {
			return type.group == TrackLabelType.Group.MAIN;
		}
		if (type.pointTag != null) {
			return analysis.hasData(type.pointTag);
		}
		return switch (type) {
			case ALTITUDE, SLOPE, ELEVATION_GAIN_LOSS -> analysis.hasElevationMetrics();
			case DURATION, TIME_OF_DAY, SPEED -> analysis.isTimeSpecified();
			default -> true;
		};
	}

	public static boolean isPurchased(@NonNull OsmandApplication app, @NonNull TrackLabelType type) {
		return type.group != TrackLabelType.Group.VEHICLE || InAppPurchaseUtils.isVehicleMetricsAvailable(app);
	}

	/** The split type the items were made with. */
	@NonNull
	public GpxSplitType getSplitType() {
		if (!items.isEmpty() && items.get(0).group instanceof TrackDisplayGroup group) {
			if (group.isSplitUphillDownhill()) {
				return GpxSplitType.UPHILL_DOWNHILL;
			} else if (group.isSplitTime()) {
				return GpxSplitType.TIME;
			} else if (group.isSplitDistance()) {
				return GpxSplitType.DISTANCE;
			}
		}
		return GpxSplitType.NO_SPLIT;
	}

	/**
	 * Text of the coloured label of item {@code index}: the arrow, then the chosen parts. Climbs, descents and flat
	 * parts are numbered separately through the whole track. A flat part has no slope, so it shows its length
	 * in place of the slope.
	 */
	@Nullable
	public String getMainText(@NonNull TrackMainLabel label, int index) {
		GpxDisplayItem item = items.get(index);
		if (uphillDownhill) {
			GpxTrackAnalysis analysis = item.analysis;
			SegmentSlopeType slopeType = analysis != null ? analysis.getSegmentSlopeType() : null;
			if (slopeType == null) {
				return item.getLabelName(app);
			}
			boolean flat = slopeType == SegmentSlopeType.FLAT;
			boolean showSlope = label.slope && !flat;
			boolean showLength = label.length || label.slope && flat;
			StringBuilder text = new StringBuilder(slopeType.getSymbol());
			String separator = " ";
			if (label.number) {
				text.append(separator).append(slopeNumber[index]);
				separator = " · ";
			}
			if (showSlope && analysis.getSlopeValue() != null) {
				text.append(separator).append(Math.abs(Math.round(analysis.getSlopeValue()))).append('%');
				separator = " · ";
			}
			if (showLength) {
				text.append(separator).append(OsmAndFormatter.getFormattedDistance(analysis.getTotalDistance(), app,
						OsmAndFormatterParams.NO_TRAILING_ZEROS));
			}
			return text.toString();
		}
		String text = label == TrackMainLabel.TIME
				? getValue(TrackLabelType.DURATION, index)
				: getValue(TrackLabelType.DISTANCE, index);
		return text != null ? text : item.getLabelName(app);
	}

	@Nullable
	public String getValue(@NonNull TrackLabelType type, int index) {
		GpxDisplayItem item = items.get(index);
		GpxTrackAnalysis analysis = item.analysis;
		WptPt point = item.getLabelPoint();
		if (type.pointTag != null) {
			return formatAttribute(type, average(type.pointTag, itemStartDistance[index], itemEndDistance[index]));
		}
		switch (type) {
			case ALTITUDE:
				return Double.isNaN(point.getEle()) ? null : OsmAndFormatter.getFormattedAlt(point.getEle(), app);
			case DISTANCE:
				float distance = uphillDownhill ? itemStartDistance[index] : itemEndDistance[index];
				return OsmAndFormatter.getFormattedDistance(distance, app, OsmAndFormatterParams.NO_TRAILING_ZEROS);
			case DURATION:
				long start = fullAnalysis != null ? fullAnalysis.getStartTime() : 0;
				if (point.getTime() <= 0 || start <= 0 || start == Long.MAX_VALUE) {
					return null;
				}
				return Algorithms.formatDuration((int) ((point.getTime() - start) / 1000), false);
			case TIME_OF_DAY:
				return point.getTime() > 0 ? timeFormat.format(new Date(point.getTime())) : null;
			case SPEED:
				return analysis != null && analysis.getAvgSpeed() > 0
						? OsmAndFormatter.getFormattedSpeed(analysis.getAvgSpeed(), app) : null;
			case SLOPE:
				if (analysis == null || analysis.getTotalDistance() <= 0
						|| Double.isNaN(item.locationStart.getEle()) || Double.isNaN(item.locationEnd.getEle())) {
					return null;
				}
				double slope = (item.locationEnd.getEle() - item.locationStart.getEle()) / analysis.getTotalDistance() * 100;
				long rounded = Math.round(slope);
				return (rounded > 0 ? "+" : rounded < 0 ? "−" : "") + Math.abs(rounded) + "%";
			case ELEVATION_GAIN_LOSS:
				if (analysis == null) {
					return null;
				}
				String up = "+" + OsmAndFormatter.getFormattedAlt(analysis.getDiffElevationUp(), app);
				String down = "−" + OsmAndFormatter.getFormattedAlt(analysis.getDiffElevationDown(), app);
				if (uphillDownhill) {
					return analysis.getDiffElevationUp() >= analysis.getDiffElevationDown() ? up : down;
				}
				return up + " / " + down;
			case LENGTH:
				return analysis != null ? OsmAndFormatter.getFormattedDistance(analysis.getTotalDistance(), app, OsmAndFormatterParams.NO_TRAILING_ZEROS) : null;
			default:
				return null;
		}
	}

	private float average(@NonNull String tag, float from, float to) {
		if (fullAnalysis == null || pointDistance == null) {
			return Float.NaN;
		}
		List<PointAttributes> attributes = fullAnalysis.getPointAttributes();
		double sum = 0;
		int count = 0;
		for (int i = 0; i < attributes.size(); i++) {
			float d = pointDistance[i];
			if (d < from) {
				continue;
			}
			if (d > to) {
				break;
			}
			float value = attributes.get(i).getAttributeValue(tag);
			if (!Float.isNaN(value)) {
				sum += value;
				count++;
			}
		}
		return count > 0 ? (float) (sum / count) : Float.NaN;
	}

	@Nullable
	private String formatAttribute(@NonNull TrackLabelType type, float value) {
		if (Float.isNaN(value)) {
			return null;
		}
		return switch (type) {
			case HEART_RATE -> Math.round(value) + " bpm";
			case BICYCLE_POWER -> Math.round(value) + " W";
			case BICYCLE_CADENCE, ENGINE_SPEED -> Math.round(value) + " rpm";
			case SPEED_SENSOR -> OsmAndFormatter.getFormattedSpeed(value, app);
			case VEHICLE_SPEED -> Math.round(value) + " km/h";
			case TEMPERATURE, AMBIENT_TEMPERATURE, COOLANT_TEMPERATURE, ENGINE_OIL_TEMPERATURE, INTAKE_TEMPERATURE ->
					String.format(Locale.US, "%.0f °C", value);
			case FUEL_CONSUMPTION -> String.format(Locale.US, "%.1f l/h", value);
			case FUEL_PRESSURE -> Math.round(value) + " kPa";
			case REMAINING_FUEL, ENGINE_LOAD, THROTTLE_POSITION -> Math.round(value) + "%";
			case ENGINE_RUNTIME -> Algorithms.formatDuration(Math.round(value), false);
			case BATTERY_VOLTAGE -> String.format(Locale.US, "%.1f V", value);
			default -> String.valueOf(Math.round(value));
		};
	}
}
