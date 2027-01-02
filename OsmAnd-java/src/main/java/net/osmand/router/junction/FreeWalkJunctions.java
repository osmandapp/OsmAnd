package net.osmand.router.junction;

import net.osmand.PlatformUtil;
import net.osmand.data.LatLon;
import net.osmand.util.MapUtils;

import org.apache.commons.logging.Log;

import java.util.Collections;

/**
 * Junctions for a user walking without route nor track: the nearest one around them. Reads map files: never use it
 * from the UI thread.
 */
public class FreeWalkJunctions {

	private static final Log LOG = PlatformUtil.getLog(FreeWalkJunctions.class);

	/** Metres: the roads are loaded again when the user is this far from where they were loaded. */
	private static final double RELOAD_DISTANCE = 300;

	private final RoadNetwork network;
	/** Where the roads were loaded, null if they are not. */
	private LatLon loadCentre;

	/** @param network a network of its own: it is kept loaded while the user stays near where it was loaded */
	public FreeWalkJunctions(RoadNetwork network) {
		this.network = network;
	}

	/**
	 * The nearest junction around the user within {@code maxDistance} metres, its branches to be told from
	 * {@code heading}; null if none.
	 */
	public Junction findNearest(double lat, double lon, double heading, double maxDistance) {
		try {
			return loadAround(lat, lon) ? new JunctionLocator(network, null, 0, 0, heading)
					.nearest(lat, lon, heading, maxDistance) : null;
		} catch (RuntimeException e) {
			LOG.error("Nearest junction search failed", e);
			clear();
			return null;
		}
	}

	public void clear() {
		network.clear();
		loadCentre = null;
	}

	private boolean loadAround(double lat, double lon) {
		if (loadCentre != null && MapUtils.getDistance(loadCentre.getLatitude(), loadCentre.getLongitude(), lat, lon)
				< RELOAD_DISTANCE) {
			return true;
		}
		LatLon centre = new LatLon(lat, lon);
		if (!network.load(Collections.singletonList(centre))) {
			loadCentre = null;
			return false;
		}
		loadCentre = centre;
		return true;
	}
}
