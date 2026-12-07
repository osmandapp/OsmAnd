package net.osmand;

import net.osmand.util.MapUtils;

/**
 * At rest, location providers report noise as speed and bearing (#26907). Moving is accepted either
 * from a speed that stands out of its own error, or from two fixes in a row outside a zone around
 * the place where the user was last seen standing.
 * <p>
 * The values are tuned on one recording (a Samsung S23 lying still indoors, Wi-Fi positioning:
 * accuracy 13-19 m, speed up to 0.6 ± 1.5 m/s, bearing ± 45°) and on synthetic walks in the tests.
 */
public class MovementDetector {

	// m/s (1.8 km/h): slower than a slow walk. Noise at rest can exceed it, which is why
	// the speed also has to be larger than its own accuracy.
	private static final float MIN_MOVING_SPEED = 0.5f;
	// degrees: the bearing came with ± 45° at rest
	private static final float MAX_BEARING_ACCURACY = 30f;

	// m: the zone radius is half of the reported accuracy, since at rest the recorded fixes stayed
	// within 5.8 m of their mean at 13-19 m accuracy. Below 5 m GPS noise alone leaves the zone;
	// above 20 m a slow walker needs too long to leave it.
	private static final float MIN_ZONE_RADIUS = 5f;
	private static final float MAX_ZONE_RADIUS = 20f;
	// m: for fixes without accuracy
	private static final float DEFAULT_ZONE_RADIUS = 10f;
	// a single jump, for example to another Wi-Fi access point, is not movement
	private static final int FIXES_OUTSIDE_ZONE_TO_MOVE = 2;

	// How long movement holds after its last evidence while fixes keep coming:
	// a reliable speed comes with every GPS fix, so a few seconds are enough;
	private static final long SPEED_STOP_DELAY_MS = 3000;
	// a zone exit is the only evidence with a poor signal, so movement holds until the next exit
	// is due: about 20 s for a 20 m zone at 1 m/s. Slower walkers see the marker switch between exits.
	private static final long ZONE_STOP_DELAY_MS = 20000;
	// After a longer pause between fixes (tunnel, app in background) the zone is stale: start over.
	private static final long MAX_FIX_GAP_MS = 60000;

	private Location anchor;
	private long lastFixTime;
	private int fixesOutsideZone;
	private long movingUntil;
	private boolean moving;

	public synchronized boolean isMoving() {
		return moving;
	}

	public synchronized void update(Location location) {
		if (location == null || isFixGap(location)) {
			reset();
		}
		if (location == null) {
			return;
		}
		lastFixTime = location.getTime();
		if (anchor == null) {
			anchor = new Location(location);
		}
		boolean leftZone = registerZoneExit(location);
		if (isSpeedReliable(location)) {
			markMoving(location, SPEED_STOP_DELAY_MS);
		} else if (isSpeedReliablyLow(location)) {
			markStanding(location);
		} else if (leftZone) {
			markMoving(location, ZONE_STOP_DELAY_MS);
		} else if (moving && location.getTime() > movingUntil) {
			markStanding(location);
		}
	}

	private void reset() {
		anchor = null;
		fixesOutsideZone = 0;
		movingUntil = 0;
		moving = false;
	}

	private boolean isFixGap(Location location) {
		long dt = location.getTime() - lastFixTime;
		return anchor != null && (dt < 0 || dt > MAX_FIX_GAP_MS);
	}

	private boolean registerZoneExit(Location location) {
		double distance = MapUtils.getDistance(anchor.getLatitude(), anchor.getLongitude(),
				location.getLatitude(), location.getLongitude());
		fixesOutsideZone = distance > getZoneRadius(location) ? fixesOutsideZone + 1 : 0;
		return fixesOutsideZone >= FIXES_OUTSIDE_ZONE_TO_MOVE;
	}

	private void markMoving(Location location, long stopDelay) {
		moving = true;
		long until = location.getTime() + stopDelay;
		// a shorter hold must not reset the displacement gathered towards the next zone exit
		if (until >= movingUntil) {
			movingUntil = until;
			anchor = new Location(location);
			fixesOutsideZone = 0;
		}
	}

	private void markStanding(Location location) {
		moving = false;
		movingUntil = 0;
		anchor = new Location(location);
		fixesOutsideZone = 0;
	}

	private static boolean isSpeedReliable(Location location) {
		if (!location.hasSpeed() || location.getSpeed() < MIN_MOVING_SPEED) {
			return false;
		}
		if (location.hasSpeedAccuracy() && location.getSpeed() <= location.getSpeedAccuracy()) {
			return false;
		}
		return !location.hasBearingAccuracy() || location.getBearingAccuracy() <= MAX_BEARING_ACCURACY;
	}

	private static boolean isSpeedReliablyLow(Location location) {
		return location.hasSpeed() && location.hasSpeedAccuracy()
				&& location.getSpeed() + location.getSpeedAccuracy() < MIN_MOVING_SPEED;
	}

	private static float getZoneRadius(Location location) {
		if (!location.hasAccuracy()) {
			return DEFAULT_ZONE_RADIUS;
		}
		return Math.max(MIN_ZONE_RADIUS, Math.min(MAX_ZONE_RADIUS, location.getAccuracy() / 2));
	}
}