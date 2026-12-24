package net.osmand.plus.quickaction.actions

import android.content.Context
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.configmap.ConfigureMapDialogs.TEXT_SIZE_VALUES
import net.osmand.plus.quickaction.QuickAction
import net.osmand.plus.quickaction.QuickActionIds.CHANGE_TEXT_SIZE_ACTION_ID
import net.osmand.plus.quickaction.QuickActionType

class ChangeTextSizeAction : MapValueAction {

	constructor() : super(TYPE)

	constructor(quickAction: QuickAction) : super(quickAction)

	override fun getAvailableValues(app: OsmandApplication): List<String> = TEXT_SIZE_VALUES.map { it.toString() }

	override fun getSelectedItem(app: OsmandApplication): String = app.settings.TEXT_SCALE.get().toString()

	override fun applyValue(app: OsmandApplication, value: String): Boolean {
		app.settings.TEXT_SCALE.set(value.toFloat())
		return true
	}

	override fun getTranslatedItemName(context: Context, item: String): String =
		"${(item.toFloat() * 100).toInt()} %"

	companion object {
		@JvmField
		val TYPE: QuickActionType = QuickActionType(CHANGE_TEXT_SIZE_ACTION_ID,
			"text_size.change", ChangeTextSizeAction::class.java)
			.nameActionRes(R.string.shared_string_change)
			.nameRes(R.string.text_size)
			.iconRes(R.drawable.ic_action_map_text_size)
			.category(QuickActionType.CONFIGURE_MAP)
	}
}
