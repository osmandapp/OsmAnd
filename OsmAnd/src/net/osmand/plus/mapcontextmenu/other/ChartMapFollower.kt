package net.osmand.plus.mapcontextmenu.other

import net.osmand.data.LatLon
import net.osmand.data.QuadRect

interface ChartMapFollower {

	fun followPoint(location: LatLon, dragging: Boolean)

	fun fitRange(range: QuadRect)
}
