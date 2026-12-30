package net.osmand.router.junction;

import net.osmand.binary.BinaryMapIndexReader;
import net.osmand.binary.RouteDataObject;
import net.osmand.data.QuadRect;
import net.osmand.router.RoutePlannerFrontEnd;
import net.osmand.router.RoutingConfiguration;
import net.osmand.router.RoutingConfiguration.RoutingMemoryLimits;
import net.osmand.router.RoutingContext;
import net.osmand.router.junction.Junction.Branch;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * The roads of {@code Routing_test_87_car_short_way_with_srtm.obf} of the routing tests, around Albertville, read
 * with the pedestrian profile as the app does.
 */
class JunctionTestRoads implements RoadNetwork.Source, Closeable {

	private static final File MAP = new File("src/test/resources/routing/Routing_test_87_car_short_way_with_srtm.obf");

	private final BinaryMapIndexReader reader;

	JunctionTestRoads() throws IOException {
		reader = new BinaryMapIndexReader(new RandomAccessFile(MAP, "r"), MAP);
	}

	static List<String> names(List<Branch> branches) {
		List<String> names = new ArrayList<>();
		for (Branch b : branches) {
			names.add(b.getName());
		}
		return names;
	}

	@Override
	public RoutingContext createContext(QuadRect bbox) {
		RoutingConfiguration config = RoutingConfiguration.getDefault().build("pedestrian",
				new RoutingMemoryLimits(30, 30), new HashMap<>());
		return new RoutePlannerFrontEnd().buildRoutingContext(config, null, new BinaryMapIndexReader[] {reader});
	}

	@Override
	public boolean keepServiceRoad(RouteDataObject road) {
		return false;
	}

	@Override
	public String getName(RouteDataObject road) {
		return road.getName();
	}

	@Override
	public String getRef(RouteDataObject road) {
		return road.getRef("", false, false);
	}

	@Override
	public void close() throws IOException {
		reader.close();
	}
}
