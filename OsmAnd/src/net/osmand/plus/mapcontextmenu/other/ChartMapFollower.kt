package net.osmand.plus.mapcontextmenu.other

interface ChartMapFollower {

	fun canMoveMap(): Boolean

	fun usesVisibleMap(): Boolean
}
