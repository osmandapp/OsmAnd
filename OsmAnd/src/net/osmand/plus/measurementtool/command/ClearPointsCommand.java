package net.osmand.plus.measurementtool.command;

import android.util.Pair;

import androidx.annotation.NonNull;

import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.plus.measurementtool.MeasurementEditingContext;
import net.osmand.plus.measurementtool.MeasurementToolLayer;
import net.osmand.plus.measurementtool.RoadSegmentData;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class ClearPointsCommand extends MeasurementModeCommand {

	private List<WptPt> points;
	private Map<Pair<WptPt, WptPt>, RoadSegmentData> roadSegmentData;
	private final ClearCommandMode clearMode;
	private int pointPosition;
	private int endPosition = -1;

	public enum ClearCommandMode {
		ALL,
		BEFORE,
		AFTER,
		BETWEEN
	}

	public ClearPointsCommand(@NonNull MeasurementToolLayer measurementLayer, @NonNull ClearCommandMode clearMode) {
		super(measurementLayer);
		this.clearMode = clearMode;
	}

	public ClearPointsCommand(@NonNull MeasurementToolLayer measurementLayer, int startPosition, int endPosition) {
		this(measurementLayer, ClearCommandMode.BETWEEN);
		this.pointPosition = startPosition;
		this.endPosition = endPosition;
	}

	@Override
	public boolean execute() {
		if (clearMode != ClearCommandMode.BETWEEN) {
			pointPosition = getEditingCtx().getSelectedPointPosition();
		}
		executeCommand();
		return true;
	}

	private void executeCommand() {
		MeasurementEditingContext ctx = getEditingCtx();
		List<WptPt> pts = ctx.getPoints();
		points = new ArrayList<>(pts);
		roadSegmentData = ctx.getRoadSegmentData();
		switch (clearMode) {
			case ALL:
				pts.clear();
				ctx.clearSegments();
				break;
			case BEFORE:
				ctx.trimBefore(pointPosition);
				break;
			case AFTER:
				ctx.trimAfter(pointPosition);
				break;
			case BETWEEN:
				ctx.cutBetween(pointPosition, endPosition);
		}
		refreshMap();
	}

	@Override
	public void undo() {
		MeasurementEditingContext ctx = getEditingCtx();
		ctx.clearSegments();
		ctx.setRoadSegmentData(roadSegmentData);
		ctx.addPoints(points);
		refreshMap();
	}

	@Override
	public void redo() {
		executeCommand();
	}

	@NonNull
	@Override
	public MeasurementCommandType getType() {
		return MeasurementCommandType.CLEAR_POINTS;
	}
}
