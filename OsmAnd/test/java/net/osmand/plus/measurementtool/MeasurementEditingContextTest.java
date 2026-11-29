package net.osmand.plus.measurementtool;

import static org.junit.Assert.assertEquals;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.shared.gpx.GpxFile;
import net.osmand.shared.gpx.primitives.Track;
import net.osmand.shared.gpx.primitives.TrkSegment;
import net.osmand.shared.gpx.primitives.WptPt;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class MeasurementEditingContextTest {

	private static final int SEGMENTS = 50;
	private static final int POINTS_PER_SEGMENT = 10;

	// Every segment rebuild that finds a routed pair without data asks for a calculation,
	// so the number of requests is the number of rebuilds.
	@Test
	public void addPointsRebuildsSegmentsOnceForTheWholeTrack() {
		OsmandApplication app = (OsmandApplication) InstrumentationRegistry.getInstrumentation()
				.getTargetContext().getApplicationContext();
		int[] calculationRequests = {0};
		MeasurementEditingContext ctx = new MeasurementEditingContext(app) {
			@Override
			public void scheduleRouteCalculateIfNotEmpty() {
				calculationRequests[0]++;
			}
		};
		ctx.setGpxData(new GpxData(createTrack()));

		ctx.addPoints();

		assertEquals(SEGMENTS * POINTS_PER_SEGMENT, ctx.getPointsCount());
		assertEquals(SEGMENTS, ctx.getBeforeSegments().size());
		assertEquals(POINTS_PER_SEGMENT, ctx.getBeforeSegments().get(SEGMENTS - 1).getPoints().size());
		assertEquals(1, calculationRequests[0]);
	}

	private GpxFile createTrack() {
		GpxFile gpxFile = new GpxFile((String) null);
		Track track = new Track();
		for (int s = 0; s < SEGMENTS; s++) {
			TrkSegment segment = new TrkSegment();
			for (int i = 0; i < POINTS_PER_SEGMENT; i++) {
				WptPt point = new WptPt();
				point.setLat(50.30 + s * 0.001);
				point.setLon(30.25 + i * 0.0003);
				point.setProfileType(ApplicationMode.PEDESTRIAN.getStringKey());
				segment.getPoints().add(point);
			}
			track.getSegments().add(segment);
		}
		gpxFile.getTracks().add(track);
		return gpxFile;
	}
}
