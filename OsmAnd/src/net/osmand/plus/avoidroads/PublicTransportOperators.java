package net.osmand.plus.avoidroads;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;

import net.osmand.PlatformUtil;
import net.osmand.data.LatLon;
import net.osmand.data.QuadRect;
import net.osmand.data.TransportRoute;
import net.osmand.data.TransportStop;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.router.TransportRoutePlanner.TransportRouteResultSegment;
import net.osmand.router.TransportRouteResult;
import net.osmand.router.TransportRoutingConfiguration;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;

import org.apache.commons.logging.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Operators of public transport lines around the route, to avoid all lines of an operator (OsmAnd#27090).
 * Stored per profile as operator names separated by new lines,
 * {@link TransportRoutingConfiguration#NO_OPERATOR} stands for lines without operator.
 */
public class PublicTransportOperators {

	private static final Log LOG = PlatformUtil.getLog(PublicTransportOperators.class);

	private static final int SEARCH_RADIUS_METERS = 1500;
	private static final List<String> TYPE_ORDER = Arrays.asList("subway", "train", "light_rail", "monorail",
			"tram", "trolleybus", "bus", "share_taxi", "funicular", "ferry");

	public static class OperatorLines {
		public final String key;
		public final String name;
		// type -> refs
		final Map<String, Set<String>> lines = new TreeMap<>(Comparator.comparingInt(PublicTransportOperators::typeOrder)
				.thenComparing(Comparator.naturalOrder()));

		OperatorLines(@NonNull String key, @NonNull String name) {
			this.key = key;
			this.name = name;
		}

		public int getLinesCount() {
			int count = 0;
			for (Set<String> refs : lines.values()) {
				count += refs.size();
			}
			return count;
		}
	}

	private final OsmandApplication app;

	public PublicTransportOperators(@NonNull OsmandApplication app) {
		this.app = app;
	}

	/** Letter case is ignored as in the planner: the same operator can have different spellings in different areas. "abc", "Abc", "ABC" */
	@NonNull
	private static String getKey(@NonNull String operatorName) {
		return operatorName.trim().toLowerCase(Locale.ROOT);
	}

	/** @return key -> operator name as it is written in the map */
	@NonNull
	public static Map<String, String> filterUniqueOperators(@NonNull List<String> operators) {
		Map<String, String> result = new LinkedHashMap<>();
		for (String operatorName : operators) {
			if (!Algorithms.isEmpty(operatorName.trim())) {
				result.putIfAbsent(getKey(operatorName), operatorName.trim());
			}
		}
		return result;
	}

	@NonNull
	public Map<String, String> getAvoided(@NonNull ApplicationMode mode) {
		return filterUniqueOperators(Arrays.asList(app.getSettings().PT_AVOID_OPERATORS.getModeValue(mode).split("\n")));
	}

	@NonNull
	public String getName(@NonNull String operatorName) {
		return TransportRoutingConfiguration.NO_OPERATOR.equals(operatorName) ? app.getString(R.string.pt_no_operator) : operatorName;
	}

	/** "Metro de Madrid, Renfe" or null when nothing is avoided */
	public String getAvoidedSummary(@NonNull ApplicationMode mode) {
		List<String> names = new ArrayList<>();
		for (String operatorName : getAvoided(mode).values()) {
			names.add(getName(operatorName));
		}
		return names.isEmpty() ? null : String.join(", ", names);
	}

	public void setAvoided(@NonNull ApplicationMode mode, @NonNull Map<String, String> operators) {
		app.getSettings().PT_AVOID_OPERATORS.setModeValue(mode, String.join("\n", operators.values()));
	}

	/**
	 * Lines with stops near the start and the destination plus lines of the calculated routes, grouped by operator.
	 * The biggest operators come first, "No operator" is the last.
	 */
	@WorkerThread
	@NonNull
	public List<OperatorLines> collect(@NonNull List<LatLon> points) {
		Map<Long, TransportRoute> routes = new TreeMap<>();
		for (LatLon point : points) {
			QuadRect bbox = MapUtils.calculateLatLonBbox(point.getLatitude(), point.getLongitude(), SEARCH_RADIUS_METERS);
			try {
				List<TransportStop> stops = app.getResourceManager().searchTransportSync(bbox.top, bbox.left, bbox.bottom, bbox.right, null);
				for (TransportStop stop : stops) {
					for (TransportRoute route : app.getResourceManager().getRoutesForStop(stop)) {
						routes.put(route.getId(), route);
					}
				}
			} catch (IOException e) {
				LOG.error(e);
			}
		}
		List<TransportRouteResult> results = app.getTransportRoutingHelper().getRoutes();
		if (results != null) {
			for (TransportRouteResult result : results) {
				for (TransportRouteResultSegment segment : result.getSegments()) {
					routes.put(segment.route.getId(), segment.route);
				}
			}
		}

		Map<String, OperatorLines> operators = new TreeMap<>();
		OperatorLines noOperator = null;
		for (TransportRoute route : routes.values()) {
			String operator = route.getOperator() == null ? "" : route.getOperator().trim();
			OperatorLines item;
			if (operator.isEmpty()) {
				if (noOperator == null) {
					noOperator = new OperatorLines(TransportRoutingConfiguration.NO_OPERATOR, TransportRoutingConfiguration.NO_OPERATOR);
				}
				item = noOperator;
			} else {
				String key = getKey(operator);
				item = operators.get(key);
				if (item == null) {
					item = new OperatorLines(key, operator);
					operators.put(key, item);
				}
			}
			String ref = !Algorithms.isEmpty(route.getRef()) ? route.getRef() : route.getName();
			if (!Algorithms.isEmpty(ref)) {
				String type = Algorithms.isEmpty(route.getType()) ? "bus" : route.getType();
				Set<String> refs = item.lines.get(type);
				if (refs == null) {
					refs = new TreeSet<>(PublicTransportOperators::compareRefs);
					item.lines.put(type, refs);
				}
				refs.add(ref.trim());
			}
		}
		List<OperatorLines> result = new ArrayList<>(operators.values());
		result.sort((o1, o2) -> Integer.compare(o2.getLinesCount(), o1.getLinesCount()));
		if (noOperator != null) {
			result.add(noOperator);
		}
		return result;
	}

	/** "Subway: L1, L5 · Bus: 1, 2, 3, …" - all lines, the view ellipsizes what does not fit */
	@NonNull
	public String getLinesDescription(@NonNull OperatorLines operator) {
		StringBuilder sb = new StringBuilder();
		for (Map.Entry<String, Set<String>> entry : operator.lines.entrySet()) {
			if (sb.length() > 0) {
				sb.append(" · ");
			}
			sb.append(getTypeName(entry.getKey())).append(": ").append(String.join(", ", entry.getValue()));
		}
		return sb.toString();
	}

	/** Icon of the type with the most lines of the operator */
	@DrawableRes
	public int getIconId(@NonNull OperatorLines operator) {
		String mainType = null;
		int max = 0;
		for (Map.Entry<String, Set<String>> entry : operator.lines.entrySet()) {
			if (entry.getValue().size() > max) {
				max = entry.getValue().size();
				mainType = entry.getKey();
			}
		}
		if (mainType == null) {
			return R.drawable.ic_action_bus_dark;
		}
		switch (mainType) {
			case "subway":
			case "light_rail":
			case "monorail":
				return R.drawable.ic_action_subway;
			case "train":
				return R.drawable.ic_action_train;
			case "tram":
				return R.drawable.ic_action_transport_tram;
			case "trolleybus":
				return R.drawable.ic_action_transport_trolleybus;
			case "ferry":
				return R.drawable.ic_action_sail_boat_dark;
			case "share_taxi":
				return R.drawable.ic_action_taxi;
			default:
				return R.drawable.ic_action_bus_dark;
		}
	}

	@NonNull
	private String getTypeName(@NonNull String type) {
		String name = AndroidUtils.getStringByProperty(app, "poi_route_" + type + "_ref");
		return !Algorithms.isEmpty(name) ? name : Algorithms.capitalizeFirstLetter(type);
	}

	private static int typeOrder(String type) {
		int index = TYPE_ORDER.indexOf(type);
		return index >= 0 ? index : TYPE_ORDER.size();
	}

	// 2 < 10 < 10A < N1 < N26
	private static int compareRefs(String r1, String r2) {
		String p1 = r1.replaceAll("\\d.*", "");
		String p2 = r2.replaceAll("\\d.*", "");
		int c = p1.compareToIgnoreCase(p2);
		if (c != 0) {
			return c;
		}
		int n1 = Algorithms.extractFirstIntegerNumber(r1.substring(p1.length()));
		int n2 = Algorithms.extractFirstIntegerNumber(r2.substring(p2.length()));
		if (n1 != n2) {
			return Integer.compare(n1, n2);
		}
		return r1.compareToIgnoreCase(r2);
	}
}
