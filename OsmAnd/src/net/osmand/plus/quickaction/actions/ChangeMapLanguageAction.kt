package net.osmand.plus.quickaction.actions

import android.content.Context
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.configmap.ConfigureMapUtils
import net.osmand.plus.quickaction.QuickAction
import net.osmand.plus.quickaction.QuickActionIds.CHANGE_MAP_LANGUAGE_ACTION_ID
import net.osmand.plus.quickaction.QuickActionType
import net.osmand.plus.utils.AndroidUtils

class ChangeMapLanguageAction : MapValueAction {

	constructor() : super(TYPE)

	constructor(quickAction: QuickAction) : super(quickAction)

	override fun getAvailableValues(app: OsmandApplication): List<String> =
		ConfigureMapUtils.getSorterMapLanguages(app).keys.toList()

	override fun getSelectedItem(app: OsmandApplication): String = app.settings.MAP_PREFERRED_LOCALE.get()

	override fun applyValue(app: OsmandApplication, value: String): Boolean {
		app.settings.MAP_PREFERRED_LOCALE.set(value)
		return true
	}

	override fun getTranslatedItemName(context: Context, item: String): String =
		if (item.isEmpty()) context.getString(R.string.local_map_names)
		else AndroidUtils.getLangTranslation(context, item)

	companion object {
		@JvmField
		val TYPE: QuickActionType = QuickActionType(CHANGE_MAP_LANGUAGE_ACTION_ID,
			"map_language.change", ChangeMapLanguageAction::class.java)
			.nameActionRes(R.string.shared_string_change)
			.nameRes(R.string.map_locale)
			.iconRes(R.drawable.ic_action_map_language)
			.category(QuickActionType.CONFIGURE_MAP)
	}
}
