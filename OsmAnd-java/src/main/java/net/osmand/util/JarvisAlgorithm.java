package net.osmand.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import net.osmand.osm.edit.Node;

public class JarvisAlgorithm {

    public static List<Node> createConvexPolygon(List<Node> points) {
        if (points == null || points.size() < 3) {
            return null;
        }
        List<Node> sorted = new ArrayList<>(points);
        sorted.sort(Comparator.comparingDouble(Node::getLatitude).thenComparingDouble(Node::getLongitude));
        List<Node> hull = new ArrayList<>();
        addHalfHull(sorted, hull);
        Collections.reverse(sorted);
        addHalfHull(sorted, hull);
        if (hull.size() < 3) {
            return null;
        }
        hull.add(hull.get(0));
        return hull;
    }

    public static List<Node> expandPolygon(List<Node> polygon, int meters) {
        if (polygon == null) {
            return null;
        }
        double radius = (double) meters / MapUtils.METERS_IN_DEGREE;
        List<Node> expanded = new ArrayList<>();
        for (Node p : polygon) {
            expanded.addAll(findPointsAroundPoint(p, radius, 16));
        }
        return createConvexPolygon(expanded);
    }

    private static void addHalfHull(List<Node> sorted, List<Node> hull) {
        int start = hull.size();
        for (Node node : sorted) {
            while (hull.size() - start >= 2
                    && !isConvexTurn(hull.get(hull.size() - 2), hull.get(hull.size() - 1), node)) {
                hull.remove(hull.size() - 1);
            }
            hull.add(node);
        }
        hull.remove(hull.size() - 1);
    }

    private static boolean isConvexTurn(Node p, Node q, Node r) {
        return (q.getLongitude() - p.getLongitude()) * (r.getLatitude() - q.getLatitude())
                < (q.getLatitude() - p.getLatitude()) * (r.getLongitude() - q.getLongitude());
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

