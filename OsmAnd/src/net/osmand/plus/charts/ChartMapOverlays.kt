package net.osmand.plus.charts

import androidx.annotation.DrawableRes

interface ChartMapOverlays {

	val overlays: List<ChartMapOverlay>

	var selectedOverlayIds: Set<Int>

	data class ChartMapOverlay(val id: Int, val title: String, @field:DrawableRes val iconId: Int)
}
