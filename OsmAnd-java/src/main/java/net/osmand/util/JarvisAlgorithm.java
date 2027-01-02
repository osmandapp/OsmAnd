package net.osmand.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import net.osmand.osm.edit.Node;

public class JarvisAlgorithm {

    private static final Comparator<Node> BY_LAT_LON =
            Comparator.comparingDouble(Node::getLatitude).thenComparingDouble(Node::getLongitude);

    public enum HullMethod {
        JARVIS,
        MONOTONE_CHAIN
    }

    public static List<Node> createConvexPolygon(List<Node> points, HullMethod method) {
        if (points == null || points.size() < 3) {
            return null;
        }
        List<Node> hull = method == HullMethod.JARVIS ? createJarvisHull(points) : createMonotoneChainHull(points);
        if (hull == null || hull.size() < 3) {
            return null;
        }
        hull.add(hull.get(0));
        return hull;
    }

    public static List<Node> expandPolygon(List<Node> polygon, int meters, HullMethod method) {
        if (polygon == null) {
            return null;
        }
        double radius = (double) meters / MapUtils.METERS_IN_DEGREE;
        List<Node> expanded = new ArrayList<>();
        for (Node p : polygon) {
            expanded.addAll(findPointsAroundPoint(p, radius, 16));
        }
        return createConvexPolygon(expanded, method);
    }

    private static List<Node> createJarvisHull(List<Node> points) {
        Node start = Collections.min(points, BY_LAT_LON);
        List<Node> hull = new ArrayList<>();
        Node current = start;
        do {
            if (hull.size() == points.size()) {
                return null;
            }
            hull.add(current);
            Node next = null;
            for (Node node : points) {
                if (!isSamePoint(node, current) && (next == null || isBetterNext(current, node, next))) {
                    next = node;
                }
            }
            if (next == null) {
                return null;
            }
            current = next;
        } while (!isSamePoint(current, start));
        return hull;
    }

    private static boolean isBetterNext(Node current, Node node, Node next) {
        double orientation = orientation(current, node, next);
        return orientation < 0 || orientation == 0 && distance(current, node) > distance(current, next);
    }

    private static List<Node> createMonotoneChainHull(List<Node> points) {
        List<Node> sorted = new ArrayList<>(points);
        sorted.sort(BY_LAT_LON);
        List<Node> hull = new ArrayList<>();
        addHalfHull(sorted, hull);
        Collections.reverse(sorted);
        addHalfHull(sorted, hull);
        return hull;
    }

    private static void addHalfHull(List<Node> sorted, List<Node> hull) {
        int start = hull.size();
        for (Node node : sorted) {
            while (hull.size() - start >= 2
                    && orientation(hull.get(hull.size() - 2), hull.get(hull.size() - 1), node) >= 0) {
                hull.remove(hull.size() - 1);
            }
            hull.add(node);
        }
        hull.remove(hull.size() - 1);
    }

    private static double orientation(Node p, Node q, Node r) {
        return (q.getLongitude() - p.getLongitude()) * (r.getLatitude() - q.getLatitude()) -
                (q.getLatitude() - p.getLatitude()) * (r.getLongitude() - q.getLongitude());
    }

    private static double distance(Node a, Node b) {
        return Math.hypot(a.getLatitude() - b.getLatitude(), a.getLongitude() - b.getLongitude());
    }

    private static boolean isSamePoint(Node a, Node b) {
        return BY_LAT_LON.compare(a, b) == 0;
    }

    private static List<Node> findPointsAroundPoint(Node node, double radius, int numPoints) {
        List<Node> points = new ArrayList<>();
        // Calculate the angle increment for each point
        double angleIncrement = 2 * Math.PI / numPoints;

        // Generate points around the center
        for (int i = 0; i < numPoints; i++) {
            double angle = i * angleIncrement;
            double x = node.getLatitude() + radius * Math.cos(angle);
            double y = node.getLongitude() + radius * Math.sin(angle);
            x = round(x);
            y = round(y);
            points.add(new Node(x, y, node.getId()));
        }
        return points;
    }

    private static double round(double d) {
        return Math.round( d * 100000.0) / 100000.0;
    }
}

