package net.osmand.binary;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * OSM relation type=connectivity: lanes of the road "from" connected to lanes of the road "to".
 * Lanes are numbered from left to right in the direction of travel, starting from 1.
 */
public class LaneConnectivity {

	public final long toWay;
	private final Map<Integer, Set<Integer>> toLanesByFromLane = new TreeMap<>();

	/**
	 * @param lanes value of the tag connectivity, "1:1|2:2,(3)"
	 */
	public LaneConnectivity(long toWay, String lanes) {
		this.toWay = toWay;
		for (String connection : lanes.replaceAll("[()\\s]", "").split("\\|")) {
			String[] fromTo = connection.split(":");
			if (fromTo.length != 2) {
				throw new IllegalArgumentException("Wrong lane connectivity: " + lanes);
			}
			Set<Integer> toLanes = toLanesByFromLane.computeIfAbsent(Integer.parseInt(fromTo[0]), k -> new TreeSet<>());
			for (String toLane : fromTo[1].split(",")) {
				toLanes.add(Integer.parseInt(toLane));
			}
		}
	}

	public Set<Integer> getFromLanes(Set<Integer> toLanes) {
		Set<Integer> fromLanes = new TreeSet<>();
		for (Map.Entry<Integer, Set<Integer>> e : toLanesByFromLane.entrySet()) {
			for (int toLane : e.getValue()) {
				if (toLanes.contains(toLane)) {
					fromLanes.add(e.getKey());
				}
			}
		}
		return fromLanes;
	}

	public boolean fitsLanes(int fromCount, int toCount) {
		for (Map.Entry<Integer, Set<Integer>> e : toLanesByFromLane.entrySet()) {
			if (e.getKey() > fromCount) {
				return false;
			}
			for (int toLane : e.getValue()) {
				if (toLane > toCount) {
					return false;
				}
			}
		}
		return true;
	}
}
