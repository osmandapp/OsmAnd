package net.osmand;

import net.osmand.util.MapUtils;

/**
 * At rest, location providers report noise as speed and bearing (#26907). Moving is accepted either
 * from a speed that stands out of its own error, or from two fixes in a row outside a zone around
 * the place where the user was last seen standing.
 */
public class MovementDetector {

	private static final float MIN_MOVING_SPEED = 0.5f; // m/s, 1.8 km/h
	private static final float MAX_BEARING_ACCURACY = 30f; // degrees
	private static final float MIN_ZONE_RADIUS = 5f;
	private static final float MAX_ZONE_RADIUS = 20f;
	private static final float DEFAULT_ZONE_RADIUS = 10f;
	private static final int FIXES_OUTSIDE_ZONE_TO_MOVE = 2;
	private static final long SPEED_STOP_DELAY_MS = 3000;
	// with an unreliable speed a slow walker leaves a 20 m zone about every 15 s
	private static final long ZONE_STOP_DELAY_MS = 20000;
	private static final long MAX_FIX_GAP_MS = 60000;

	private Location anchor;
	private long lastFixTime;
	private int fixesOutsideZone;
	private long lastMovementTime;
	private long stopDelay;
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
		long time = location.getTime();
		lastFixTime = time;
		if (anchor == null) {
			anchor = new Location(location);
		}
		boolean leftZone = registerZoneExit(location);
		if (isSpeedReliable(location)) {
			markMoving(location, SPEED_STOP_DELAY_MS);
		} else if (leftZone) {
			markMoving(location, ZONE_STOP_DELAY_MS);
		} else if (moving && time - lastMovementTime > stopDelay) {
			moving = false;
		}
	}

	private void reset() {
		anchor = null;
		fixesOutsideZone = 0;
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
		lastMovementTime = location.getTime();
		this.stopDelay = stopDelay;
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

	private static float getZoneRadius(Location location) {
		if (!location.hasAccuracy()) {
			return DEFAULT_ZONE_RADIUS;
		}
		return Math.max(MIN_ZONE_RADIUS, Math.min(MAX_ZONE_RADIUS, location.getAccuracy() / 2));
	}
}