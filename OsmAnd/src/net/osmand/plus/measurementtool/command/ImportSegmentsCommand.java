package net.osmand.plus.measurementtool.command;

import android.util.Pair;

import androidx.annotation.NonNull;

import net.osmand.plus.measurementtool.MeasurementEditingContext;
import net.osmand.plus.measurementtool.MeasurementToolLayer;
import net.osmand.plus.measurementtool.RoadSegmentData;
import net.osmand.shared.gpx.GpxFile;
import net.osmand.shared.gpx.primitives.WptPt;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class ImportSegmentsCommand extends MeasurementModeCommand {

	private final GpxFile gpxFile;
	private final List<Integer> segmentIndexes;
	private final boolean importWaypoints;

	private List<WptPt> points;
	private List<WptPt> waypoints;
	private Map<Pair<WptPt, WptPt>, RoadSegmentData> roadSegmentData;

	public ImportSegmentsCommand(@NonNull MeasurementToolLayer measurementLayer, @NonNull GpxFile gpxFile,
	                             @NonNull List<Integer> segmentIndexes, boolean importWaypoints) {
		super(measurementLayer);
		this.gpxFile = gpxFile;
		this.segmentIndexes = segmentIndexes;
		this.importWaypoints = importWaypoints;
	}

	@Override
	public boolean execute() {
		MeasurementEditingContext ctx = getEditingCtx();
		points = new ArrayList<>(ctx.getPoints());
		waypoints = ctx.getImportedWaypoints();
		roadSegmentData = ctx.getRoadSegmentData();
		ctx.importSegments(gpxFile, segmentIndexes, importWaypoints);
		refreshMap();
		return true;
	}

	@Override
	public void undo() {
		MeasurementEditingContext ctx = getEditingCtx();
		ctx.clearSegments();
		ctx.setRoadSegmentData(roadSegmentData);
		ctx.setImportedWaypoints(waypoints);
		ctx.addPoints(points);
		refreshMap();
	}

	@Override
	public void redo() {
		execute();
	}

	@NonNull
	@Override
	public MeasurementCommandType getType() {
		return MeasurementCommandType.IMPORT_SEGMENTS;
	}
}
