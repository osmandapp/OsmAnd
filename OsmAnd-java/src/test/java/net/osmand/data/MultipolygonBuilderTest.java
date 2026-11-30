package net.osmand.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import net.osmand.osm.edit.Node;
import net.osmand.osm.edit.Way;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MultipolygonBuilderTest {

	private long nodeId = 1;
	private long wayId = 1;

	// https://github.com/osmandapp/OsmAnd/issues/24314 (relation 6588846):
	// closed outer rings that touch in one node were merged into one figure-eight ring
	@Test
	public void testClosedOuterRingsTouchingInOneNodeStayApart() {
		Node shared = node(0, 0);
		Way left = way(shared, node(0, -1), node(1, -1), node(1, 0), shared);
		Way right = way(shared, node(0, 1), node(-1, 1), node(-1, 0), shared);

		Multipolygon mp = new MultipolygonBuilder().addOuterWay(left).addOuterWay(right).build();

		assertEquals(2, mp.countOuterPolygons());
		assertFalse(mp.hasOpenedPolygons());
		Set<List<Node>> borders = new HashSet<>();
		for (Ring r : mp.getOuterRings()) {
			borders.add(r.getBorder());
		}
		assertEquals(new HashSet<>(Arrays.asList(left.getNodes(), right.getNodes())), borders);
	}

	@Test
	public void testOpenWayDoesNotMergeIntoClosedRing() {
		Node shared = node(0, 0);
		Way closed = way(shared, node(0, 1), node(1, 1), shared);
		Node end = node(-1, -1);
		Way open1 = way(shared, node(0, -1), end);
		Way open2 = way(end, node(-1, 0), shared);

		Multipolygon mp = new MultipolygonBuilder().addOuterWay(closed).addOuterWay(open1).addOuterWay(open2).build();

		assertEquals(2, mp.countOuterPolygons());
		assertFalse(mp.hasOpenedPolygons());
	}

	private Node node(double lat, double lon) {
		return new Node(lat, lon, nodeId++);
	}

	private Way way(Node... nodes) {
		Way w = new Way(wayId++);
		for (Node n : nodes) {
			w.addNode(n);
		}
		return w;
	}
}
