package net.osmand.plus.quickaction.actions

import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.quickaction.QuickAction
import net.osmand.plus.quickaction.QuickActionIds.SHOW_HIDE_MAP_DETAILS_ACTION_ID
import net.osmand.plus.quickaction.QuickActionType
import net.osmand.render.RenderingRuleStorageProperties.UI_CATEGORY_DETAILS

class ShowHideMapDetailsAction : MapOptionsAction {

	constructor() : super(TYPE)

	constructor(quickAction: QuickAction) : super(quickAction)

	override fun getStyleCategory(): String = UI_CATEGORY_DETAILS

	override fun getDescriptionRes(): Int = R.string.quick_action_map_details_descr

	override fun getShowVerbRes(): Int = R.string.shared_string_enable

	override fun getHideVerbRes(): Int = R.string.shared_string_disable

	override fun isShown(app: OsmandApplication, attrName: String): Boolean =
		app.settings.getCustomRenderBooleanProperty(attrName).get()

	override fun setShown(app: OsmandApplication, attrName: String, shown: Boolean) {
		app.settings.getCustomRenderBooleanProperty(attrName).set(shown)
	}

	companion object {
		@JvmField
		val TYPE: QuickActionType = QuickActionType(SHOW_HIDE_MAP_DETAILS_ACTION_ID,
			"map_details.showhide", ShowHideMapDetailsAction::class.java)
			.nameActionRes(R.string.quick_action_verb_show_hide)
			.nameRes(R.string.rendering_category_details)
			.iconRes(R.drawable.ic_action_layers)
			.category(QuickActionType.CONFIGURE_MAP)
	}
}
