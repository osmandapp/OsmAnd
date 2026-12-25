package net.osmand.plus.quickaction.actions

import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.plugins.rastermaps.OsmandRasterMapsPlugin.HIDE_WATER_POLYGONS_ATTR
import net.osmand.plus.plugins.rastermaps.OsmandRasterMapsPlugin.NO_POLYGONS_ATTR
import net.osmand.plus.quickaction.QuickAction
import net.osmand.plus.quickaction.QuickActionIds.SHOW_HIDE_MAP_OBJECTS_ACTION_ID
import net.osmand.plus.quickaction.QuickActionType
import net.osmand.render.RenderingRuleStorageProperties.UI_CATEGORY_HIDE

class ShowHideMapObjectsAction : MapOptionsAction {

	constructor() : super(TYPE)

	constructor(quickAction: QuickAction) : super(quickAction)

	override fun getStyleCategory(): String = UI_CATEGORY_HIDE

	override fun getDescriptionRes(): Int = R.string.quick_action_map_objects_descr

	override fun isShown(app: OsmandApplication, attrName: String): Boolean =
		!app.settings.getRenderBooleanPropertyValue(attrName)

	override fun setShown(app: OsmandApplication, attrName: String, shown: Boolean) {
		val settings = app.settings
		settings.getCustomRenderBooleanProperty(attrName).set(!shown)

		val polygons = attrName == NO_POLYGONS_ATTR || attrName == HIDE_WATER_POLYGONS_ATTR
		if (shown && polygons && settings.MAP_UNDERLAY.get() != null) {
			settings.SHOW_POLYGONS_WHEN_UNDERLAY_IS_ON.set(true)
		}
	}

	companion object {
		@JvmField
		val TYPE: QuickActionType = QuickActionType(SHOW_HIDE_MAP_OBJECTS_ACTION_ID,
			"map_objects.showhide", ShowHideMapObjectsAction::class.java)
			.nameActionRes(R.string.quick_action_verb_show_hide)
			.nameRes(R.string.quick_action_map_objects)
			.iconRes(R.drawable.ic_action_hide)
			.category(QuickActionType.CONFIGURE_MAP)
	}
}
