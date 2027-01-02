package net.osmand.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import net.osmand.osm.edit.Node;
import net.osmand.osm.edit.Relation;
import net.osmand.osm.edit.Way;

import org.junit.Test;

import java.util.ArrayList;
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
		assertBorders(mp.getOuterRings(), left, right);
	}

	// shape of relation 6588846: a long block touched by two closed rings, one at its first node,
	// one at a middle node; each ring keeps its own nodes and direction
	@Test
	public void testThreeTouchingClosedRingsKeepDirection() {
		Node end = node(0, 0);
		Node middle = node(0, 2);
		Way block = way(end, node(0, 1), middle, node(0, 3), node(1, 3), node(1, 0), end);
		Way north = way(middle, node(-1, 1.5), node(-1, 2.5), middle);
		Way south = way(end, node(-1, 0), node(-1, -1), node(0, -1), end);

		Multipolygon mp = new MultipolygonBuilder().addOuterWay(block).addOuterWay(north).addOuterWay(south).build();

		assertEquals(3, mp.countOuterPolygons());
		assertFalse(mp.hasOpenedPolygons());
		assertBorders(mp.getOuterRings(), block, north, south);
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

	@Test
	public void testClosedRingDoesNotMergeIntoRingClosedFromPieces() {
		Node shared = node(0, 0);
		Node end = node(-1, -1);
		Way open1 = way(shared, node(0, -1), end);
		Way open2 = way(end, node(-1, 0), shared);
		Way closed = way(shared, node(0, 1), node(1, 1), shared);

		Multipolygon mp = new MultipolygonBuilder().addOuterWay(open1).addOuterWay(open2).addOuterWay(closed).build();

		assertEquals(2, mp.countOuterPolygons());
		assertFalse(mp.hasOpenedPolygons());
		assertTrue(bordersOf(mp.getOuterRings()).contains(closed.getNodes()));
	}

	@Test
	public void testInnerRingsTouchingInOneNodeStayApart() {
		Way outer = way(node(-10, -10), node(-10, 10), node(10, 10), node(10, -10));
		outer.addNode(outer.getNodes().get(0));
		Node shared = node(0, 0);
		Way inner1 = way(shared, node(0, -1), node(1, -1), node(1, 0), shared);
		Way inner2 = way(shared, node(0, 1), node(-1, 1), node(-1, 0), shared);

		Multipolygon mp = new MultipolygonBuilder().addOuterWay(outer).addInnerWay(inner1).addInnerWay(inner2).build();

		assertEquals(1, mp.countOuterPolygons());
		assertEquals(2, mp.getInnerRings().size());
		assertBorders(mp.getInnerRings(), inner1, inner2);
	}

	// ways without node ids are joined by coordinates
	@Test
	public void testTouchingClosedRingsWithoutNodeIds() {
		Node shared = new Node(0, 0, -1);
		Way left = way(shared, new Node(0, -1, -1), new Node(1, -1, -1), new Node(1, 0, -1), shared);
		Way right = way(shared, new Node(0, 1, -1), new Node(-1, 1, -1), new Node(-1, 0, -1), shared);

		Multipolygon mp = new MultipolygonBuilder().addOuterWay(left).addOuterWay(right).build();

		assertEquals(2, mp.countOuterPolygons());
		assertFalse(mp.hasOpenedPolygons());
	}

	// a closed way a-b-a has no area; it is still glued to the way it touches
	@Test
	public void testClosedWayWithoutAreaIsMerged() {
		Node a = node(0, 0);
		Node b = node(2, 2);
		Way open1 = way(a, node(0, 1), b);
		Way open2 = way(b, node(1, 0), a);
		Way spike = way(a, node(-1, -1), a);

		Multipolygon mp = new MultipolygonBuilder().addOuterWay(open1).addOuterWay(spike).addOuterWay(open2).build();

		assertEquals(1, mp.countOuterPolygons());
		assertFalse(mp.hasOpenedPolygons());
	}

	// the map generator writes each outer ring of splitPerOuterRing() as its own object
	@Test
	public void testSplitPerOuterRingKeepsTouchingRingsApart() {
		Node shared = node(0, 0);
		Way left = way(shared, node(0, -1), node(1, -1), node(1, 0), shared);
		Way right = way(shared, node(0, 1), node(-1, 1), node(-1, 0), shared);

		List<Multipolygon> split = new MultipolygonBuilder().addOuterWay(left).addOuterWay(right).splitPerOuterRing(null);

		assertEquals(2, split.size());
		List<Ring> outers = new ArrayList<>();
		for (Multipolygon mp : split) {
			assertEquals(1, mp.countOuterPolygons());
			assertFalse(mp.hasOpenedPolygons());
			outers.addAll(mp.getOuterRings());
		}
		assertBorders(outers, left, right);
	}

	// https://github.com/osmandapp/OsmAnd-Issues/issues/3511 (relation 21238954):
	// all 152 climbing routes have the same coordinates
	@Test
	public void testClimbingRoutesAtOnePointMakeOneCircle() throws Exception {
		for (String type : new String[] {"area", "crag"}) {
			List<Node> nodes = new ArrayList<>();
			for (int i = 0; i < 152; i++) {
				nodes.add(node(46.0842840, 5.3866226));
			}

			List<Multipolygon> polygons = climbing(type, nodes).splitPerOuterRing(null);

			assertEquals(1, polygons.size());
			assertTrue(polygons.get(0).areRingsComplete());
			assertTrue(polygons.get(0).getOuterRings().get(0).getBorder().size() <= 17);
			assertTrue(polygons.get(0).containsPoint(46.0842840, 5.3866226));
		}
	}

	@Test
	public void testClimbingWithTwoRoutesHasNoArea() throws Exception {
		List<Node> nodes = new ArrayList<>(List.of(node(46.084, 5.386), node(46.085, 5.387)));

		assertTrue(climbing("crag", nodes).getOuterWays().isEmpty());
	}

	private MultipolygonBuilder climbing(String type, List<Node> nodes) throws Exception {
		Relation relation = new Relation(1);
		relation.putTag("climbing", type);
		MultipolygonBuilder builder = new MultipolygonBuilder();
		builder.createClimbingOuterWay(relation, nodes);
		return builder;
	}

	private void assertBorders(List<Ring> rings, Way... ways) {
		Set<List<Node>> expected = new HashSet<>();
		for (Way w : ways) {
			expected.add(w.getNodes());
		}
		assertEquals(expected, bordersOf(rings));
	}

	private Set<List<Node>> bordersOf(List<Ring> rings) {
		Set<List<Node>> borders = new HashSet<>();
		for (Ring r : rings) {
			borders.add(r.getBorder());
		}
		return borders;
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
