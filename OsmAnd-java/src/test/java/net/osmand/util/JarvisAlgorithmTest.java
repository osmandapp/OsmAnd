package net.osmand.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import net.osmand.osm.edit.Node;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public class JarvisAlgorithmTest {

	private static final double LAT = 46.0842840;
	private static final double LON = 5.3866226;

	@Test
	public void hullSkipsInnerCollinearAndRepeatedPoints() {
		List<Node> hull = JarvisAlgorithm.createConvexPolygon(Arrays.asList(
				node(0, 0), node(0, 0), node(0, 1), node(0, 2), node(2, 2), node(2, 2),
				node(2, 0), node(1, 0), node(1, 1), node(0, 0)));
		assertClosedConvexRing(hull);
		assertEquals(5, hull.size());
	}

	@Test
	public void noHullWithoutArea() {
		assertNull(JarvisAlgorithm.createConvexPolygon(null));
		assertNull(JarvisAlgorithm.createConvexPolygon(Arrays.asList(node(0, 0), node(1, 1))));
		assertNull(JarvisAlgorithm.createConvexPolygon(Collections.nCopies(5, node(1, 1))));
		assertNull(JarvisAlgorithm.createConvexPolygon(Arrays.asList(node(0, 0), node(1, 1), node(2, 2))));
	}

	@Test
	public void expandSamePointsToCircle() {
		List<Node> ring = JarvisAlgorithm.expandPolygon(Collections.nCopies(152, node(LAT, LON)), 50);
		assertClosedConvexRing(ring);
		assertTrue(ring.size() <= 17);
		assertContains(ring, node(LAT, LON));
	}

	@Test
	public void expandRandomPoints() {
		Random random = new Random(1);
		for (int i = 0; i < 5000; i++) {
			double spread = (1 + random.nextInt(500)) / MapUtils.METERS_IN_DEGREE;
			List<Node> nodes = new ArrayList<>();
			int count = 1 + random.nextInt(20);
			for (int k = 0; k < count; k++) {
				nodes.add(node(LAT + random.nextDouble() * spread, LON + random.nextDouble() * spread));
			}
			nodes.add(nodes.get(0));
			List<Node> ring = JarvisAlgorithm.expandPolygon(nodes, i % 2 == 0 ? 10 : 50);
			assertClosedConvexRing(ring);
			for (Node node : nodes) {
				assertContains(ring, node);
			}
		}
	}

	private static Node node(double lat, double lon) {
		return new Node(lat, lon, 1);
	}

	private static void assertClosedConvexRing(List<Node> ring) {
		assertNotNull(ring);
		int size = ring.size() - 1;
		assertTrue(size >= 3);
		assertSame(ring.get(0), ring.get(size));
		Set<List<Double>> unique = new HashSet<>();
		for (int i = 0; i < size; i++) {
			unique.add(Arrays.asList(ring.get(i).getLatitude(), ring.get(i).getLongitude()));
			assertTrue(cross(ring.get(i), ring.get(i + 1), ring.get((i + 2) % size)) < 0);
		}
		assertEquals(size, unique.size());
	}

	private static void assertContains(List<Node> ring, Node node) {
		for (int i = 0; i < ring.size() - 1; i++) {
			assertTrue(cross(ring.get(i), ring.get(i + 1), node) < 0);
		}
	}

	private static double cross(Node a, Node b, Node c) {
		return (b.getLongitude() - a.getLongitude()) * (c.getLatitude() - a.getLatitude())
				- (b.getLatitude() - a.getLatitude()) * (c.getLongitude() - a.getLongitude());
	}
}
