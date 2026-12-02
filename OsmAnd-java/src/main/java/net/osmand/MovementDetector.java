package net.osmand;

import net.osmand.util.MapUtils;

/**
 * Tells whether the user is moving or standing still, so that the movement bearing of a location
 * is shown only when it means something. At rest, providers report noise as speed and bearing
 * (#26907): a phone lying still got Wi-Fi fixes with up to 0.6 m/s and a random bearing.
 * <p>
 * Moving is accepted either from a speed that stands out of its own error, or from the position
 * leaving a zone around the place where the user was last seen standing.
 */
public class MovementDetector {

	public static final float MIN_MOVING_SPEED = 0.5f; // m/s, 1.8 km/h
	public static final float MAX_BEARING_ACCURACY = 30f; // degrees
	public static final float MIN_ZONE_RADIUS = 5f;
	public static final float MAX_ZONE_RADIUS = 20f;
	public static final float DEFAULT_ZONE_RADIUS = 10f;
	public static final int FIXES_OUTSIDE_ZONE_TO_MOVE = 2;
	public static final long STOP_DELAY_MS = 3000;
	// with an unreliable speed a slow walker leaves a 20 m zone about every 15 s
	public static final long ZONE_EXIT_STOP_DELAY_MS = 20000;
	public static final long MAX_FIX_GAP_MS = 60000;

	private Location lastLocation;
	private Location anchor;
	private int fixesOutsideZone;
	private long lastMovementTime;
	private long stopDelay = STOP_DELAY_MS;
	private boolean moving;

	public synchronized boolean isMoving(Location location) {
		if (location == null) {
			return moving;
		}
		if (lastLocation != null && isSameFix(lastLocation, location)) {
			return moving;
		}
		if (lastLocation != null && isFixGap(lastLocation, location)) {
			reset();
		}
		lastLocation = new Location(location);
		update(location);
		return moving;
	}

	public synchronized void reset() {
		lastLocation = null;
		anchor = null;
		fixesOutsideZone = 0;
		lastMovementTime = 0;
		stopDelay = STOP_DELAY_MS;
		moving = false;
	}

	private void update(Location location) {
		long time = location.getTime();
		if (anchor == null) {
			anchor = new Location(location);
		}
		boolean leftZone = registerZoneExit(location);
		if (isSpeedReliable(location)) {
			markMoving(location, time, STOP_DELAY_MS);
		} else if (leftZone) {
			markMoving(location, time, ZONE_EXIT_STOP_DELAY_MS);
		} else if (moving && time - lastMovementTime > stopDelay) {
			moving = false;
			anchor = new Location(location);
		}
	}

	private boolean registerZoneExit(Location location) {
		double distance = MapUtils.getDistance(anchor.getLatitude(), anchor.getLongitude(),
				location.getLatitude(), location.getLongitude());
		if (distance > getZoneRadius(location)) {
			fixesOutsideZone++;
		} else {
			fixesOutsideZone = 0;
		}
		return fixesOutsideZone >= FIXES_OUTSIDE_ZONE_TO_MOVE;
	}

	private void markMoving(Location location, long time, long stopDelay) {
		moving = true;
		lastMovementTime = time;
		this.stopDelay = stopDelay;
		anchor = new Location(location);
		fixesOutsideZone = 0;
	}

	static boolean isSpeedReliable(Location location) {
		if (!location.hasSpeed() || location.getSpeed() < MIN_MOVING_SPEED) {
			return false;
		}
		if (location.hasSpeedAccuracy() && location.getSpeed() <= location.getSpeedAccuracy()) {
			return false;
		}
		return !location.hasBearingAccuracy() || location.getBearingAccuracy() <= MAX_BEARING_ACCURACY;
	}

	static float getZoneRadius(Location location) {
		if (!location.hasAccuracy()) {
			return DEFAULT_ZONE_RADIUS;
		}
		return Math.max(MIN_ZONE_RADIUS, Math.min(MAX_ZONE_RADIUS, location.getAccuracy() / 2));
	}

	private static boolean isSameFix(Location a, Location b) {
		return a.getTime() == b.getTime()
				&& a.getLatitude() == b.getLatitude()
				&& a.getLongitude() == b.getLongitude();
	}

	private static boolean isFixGap(Location previous, Location next) {
		long dt = next.getTime() - previous.getTime();
		return dt < 0 || dt > MAX_FIX_GAP_MS;
	}
}