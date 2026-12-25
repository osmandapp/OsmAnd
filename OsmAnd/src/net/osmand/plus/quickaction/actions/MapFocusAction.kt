package net.osmand.plus.quickaction.actions

import android.content.Context
import android.os.Bundle
import android.view.View
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapfocus.EditMapFocusFragment
import net.osmand.plus.mapfocus.MapFocusBottomSheet
import net.osmand.plus.quickaction.QuickAction
import net.osmand.plus.quickaction.QuickActionIds.MAP_FOCUS_ACTION_ID
import net.osmand.plus.quickaction.QuickActionType
import net.osmand.plus.quickaction.SwitchableAction
import net.osmand.plus.widgets.alert.AlertDialogData

class MapFocusAction : MapValueAction {

	constructor() : super(TYPE)

	constructor(quickAction: QuickAction) : super(quickAction)

	override fun getAvailableValues(app: OsmandApplication): List<String> =
		app.mapFocusManager.getItems().map { it.id }

	private fun getUsedValues(app: OsmandApplication): List<String> =
		getSupportedValues(app).ifEmpty { getAvailableValues(app) }

	override fun getSelectedItem(app: OsmandApplication): String =
		app.mapFocusManager.getActive()?.id ?: OFF

	override fun getDisabledItem(app: OsmandApplication): String = OFF

	override fun getNextSelectedItem(app: OsmandApplication): String {
		val values = getUsedValues(app)
		return values.getOrNull(values.indexOf(getSelectedItem(app)) + 1) ?: OFF
	}

	override fun applyValue(app: OsmandApplication, value: String): Boolean {
		app.mapFocusManager.activate(app.mapFocusManager.getItem(value))
		return true
	}

	override fun execute(mapActivity: MapActivity, params: Bundle?) {
		val app = mapActivity.app
		val values = getUsedValues(app)
		when {
			values.isEmpty() -> EditMapFocusFragment.showInstance(mapActivity.supportFragmentManager, app.mapFocusManager.getActive()?.id) {
				executeWithParams(mapActivity, it.id)
			}
			values.size > 1 && getParams()[KEY_DIALOG].toBoolean() ->
				MapFocusBottomSheet.showInstance(mapActivity.supportFragmentManager, values)
			else -> executeWithParams(mapActivity, getNextSelectedItem(app))
		}
	}

	override fun executeWithParams(activity: MapActivity, params: String?) {
		val app = activity.app
		applyValue(app, params ?: OFF)
		app.showShortToastMessage(app.getString(R.string.ltr_or_rtl_combine_via_colon,
			app.getString(nameRes), getTranslatedItemName(app, getSelectedItem(app))))
	}

	override fun getActionText(app: OsmandApplication): String {
		val values = getUsedValues(app)
		return when {
			values.size == 1 -> app.getString(R.string.ltr_or_rtl_combine_via_dash,
				app.getString(if (isActionWithSlash(app)) R.string.shared_string_disable else R.string.shared_string_enable),
				getTranslatedItemName(app, values[0]))
			values.isEmpty() -> app.getString(R.string.map_focus_new)
			params[KEY_DIALOG].toBoolean() -> getName(app)
			else -> super.getActionText(app)
		}
	}

	override fun isActionWithSlash(app: OsmandApplication): Boolean =
		getSelectedItem(app) in getUsedValues(app)

	override fun getTranslatedItemName(context: Context, item: String): String {
		val app = context.applicationContext as OsmandApplication
		return app.mapFocusManager.getItem(item)?.name ?: app.getString(R.string.shared_string_off)
	}

	override fun getTitle(values: List<String>, ctx: Context): String =
		if (values.size == 1) getTranslatedItemName(ctx, values[0]) else ctx.getString(nameRes)

	override fun fillParams(root: View, mapActivity: MapActivity): Boolean {
		if (!super.fillParams(root, mapActivity)) {
			saveListToParams(emptyList())
		}
		return true
	}

	override fun getDiscrHint(): Int = R.string.map_focus_action_descr

	override fun getOnAddBtnClickListener(activity: MapActivity, adapter: SwitchableAction<String>.Adapter): View.OnClickListener {
		val selectListener = super.getOnAddBtnClickListener(activity, adapter)
		return View.OnClickListener {
			if (getAvailableValues(activity.app).all { it in adapter.itemsList }) {
				createFocus(activity, adapter)
			} else {
				selectListener.onClick(it)
			}
		}
	}

	override fun setupAddDialog(data: AlertDialogData, activity: MapActivity, adapter: SwitchableAction<String>.Adapter) {
		data.setNeutralButton(R.string.map_focus_new) { _, _ -> createFocus(activity, adapter) }
	}

	private fun createFocus(activity: MapActivity, adapter: SwitchableAction<String>.Adapter) {
		EditMapFocusFragment.showInstance(activity.supportFragmentManager, null) {
			adapter.addItem(it.id, activity)
		}
	}

	companion object {
		private const val OFF = ""

		@JvmField
		val TYPE: QuickActionType = QuickActionType(MAP_FOCUS_ACTION_ID,
			"map_focus.switch", MapFocusAction::class.java)
			.nameActionRes(R.string.shared_string_change)
			.nameRes(R.string.map_focus)
			.iconRes(R.drawable.ic_action_camera_focus)
			.category(QuickActionType.CONFIGURE_MAP)
	}
}
