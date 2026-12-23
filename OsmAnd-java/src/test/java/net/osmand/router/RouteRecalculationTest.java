package net.osmand.router;

import static net.osmand.util.RouterUtilTest.getNativeLibPath;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.junit.After;
import org.junit.Assert;
import org.junit.Test;

import com.google.gson.Gson;
import com.google.gson.stream.JsonReader;

import net.osmand.NativeLibrary;
import net.osmand.binary.BinaryMapIndexReader;
import net.osmand.data.LatLon;
import net.osmand.router.BinaryRoutePlanner.RouteSegmentPoint;
import net.osmand.router.RoutePlannerFrontEnd.RouteCalculationMode;
import net.osmand.router.RouteResultPreparation.RouteCalcResult;
import net.osmand.router.RoutingConfiguration.RoutingMemoryLimits;
import net.osmand.util.MapUtils;

public class RouteRecalculationTest {

	private static final String TEST_ROUTING_JSON = "/test_routing.json";
	private static final String TEST_MAPS_DIR = "src/test/resources/routing/";
	private static final String ARCHIVE_MAP = TEST_MAPS_DIR + "Routing_test_archive.obf";
	private static final double MAX_CONTINUITY_GAP_METERS = 0.01;
	private static final int ROUTE_87_JOIN_INDEX = 51;

	private NativeLibrary nativeLibrary;
	private final List<String> nativeMapFiles = new ArrayList<>();

	boolean isNative() {
		return false;
	}

	@After
	public void closeNativeMapFiles() {
		// Native keeps opened files for the whole JVM, so release them after each test.
		for (String file : nativeMapFiles) {
			nativeLibrary.closeMapFile(file);
		}
		nativeMapFiles.clear();
	}

	private void initNativeMapFile(String file) {
		String path = new File(file).getAbsolutePath();
		Objects.requireNonNull(nativeLibrary).initMapFile(path, true);
		nativeMapFiles.add(path);
	}

	@Test
	public void recalculateRoute100KeepsDirectionAndContinuity() throws Exception {
		runRecalculationTest("100.", (fe, config, entry, readers, useNative, initial) -> {
			RoutingContext recalcCtx = buildContext(fe, config, useNative, readers);
			recalcCtx.previouslyCalculatedRoute = initial.detailed;
			RouteCalcResult recalculated = fe.searchRoute(
					recalcCtx, entry.getStartPoint(), entry.getEndPoint(), entry.getTransitPoint());
			Assert.assertTrue("Recalculated route failed for " + entry.getTestName(), recalculated.isCorrect());
			assertContinuous(recalculated.detailed, entry.getTestName());

			RouteSegmentPoint end = fe.getRecalculationEnd(recalcCtx);
			Assert.assertNotNull("Expected non-null recalculationEnd for " + entry.getTestName(), end);
			Assert.assertTrue("Expected reversed recalculation segment on test 100, got "
					+ end.getSegmentStart() + "->" + end.getSegmentEnd(),
					end.getSegmentStart() > end.getSegmentEnd());
			Assert.assertTrue("Expected interior segmentStart on test 100, got "
					+ end.getSegmentStart() + "/" + end.getRoad().getPointsLength(),
					end.getSegmentStart() < end.getRoad().getPointsLength() - 1);
			Assert.assertEquals("Expected adjacent reverse segment on test 100",
					end.getSegmentStart() - 1, end.getSegmentEnd());
			Assert.assertEquals("Unexpected targetRoadId for " + entry.getTestName(),
					end.getRoad().getId(), recalcCtx.targetRoadId);
			Assert.assertEquals("Unexpected targetSegmentInd for " + entry.getTestName(),
					Math.min(end.getSegmentStart(), end.getSegmentEnd()), recalcCtx.targetSegmentInd);
		});
	}

	@Test
	public void recalculateRoute100FromEarlierPointOnJoinRoadDoesNotDuplicateSegment() throws Exception {
		runRecalculationTest("100.", (fe, config, entry, readers, useNative, initial) -> {
			RouteSegmentResult joinSeg = findJoinSegment(initial.detailed, config.recalculateDistance);
			Assert.assertNotNull("Expected join segment for " + entry.getTestName(), joinSeg);
			Assert.assertTrue("Expected reversed join segment on test 100",
					joinSeg.getStartPointIndex() > joinSeg.getEndPointIndex());
			int earlierIndex = joinSeg.getStartPointIndex() + 1;
			Assert.assertTrue("Expected vertex before join start on test 100",
					earlierIndex < joinSeg.getObject().getPointsLength());

			RoutingContext recalcCtx = buildContext(fe, config, useNative, readers);
			recalcCtx.previouslyCalculatedRoute = initial.detailed;
			RouteCalcResult recalculated = fe.searchRoute(
					recalcCtx, joinSeg.getPoint(earlierIndex), entry.getEndPoint(), entry.getTransitPoint());
			Assert.assertTrue("Recalculated route failed for " + entry.getTestName(), recalculated.isCorrect());
			assertContinuous(recalculated.detailed, entry.getTestName());
		});
	}

	@Test
	public void recalculateRoute87ForwardMergeOnJoinRoadDoesNotDuplicateSegment() throws Exception {
		runRecalculationTest("87.", (fe, config, entry, readers, useNative, initial) -> {
			Assert.assertTrue("Expected more than " + ROUTE_87_JOIN_INDEX + " segments on test 87",
					initial.detailed.size() > ROUTE_87_JOIN_INDEX);
			List<RouteSegmentResult> remaining = initial.detailed.subList(ROUTE_87_JOIN_INDEX, initial.detailed.size());
			LatLon start = initial.detailed.get(ROUTE_87_JOIN_INDEX).getStartPoint();

			RoutingContext recalcCtx = buildContext(fe, config, useNative, readers);
			recalcCtx.previouslyCalculatedRoute = remaining;
			RouteCalcResult recalculated = fe.searchRoute(
					recalcCtx, start, entry.getEndPoint(), entry.getTransitPoint());
			Assert.assertTrue("Recalculated route failed for " + entry.getTestName(), recalculated.isCorrect());
			assertContinuous(recalculated.detailed, entry.getTestName());
		});
	}

	private interface RecalculationCheck {
		void verify(RoutePlannerFrontEnd fe, RoutingConfiguration config, TestEntry entry,
				BinaryMapIndexReader[] readers, boolean useNative, RouteCalcResult initial) throws Exception;
	}

	private void runRecalculationTest(String prefix, RecalculationCheck check) throws Exception {
		TestEntry entry = loadTestEntry(prefix);
		boolean useNative = isNative() && getNativeLibPath() != null && !entry.isIgnoreNative();
		if (useNative) {
			boolean old = NativeLibrary.loadOldLib(getNativeLibPath());
			nativeLibrary = new NativeLibrary();
			if (!old) {
				throw new UnsupportedOperationException("Not supported");
			}
		}

		List<BinaryMapIndexReader> readers = new ArrayList<>();
		List<RandomAccessFile> files = new ArrayList<>();
		try {
			Map<String, String> params = entry.getParams();
			if (params.containsKey("map")) {
				String mapPath = TEST_MAPS_DIR + params.get("map");
				RandomAccessFile mapRaf = new RandomAccessFile(mapPath, "r");
				files.add(mapRaf);
				readers.add(new BinaryMapIndexReader(mapRaf, new File(mapPath)));
				if (useNative) {
					initNativeMapFile(mapPath);
				}
			}
			RandomAccessFile archiveRaf = new RandomAccessFile(ARCHIVE_MAP, "r");
			files.add(archiveRaf);
			readers.add(new BinaryMapIndexReader(archiveRaf, new File(ARCHIVE_MAP)));
			if (useNative) {
				initNativeMapFile(ARCHIVE_MAP);
			}

			BinaryMapIndexReader[] readerArray = readers.toArray(new BinaryMapIndexReader[0]);
			RoutingConfiguration config = buildConfig(params);
			RoutePlannerFrontEnd fe = new RoutePlannerFrontEnd();
			fe.CALCULATE_MISSING_MAPS = false;

			RoutingContext initialCtx = buildContext(fe, config, useNative, readerArray);
			RouteCalcResult initial = fe.searchRoute(
					initialCtx, entry.getStartPoint(), entry.getEndPoint(), entry.getTransitPoint());
			Assert.assertTrue("Initial route failed for " + entry.getTestName(), initial.isCorrect());
			Assert.assertNotNull(initial.detailed);
			Assert.assertFalse("Initial route is empty for " + entry.getTestName(), initial.detailed.isEmpty());

			check.verify(fe, config, entry, readerArray, useNative, initial);
		} finally {
			for (BinaryMapIndexReader reader : readers) {
				reader.close();
			}
			for (RandomAccessFile file : files) {
				file.close();
			}
		}
	}

	private RoutingContext buildContext(RoutePlannerFrontEnd fe, RoutingConfiguration config,
			boolean useNative, BinaryMapIndexReader[] readerArray) {
		RoutingContext ctx = fe.buildRoutingContext(
				config, useNative ? nativeLibrary : null, readerArray, RouteCalculationMode.NORMAL);
		ctx.leftSideNavigation = false;
		return ctx;
	}

	private static RouteSegmentResult findJoinSegment(List<RouteSegmentResult> segments, float recalculateDistance) {
		float threshold = 0f;
		for (RouteSegmentResult seg : segments) {
			threshold += seg.getDistance();
			if (threshold > recalculateDistance) {
				return seg;
			}
		}
		return null;
	}

	private static void assertContinuous(List<RouteSegmentResult> segments, String testName) {
		Assert.assertNotNull(segments);
		Assert.assertFalse("Route is empty for " + testName, segments.isEmpty());
		RouteSegmentResult prev = null;
		for (int i = 0; i < segments.size(); i++) {
			RouteSegmentResult curr = segments.get(i);
			if (prev != null) {
				double gap = MapUtils.getDistance(prev.getEndPoint(), curr.getStartPoint());
				Assert.assertTrue(String.format(Locale.US,
						"Discontinuity of %.2f m between segment %d (%s) and %d (%s) in %s",
						gap, i - 1, formatEdge(prev), i, formatEdge(curr), testName),
						gap <= MAX_CONTINUITY_GAP_METERS);
			}
			prev = curr;
		}
	}

	private static RoutingConfiguration buildConfig(Map<String, String> params) {
		RoutingMemoryLimits memoryLimits = new RoutingMemoryLimits(
				RoutingConfiguration.DEFAULT_MEMORY_LIMIT * 3,
				RoutingConfiguration.DEFAULT_NATIVE_MEMORY_LIMIT);
		String vehicle = params.containsKey("vehicle") ? params.get("vehicle") : "car";
		RoutingConfiguration config = RoutingConfiguration.getDefault().build(vehicle, memoryLimits, params);
		if (params.containsKey("routeCalculationTime")) {
			config.routeCalculationTime = Long.parseLong(params.get("routeCalculationTime"));
		}
		if (params.containsKey("heuristicCoefficient")) {
			config.heuristicCoefficient = Float.parseFloat(params.get("heuristicCoefficient"));
		}
		return config;
	}

	private static TestEntry loadTestEntry(String prefix) throws IOException {
		InputStream stream = Objects.requireNonNull(
				RouteRecalculationTest.class.getResourceAsStream(TEST_ROUTING_JSON),
				"Missing resource " + TEST_ROUTING_JSON);
		Gson gson = new Gson();
		try (JsonReader reader = new JsonReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
			reader.beginArray();
			while (reader.hasNext()) {
				TestEntry entry = gson.fromJson(reader, TestEntry.class);
				if (!entry.isIgnore() && entry.getTestName() != null && entry.getTestName().startsWith(prefix)) {
					return entry;
				}
			}
		}
		throw new AssertionError("Test entry not found for prefix: " + prefix);
	}

	private static String formatEdge(RouteSegmentResult seg) {
		return seg.getObject().getId() + ":" + seg.getStartPointIndex() + "->" + seg.getEndPointIndex();
	}
}
