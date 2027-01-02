package net.osmand.plus.quickaction.actions

import android.content.Context
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.configmap.ConfigureMapMenu.ROAD_STYLE_ATTR
import net.osmand.plus.configmap.ConfigureMapUtils
import net.osmand.plus.quickaction.QuickAction
import net.osmand.plus.quickaction.QuickActionIds.CHANGE_ROAD_STYLE_ACTION_ID
import net.osmand.plus.quickaction.QuickActionType
import net.osmand.plus.utils.AndroidUtils

class ChangeRoadStyleAction : MapValueAction {

	constructor() : super(TYPE)

	constructor(quickAction: QuickAction) : super(quickAction)

	override fun getAvailableValues(app: OsmandApplication): List<String> {
		val property = ConfigureMapUtils.getPropertyForAttr(app, ROAD_STYLE_ATTR) ?: return emptyList()
		return listOf(DEFAULT_VALUE) + property.possibleValues
	}

	override fun getSelectedItem(app: OsmandApplication): String =
		app.settings.getCustomRenderProperty(ROAD_STYLE_ATTR).get()

	override fun applyValue(app: OsmandApplication, value: String): Boolean {
		app.settings.getCustomRenderProperty(ROAD_STYLE_ATTR).set(value)
		return true
	}

	override fun getTranslatedItemName(context: Context, item: String): String {
		if (item != DEFAULT_VALUE) {
			return AndroidUtils.getRenderingStringPropertyValue(context, item)
		}
		val app = context.applicationContext as OsmandApplication
		val property = ConfigureMapUtils.getPropertyForAttr(app, ROAD_STYLE_ATTR)
		return property?.let { AndroidUtils.getRenderingStringPropertyValue(context, it.defaultValueDescription) }
			?: context.getString(R.string.shared_string_default)
	}

	companion object {
		private const val DEFAULT_VALUE = ""

		@JvmField
		val TYPE: QuickActionType = QuickActionType(CHANGE_ROAD_STYLE_ACTION_ID,
			"road_style.change", ChangeRoadStyleAction::class.java)
			.nameActionRes(R.string.shared_string_change)
			.nameRes(R.string.rendering_attr_roadStyle_name)
			.iconRes(R.drawable.ic_action_intersection)
			.category(QuickActionType.CONFIGURE_MAP)
	}
}
