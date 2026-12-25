package net.osmand.router;

import static net.osmand.util.RouterUtilTest.getNativeLibPath;
import static net.osmand.util.RouterUtilTest.getRoadId;
import static net.osmand.util.RouterUtilTest.getRoadStartPoint;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import org.apache.commons.logging.Log;
import org.junit.After;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.osmand.NativeLibrary;
import net.osmand.PlatformUtil;
import net.osmand.binary.BinaryMapIndexReader;
import net.osmand.binary.ObfConstants;
import net.osmand.router.RoutingConfiguration.RoutingMemoryLimits;
import net.osmand.util.Algorithms;

/**
 * Created by yurkiss on 04.03.16.
 */

@RunWith(Parameterized.class)
public class RouteResultPreparationTest {
    
    private final TestEntry te;
    private static RoutePlannerFrontEnd fe;
    private static RoutingContext ctx;
    private NativeLibrary nativeLibrary;
    private String nativeMapFile;
    

    protected Log log = PlatformUtil.getLog(RouteResultPreparationTest.class);

    public RouteResultPreparationTest(String name, TestEntry te) {
        this.te = te;
    }
    
    boolean isNative() {
        return false;
    }

    @After
    public void closeNativeMapFile() {
        // native keeps opened files for the whole JVM, and routing of later tests would read roads from them
        if (nativeMapFile != null) {
            nativeLibrary.closeMapFile(nativeMapFile);
            nativeMapFile = null;
        }
    }
    
    @BeforeClass
    public static void setUp() throws Exception {
        RouteResultPreparation.PRINT_TO_CONSOLE_ROUTE_INFORMATION_TO_TEST = true;

    }

    @Parameterized.Parameters(name = "{index}: {0}")
    public static Collection<Object[]> data() throws IOException {
        String fileName = "/test_turn_lanes.json";
        Reader reader = new InputStreamReader(Objects.requireNonNull(RouteResultPreparationTest.class.getResourceAsStream(fileName)));
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        TestEntry[] testEntries = gson.fromJson(reader, TestEntry[].class);
        ArrayList<Object[]> twoDArray = new ArrayList<>();
        for (TestEntry testEntry : testEntries) {
            if (testEntry.isIgnore()) {
                continue;
            }
            twoDArray.add(new Object[]{testEntry.getTestName(), testEntry});
        }
        reader.close();
        return twoDArray;

    }

    @Test
    public void testLanes() throws Exception {
        boolean useNative = isNative() && getNativeLibPath() != null && !te.isIgnoreNative();
        if (useNative) {
            boolean old = NativeLibrary.loadOldLib(getNativeLibPath());
            nativeLibrary = new NativeLibrary();
            if (!old) {
                //throw new UnsupportedOperationException("Not supported");
                useNative = false;
            }
        }
        
        Map<String, String> params = te.getParams();
        if (params == null) {
            params = new HashMap<>();
        }
        // a case can bring its own small map instead of growing the shared one
        String fileName = params.containsKey("map") ? "src/test/resources/turn_lanes/" + params.get("map")
                : "src/test/resources/Turn_lanes_test.obf";
        File fl = new File(fileName);
    
        RandomAccessFile raf = new RandomAccessFile(fl, "r");
        fe = new RoutePlannerFrontEnd();
        RoutingConfiguration.Builder builder = RoutingConfiguration.getDefault();
        if (useNative) {
            nativeMapFile = fl.getAbsolutePath();
            Objects.requireNonNull(nativeLibrary).initMapFile(nativeMapFile, true);
        }
        params.put("car", "true");
        RoutingMemoryLimits memoryLimit = new RoutingMemoryLimits(
                RoutingConfiguration.DEFAULT_MEMORY_LIMIT * 3,
                RoutingConfiguration.DEFAULT_NATIVE_MEMORY_LIMIT
        );
        RoutingConfiguration config = builder.build(params.containsKey("vehicle") ? params.get("vehicle") : "car", memoryLimit, params);
        BinaryMapIndexReader[] binaryMapIndexReaders = {new BinaryMapIndexReader(raf, fl)};
        
        if (useNative) {
            ctx = fe.buildRoutingContext(config, nativeLibrary, binaryMapIndexReaders,
                    RoutePlannerFrontEnd.RouteCalculationMode.NORMAL);
            ctx.requestNativePrepareResult = true;
        } else {
            ctx = fe.buildRoutingContext(config, null, binaryMapIndexReaders,
                    RoutePlannerFrontEnd.RouteCalculationMode.NORMAL);
        }
        ctx.leftSideNavigation = false;
        
        List<RouteSegmentResult> routeSegments = fe.searchRoute(ctx, te.getStartPoint(), te.getEndPoint(), null).detailed;
        Set<String> reachedSegmentsWithStartPoint = new TreeSet<>();
        Map<Long, RouteSegmentResult> reachedSegments = new HashMap<>();
        Set<Long> checkedSegments = new TreeSet<>();
        Set<String> checkedStreetNames = new TreeSet<>();
        Assert.assertNotNull(routeSegments);
        int prevSegment = -1;
        for (int i = 0; i <= routeSegments.size(); i++) {
            if (i == routeSegments.size() || routeSegments.get(i).getTurnType() != null) {
                if (prevSegment >= 0) {
                    RouteSegmentResult segment = routeSegments.get(prevSegment);
                    String lanes = getLanesString(segment);
                    String turn = segment.getTurnType().toXmlString();
                    String turnLanes = turn + ":" + lanes;
                    String name = segment.getDescription(false);
                    boolean skipToSpeak = segment.getTurnType().isSkipToSpeak();
                    if (skipToSpeak) {
                        turnLanes = "[MUTE] " + turnLanes;
                    }
                    long segmentId = ObfConstants.getOsmObjectId(segment.getObject());
                    String expectedResult = null;
                    int startPoint = -1;
                    for (Entry<String, String> er : te.getExpectedResults().entrySet()) {
                        String roadInfo = er.getKey();
                        long id = getRoadId(roadInfo);
                        if (id == segmentId) {
                            expectedResult = er.getValue();
                            startPoint = getRoadStartPoint(roadInfo);
                        }
                    }
                    
                    if (expectedResult != null) {
                        if (startPoint < 0 || (startPoint >= 0 && segment.getStartPointIndex() == startPoint)) {
                             if (!Algorithms.objectEquals(expectedResult, turnLanes)
                                    && !Algorithms.objectEquals(expectedResult, lanes)
                                    && !Algorithms.objectEquals(expectedResult, turn)) {
                                Assert.assertEquals("Segment " + segmentId, expectedResult, turnLanes);
                            }
                        }
                    }
                    
                    if (te.getExpectedStreetNames() != null
                            && te.getExpectedStreetNames().containsKey(String.valueOf(segmentId))) {
                        String streetName = segment.getStreetName("", false, routeSegments, prevSegment);
                        Assert.assertEquals("Street name of turn at segment " + segmentId,
                                te.getExpectedStreetNames().get(String.valueOf(segmentId)), streetName);
                        checkedStreetNames.add(String.valueOf(segmentId));
                    }

                    System.out.println("segmentId: " + segmentId + " description: " + name
                            + " street: " + segment.getStreetName("", false, routeSegments, prevSegment));
                }
                prevSegment = i;
                if (i < routeSegments.size()) {
                    checkedSegments.add(ObfConstants.getOsmObjectId(routeSegments.get(i).getObject()));
                }
            }
            if (i < routeSegments.size()) {
				Long id = ObfConstants.getOsmObjectId(routeSegments.get(i).getObject());
                int startPoint = routeSegments.get(i).getStartPointIndex();
                reachedSegmentsWithStartPoint.add(id + ":" + startPoint);
                reachedSegments.put(id, routeSegments.get(i));
            }
        }
        for (Entry<String, String> er : te.getExpectedResults().entrySet()) {
            String roadInfo = er.getKey();
            long id = getRoadId(roadInfo);
            int startPoint = getRoadStartPoint(roadInfo);

            Assert.assertTrue(
                    "Segment " + roadInfo + " was not reached in " + reachedSegmentsWithStartPoint,
                    startPoint == -1 ? reachedSegments.containsKey(id) : reachedSegmentsWithStartPoint.contains(roadInfo));

            if (!checkedSegments.contains(id)) {
                String expectedResult = er.getValue();
                if (!Algorithms.isEmpty(expectedResult)) {
                    Assert.assertEquals("Segment " + id, expectedResult, "NULL");
                }
            }
        }
        if (te.getExpectedStreetNames() != null) {
            for (String id : te.getExpectedStreetNames().keySet()) {
                Assert.assertTrue("Segment " + id + " has no turn in " + checkedSegments, checkedStreetNames.contains(id));
            }
        }
        if (te.getExpectedExits() != null) {
            for (Entry<String, String> exit : te.getExpectedExits().entrySet()) {
                long id = getRoadId(exit.getKey());
                Assert.assertTrue(reachedSegments.containsKey(id));

                String expectedRef = exit.getValue();
                boolean hasExitInfo = reachedSegments.get(id).hasExitInfo();

                if (Algorithms.isEmpty(expectedRef)) {
	                Assert.assertFalse(hasExitInfo);
                } else {
                    String actualRef = reachedSegments.get(id).getObject().getExitRef();
                    Assert.assertTrue(hasExitInfo && expectedRef.equals(actualRef));
                }
            }
        }
    }


    private String getLanesString(RouteSegmentResult segment) {
        final int[] lns = segment.getTurnType().getLanes();
        // native gives an empty array where Java gives null: both mean "no lanes"
        if (lns != null && lns.length > 0) {
        	return TurnType.lanesToString(lns);
        }
        return null;
    }

}
