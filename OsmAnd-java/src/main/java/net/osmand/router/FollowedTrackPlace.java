package net.osmand.router;

import java.util.Objects;

/**
 * Where the user is on a followed track: what is left of it there, -1 until the route reaches the track (#27061).
 * Kept over recalculations, settings changes and restarts until the track or the way it is followed changes (#15013).
 */
public class FollowedTrackPlace {

	// saved for a restart once it moved this far
	private static final float SAVE_DISTANCE = 100;

	private Object track;
	private float distanceToFinish = -1;
	private float saved = -1;

	/**
	 * @param track     what is followed: the track and the way it is followed
	 * @param routeLeft what is left of the route along the track
	 * @param trackLeft what is left of that route from where it joins the track
	 * @return true when the place has to be saved again for a restart
	 */
	public boolean update(Object track, float routeLeft, float trackLeft) {
		if (!Objects.equals(this.track, track)) {
			this.track = track;
			distanceToFinish = -1;
			// the place saved for another track is not this one's
			saved = Float.NaN;
		}
		if (distanceToFinish >= 0 || routeLeft <= trackLeft) {
			// on the way back to the track after leaving it, the place is where the route joins it again
			distanceToFinish = Math.min(routeLeft, trackLeft);
		}
		boolean save = Float.isNaN(saved) || (saved < 0) != (distanceToFinish < 0)
				|| Math.abs(saved - distanceToFinish) >= SAVE_DISTANCE;
		if (save) {
			saved = distanceToFinish;
		}
		return save;
	}

	/**
	 * @return what is left of the track at the place, -1 when the place is unknown or on another track
	 */
	public float get(Object track) {
		return Objects.equals(this.track, track) ? distanceToFinish : -1;
	}

	// the place saved before a restart, or -1 to forget it
	public void set(Object track, float distanceToFinish) {
		this.track = track;
		this.distanceToFinish = distanceToFinish;
		saved = distanceToFinish;
	}
}
