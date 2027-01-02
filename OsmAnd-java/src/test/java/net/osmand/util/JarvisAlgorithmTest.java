package net.osmand.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import net.osmand.osm.edit.Node;
import net.osmand.util.JarvisAlgorithm.HullMethod;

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
		for (HullMethod method : HullMethod.values()) {
			List<Node> hull = JarvisAlgorithm.createConvexPolygon(Arrays.asList(
					node(0, 0), node(0, 0), node(0, 1), node(0, 2), node(2, 2), node(2, 2),
					node(2, 0), node(1, 0), node(1, 1), node(0, 0)), method);
			assertClosedConvexRing(method, hull);
			assertEquals(method.name(), 5, hull.size());
		}
	}

	@Test
	public void noHullWithoutArea() {
		for (HullMethod method : HullMethod.values()) {
			String name = method.name();
			assertNull(name, JarvisAlgorithm.createConvexPolygon(null, method));
			assertNull(name, JarvisAlgorithm.createConvexPolygon(Arrays.asList(node(0, 0), node(1, 1)), method));
			assertNull(name, JarvisAlgorithm.createConvexPolygon(Collections.nCopies(5, node(1, 1)), method));
			assertNull(name, JarvisAlgorithm.createConvexPolygon(
					Arrays.asList(node(0, 0), node(1, 1), node(2, 2)), method));
		}
	}

	@Test
	public void expandSamePointsToCircle() {
		for (HullMethod method : HullMethod.values()) {
			List<Node> ring = JarvisAlgorithm.expandPolygon(Collections.nCopies(152, node(LAT, LON)), 50, method);
			assertClosedConvexRing(method, ring);
			assertTrue(method.name(), ring.size() <= 17);
			assertContains(method, ring, node(LAT, LON));
		}
	}

	@Test
	public void expandRandomPoints() {
		Random random = new Random(1);
		for (int i = 0; i < 5000; i++) {
			List<Node> nodes = randomNodes(random);
			int meters = i % 2 == 0 ? 10 : 50;
			for (HullMethod method : HullMethod.values()) {
				List<Node> ring = JarvisAlgorithm.expandPolygon(nodes, meters, method);
				assertClosedConvexRing(method, ring);
				for (Node node : nodes) {
					assertContains(method, ring, node);
				}
			}
		}
	}

	@Test
	public void methodsGiveTheSameRing() {
		Random random = new Random(2);
		for (int i = 0; i < 5000; i++) {
			List<Node> nodes = randomNodes(random);
			assertEquals(coordinates(JarvisAlgorithm.expandPolygon(nodes, 50, HullMethod.JARVIS)),
					coordinates(JarvisAlgorithm.expandPolygon(nodes, 50, HullMethod.MONOTONE_CHAIN)));
		}
	}

	private static List<Node> randomNodes(Random random) {
		double spread = (1 + random.nextInt(500)) / MapUtils.METERS_IN_DEGREE;
		List<Node> nodes = new ArrayList<>();
		int count = 1 + random.nextInt(20);
		for (int i = 0; i < count; i++) {
			nodes.add(node(LAT + random.nextDouble() * spread, LON + random.nextDouble() * spread));
		}
		nodes.add(nodes.get(0));
		return nodes;
	}

	private static List<List<Double>> coordinates(List<Node> ring) {
		List<List<Double>> result = new ArrayList<>();
		for (Node node : ring) {
			result.add(Arrays.asList(node.getLatitude(), node.getLongitude()));
		}
		return result;
	}

	private static Node node(double lat, double lon) {
		return new Node(lat, lon, 1);
	}

	private static void assertClosedConvexRing(HullMethod method, List<Node> ring) {
		assertNotNull(method.name(), ring);
		int size = ring.size() - 1;
		assertTrue(method.name(), size >= 3);
		assertSame(method.name(), ring.get(0), ring.get(size));
		Set<List<Double>> unique = new HashSet<>();
		for (int i = 0; i < size; i++) {
			unique.add(Arrays.asList(ring.get(i).getLatitude(), ring.get(i).getLongitude()));
			assertTrue(method.name(), cross(ring.get(i), ring.get(i + 1), ring.get((i + 2) % size)) < 0);
		}
		assertEquals(method.name(), size, unique.size());
	}

	private static void assertContains(HullMethod method, List<Node> ring, Node node) {
		for (int i = 0; i < ring.size() - 1; i++) {
			assertTrue(method.name(), cross(ring.get(i), ring.get(i + 1), node) < 0);
		}
	}

	private static double cross(Node a, Node b, Node c) {
		return (b.getLongitude() - a.getLongitude()) * (c.getLatitude() - a.getLatitude())
				- (b.getLatitude() - a.getLatitude()) * (c.getLongitude() - a.getLongitude());
	}
}
