package net.osmand.plus.plugins.tides

import net.osmand.data.PointDescription
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MenuBuilder
import net.osmand.plus.mapcontextmenu.MenuController

/** Context menu of a tide gauge tapped on the map; the tide rows come from TidesPlugin.buildContextMenuRows. */
class TideStationMenuController(
	mapActivity: MapActivity,
	pointDescription: PointDescription,
	private var station: TideStation
) : MenuController(MenuBuilder(mapActivity), pointDescription, mapActivity) {

	init {
		builder.setShowNearestPoi(false)
		builder.setShowNearestWiki(false)
		builder.setShowOnlinePhotos(false)
	}

	override fun setObject(`object`: Any?) {
		if (`object` is TideStation) {
			station = `object`
		}
	}

	override fun getObject(): Any = station

	override fun getRightIconId() = R.drawable.ic_action_tide_clock

	override fun displayStreetNameInTitle() = false

	override fun needStreetName() = false

	override fun getTypeStr(): String = "TICON-3"

	override fun getCommonTypeStr(): String = getTypeStr()
}
