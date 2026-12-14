package net.osmand.plus.views.corenative

import net.osmand.Location

/**
 * What a [SecondaryMap] shows and how its camera moves. Each screen has overlays of its own, such as the car's
 * instrument cluster or a watch, since where my location is kept and what else is drawn differ between them.
 * All calls come on the main thread.
 */
interface SecondaryMapOverlays {

	/**
	 * The most frames per second the map draws: the screen shows each one as a copied bitmap.
	 */
	val maxFrameRate: Int
		get() = 20

	/**
	 * Called when the map starts, after the renderer has drawn its first frame, when the visible area changes and
	 * on each location fix. [location] is the last known one, null before the first fix.
	 */
	fun update(location: Location?)

	/**
	 * A scale gesture sent by the screen.
	 */
	fun onScale(scaleFactor: Float)

	/**
	 * Removes everything the overlays added to the renderer, before the renderer is released.
	 */
	fun release()
}
