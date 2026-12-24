package net.osmand.plus.quickaction.actions

import android.content.Context
import android.os.Bundle
import android.view.View
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.quickaction.QuickAction
import net.osmand.plus.quickaction.QuickActionIds.DAY_NIGHT_MODE_ACTION_ID
import net.osmand.plus.quickaction.QuickActionType
import net.osmand.plus.settings.enums.DayNightMode
import net.osmand.plus.settings.enums.ThemeUsageContext

class DayNightModeAction : MapValueAction {

	constructor() : super(TYPE)

	constructor(quickAction: QuickAction) : super(quickAction)

	override fun getAvailableValues(app: OsmandApplication): List<String> =
		DayNightMode.possibleValues(app).map { it.name }

	override fun getSelectedItem(app: OsmandApplication): String = app.settings.DAYNIGHT_MODE.get().name

	override fun applyValue(app: OsmandApplication, value: String): Boolean {
		app.settings.DAYNIGHT_MODE.set(DayNightMode.valueOf(value))
		return true
	}

	override fun execute(mapActivity: MapActivity, params: Bundle?) {
		if (loadListFromParams().isEmpty()) {
			mapActivity.settings.DAYNIGHT_MODE.set(getOppositeMode(mapActivity.app))
		} else {
			super.execute(mapActivity, params)
		}
	}

	override fun getActionText(app: OsmandApplication): String =
		if (loadListFromParams().isEmpty()) {
			app.getString(R.string.quick_action_day_night_mode, getOppositeMode(app).toHumanString(app))
		} else {
			super.getActionText(app)
		}

	override fun getIconRes(context: Context): Int {
		val app = context.applicationContext as OsmandApplication
		val nextMode = if (loadListFromParams().isEmpty()) getOppositeMode(app) else getNextMode(app)
		return nextMode?.defaultIcon ?: super.getIconRes(context)
	}

	override fun getItemIconRes(context: Context, item: String): Int = DayNightMode.valueOf(item).defaultIcon

	override fun getTranslatedItemName(context: Context, item: String): String =
		DayNightMode.valueOf(item).toHumanString(context)

	override fun getDiscrHint(): Int = R.string.quick_action_map_mode_descr

	override fun fillParams(root: View, mapActivity: MapActivity): Boolean {
		saveListToParams(adapter.itemsList)
		super.fillParams(root, mapActivity)
		return true
	}

	private fun getNextMode(app: OsmandApplication): DayNightMode? =
		getNextSelectedItem(app)?.let { DayNightMode.valueOf(it) }

	private fun getOppositeMode(app: OsmandApplication): DayNightMode =
		if (app.daynightHelper.isNightMode(ThemeUsageContext.MAP)) DayNightMode.DAY else DayNightMode.NIGHT

	companion object {
		@JvmField
		val TYPE: QuickActionType = QuickActionType(DAY_NIGHT_MODE_ACTION_ID,
			"daynight.switch", DayNightModeAction::class.java)
			.nameActionRes(R.string.shared_string_change)
			.nameRes(R.string.map_mode)
			.iconRes(R.drawable.ic_action_map_day)
			.category(QuickActionType.CONFIGURE_MAP)
	}
}
