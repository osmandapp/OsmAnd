package net.osmand.plus.views.secondarymap

import androidx.annotation.ColorInt

/**
 * Everything a [SecondaryMap] shows its own way, in one place. Users can't choose these for a secondary map yet:
 * the screen that shows the map fills them with fixed values or with those of the main map. The map compares
 * them with the ones it shows on every update and changes only what differs.
 *
 * The map style, its settings and my location icon are always those of the main map. Of the map layers only
 * my location and the route are drawn: no destination and intermediate points, tracks, favorites, POI, turn
 * arrows on the route or other layers of the main map.
 */
data class SecondaryMapSettings(
	val nightMode: Boolean,
	/** Where my location is kept, as a ratio of the visible area height. */
	val myLocationRatioY: Float,
	/** The tilt of the map, 90 degrees shows it flat. */
	val elevationAngle: Float,
	@ColorInt val routeColor: Int,
	val routeWidthDp: Float
)
