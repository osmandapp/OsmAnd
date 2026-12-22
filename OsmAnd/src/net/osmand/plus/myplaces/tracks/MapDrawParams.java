package net.osmand.plus.myplaces.tracks;

public class MapDrawParams {

	public final float density;
	public final int widthPixels;
	public final int heightPixels;
	/** a preview in a track list: only the line with its start point, away from the edges */
	public final boolean trackOnly;
	public final boolean hideLabels;

	public MapDrawParams(float density, int widthPixels, int heightPixels) {
		this(density, widthPixels, heightPixels, false, false);
	}

	public MapDrawParams(float density, int widthPixels, int heightPixels, boolean trackOnly, boolean hideLabels) {
		this.density = density;
		this.widthPixels = widthPixels;
		this.heightPixels = heightPixels;
		this.trackOnly = trackOnly;
		this.hideLabels = hideLabels;
	}
}
