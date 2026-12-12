package net.osmand.plus.track;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * What the coloured split label itself shows (OsmAnd#24997 prototype). Only uphill / downhill labels can be
 * chosen: number, slope, length or a pair of them (six choices), so the label can do without the data bubble. Distance and time labels always show the interval mark. A data type that the label already shows is
 * not offered for the bubble.
 */
public enum TrackMainLabel {

	DISTANCE("distance", false, false, false),
	TIME("time", false, false, false),
	NUMBER_SLOPE("number_slope", true, true, false),
	NUMBER("number", true, false, false),
	SLOPE("slope", false, true, false),
	LENGTH("length", false, false, true),
	NUMBER_LENGTH("number_length", true, false, true),
	SLOPE_LENGTH("slope_length", false, true, true);

	public final String id;
	public final boolean number;
	public final boolean slope;
	public final boolean length;

	TrackMainLabel(@NonNull String id, boolean number, boolean slope, boolean length) {
		this.id = id;
		this.number = number;
		this.slope = slope;
		this.length = length;
	}

	/** Whether the label already shows this data type, so the bubble should not repeat it. */
	public boolean shows(@NonNull TrackLabelType type) {
		return switch (this) {
			case DISTANCE -> type == TrackLabelType.DISTANCE;
			case TIME -> type == TrackLabelType.DURATION;
			default -> slope && type == TrackLabelType.SLOPE || length && type == TrackLabelType.LENGTH;
		};
	}

	public boolean isAvailableFor(@NonNull GpxSplitType splitType) {
		return switch (this) {
			case DISTANCE -> splitType == GpxSplitType.DISTANCE;
			case TIME -> splitType == GpxSplitType.TIME;
			default -> splitType == GpxSplitType.UPHILL_DOWNHILL;
		};
	}

	/** Whether the user picks the label for this split type, or it is fixed. */
	public static boolean isSelectable(@NonNull GpxSplitType splitType) {
		return splitType == GpxSplitType.UPHILL_DOWNHILL;
	}

	@NonNull
	public static TrackMainLabel getDefault(@NonNull GpxSplitType splitType) {
		return switch (splitType) {
			case TIME -> TIME;
			case UPHILL_DOWNHILL -> NUMBER_SLOPE;
			default -> DISTANCE;
		};
	}

	/** The stored choice when it fits the split type, otherwise the default of that split type. */
	@NonNull
	public static TrackMainLabel resolve(@Nullable String id, @NonNull GpxSplitType splitType) {
		for (TrackMainLabel label : values()) {
			if (label.id.equals(id) && label.isAvailableFor(splitType)) {
				return label;
			}
		}
		return getDefault(splitType);
	}
}
