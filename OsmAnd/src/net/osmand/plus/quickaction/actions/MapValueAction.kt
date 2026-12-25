package net.osmand.plus.quickaction.actions

import android.content.Context
import android.os.Bundle
import android.view.View
import androidx.appcompat.widget.SwitchCompat
import com.google.gson.Gson
import com.google.gson.JsonParseException
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.quickaction.QuickAction
import net.osmand.plus.quickaction.QuickActionType
import net.osmand.plus.quickaction.SwitchableAction
import net.osmand.plus.settings.enums.ThemeUsageContext
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.widgets.alert.AlertDialogData
import net.osmand.plus.widgets.alert.CustomAlert

abstract class MapValueAction : SwitchableAction<String> {

	constructor(type: QuickActionType) : super(type)

	constructor(quickAction: QuickAction) : super(quickAction)

	protected abstract fun getAvailableValues(app: OsmandApplication): List<String>

	protected abstract fun applyValue(app: OsmandApplication, value: String): Boolean

	fun getSupportedValues(app: OsmandApplication): List<String> {
		val available = getAvailableValues(app)
		return loadListFromParams().filter { it in available }
	}

	override fun execute(mapActivity: MapActivity, params: Bundle?) {
		val app = mapActivity.app
		when {
			loadListFromParams().isEmpty() -> app.showToastMessage(R.string.quick_action_need_to_add_item_to_list)
			getParams()[KEY_DIALOG].toBoolean() -> showChooseDialog(mapActivity)
			else -> executeWithParams(mapActivity, getNextSelectedItem(app))
		}
	}

	override fun executeWithParams(activity: MapActivity, params: String?) {
		val app = activity.app
		if (params == null || params !in getAvailableValues(app) || !applyValue(app, params)) {
			app.showShortToastMessage(R.string.quick_action_map_options_not_supported)
			return
		}
		activity.refreshMapComplete()
		app.showShortToastMessage(app.getString(R.string.ltr_or_rtl_combine_via_colon,
			app.getString(nameRes), getTranslatedItemName(app, params)))
	}

	override fun getDisabledItem(app: OsmandApplication): String? = null

	override fun getNextSelectedItem(app: OsmandApplication): String? {
		val values = getSupportedValues(app)
		return if (values.isEmpty()) null else values[(values.indexOf(getSelectedItem(app)) + 1) % values.size]
	}

	override fun getItemIdFromObject(value: String): String = value

	override fun getItemName(context: Context, item: String): String = getTranslatedItemName(context, item)

	override fun getItemIconRes(context: Context, item: String): Int = iconRes

	override fun getTitle(values: List<String>, ctx: Context): String = ctx.getString(nameRes)

	override fun loadListFromParams(): List<String> {
		val json = params[listKey] ?: return emptyList()
		return try {
			Gson().fromJson(json, Array<String>::class.java)?.toList() ?: emptyList()
		} catch (e: JsonParseException) {
			emptyList()
		}
	}

	override fun saveListToParams(list: List<String>) {
		params[listKey] = Gson().toJson(list)
	}

	override fun fillParams(root: View, mapActivity: MapActivity): Boolean {
		params[KEY_DIALOG] = root.findViewById<SwitchCompat>(R.id.saveButton).isChecked.toString()
		return super.fillParams(root, mapActivity)
	}

	override fun getListKey(): String = KEY_VALUES

	override fun getAddBtnText(): Int = R.string.shared_string_add

	override fun getDiscrHint(): Int = R.string.quick_action_page_list_descr

	override fun getDiscrTitle(): Int = nameRes

	override fun getOnAddBtnClickListener(activity: MapActivity, adapter: SwitchableAction<String>.Adapter) =
		View.OnClickListener { showAddValuesDialog(activity, adapter) }

	private fun showAddValuesDialog(activity: MapActivity, adapter: SwitchableAction<String>.Adapter) {
		val app = activity.app
		val nightMode = app.daynightHelper.isNightMode(ThemeUsageContext.OVER_MAP)
		val values = getAvailableValues(app).filterNot { it in adapter.itemsList }
		val names = values.map { getTranslatedItemName(app, it) }.toTypedArray<CharSequence>()
		val checked = BooleanArray(values.size)

		val data = AlertDialogData(activity, nightMode)
			.setTitle(nameRes)
			.setControlsColor(ColorUtilities.getAppModeColor(app, nightMode))
			.setNegativeButton(R.string.shared_string_cancel, null)
			.setPositiveButton(R.string.shared_string_add) { _, _ ->
				values.filterIndexed { index, _ -> checked[index] }.forEach { adapter.addItem(it, activity) }
			}
		setupAddDialog(data, activity, adapter)
		CustomAlert.showMultiSelection(data, names, checked) { view ->
			val which = view.tag as Int
			checked[which] = !checked[which]
		}
	}

	protected open fun setupAddDialog(data: AlertDialogData, activity: MapActivity,
			adapter: SwitchableAction<String>.Adapter) {
	}

	companion object {
		private const val KEY_VALUES = "values"
	}
}
