package net.osmand.plus.views.mapwidgets.configure.dialogs

import androidx.fragment.app.FragmentActivity
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.views.mapwidgets.WidgetType
import net.osmand.plus.widgets.alert.AlertDialogData
import net.osmand.plus.widgets.alert.CustomAlert

class CarWidgetsDialog(
	private val activity: FragmentActivity,
	private val appMode: ApplicationMode,
	private val nightMode: Boolean
) {
	private val app = activity.application as OsmandApplication
	private val preference = app.settings.AA_WIDGETS

	val availableWidgetTypes: List<WidgetType> by lazy {
		if (appMode.isAppModeDerivedFromCar) {
			WidgetType.entries.filter { PluginsHelper.createCarWidget(it) != null }
		} else {
			emptyList()
		}
	}

	val selectedCount: Int
		get() = preference.getStringsListForProfile(appMode)?.size ?: 0

	fun show(onApply: Runnable) {
		val types = availableWidgetTypes
		val selected = preference.getStringsListForProfile(appMode).orEmpty()
		val names = Array<CharSequence>(types.size) { app.getString(types[it].titleId) }
		val checked = BooleanArray(types.size) { types[it].id in selected }
		val dialogData = AlertDialogData(activity, nightMode)
			.setTitle(R.string.android_auto_widgets)
			.setControlsColor(ColorUtilities.getAppModeColor(app, nightMode))
			.setNegativeButton(R.string.shared_string_cancel, null)
			.setPositiveButton(R.string.shared_string_ok) { _, _ ->
				val ids = types.filterIndexed { i, _ -> checked[i] }.map { it.id }
				preference.setStringsListForProfile(appMode, ids)
				onApply.run()
			}
		CustomAlert.showMultiSelection(dialogData, names, checked) { v ->
			val which = v.tag as Int
			checked[which] = !checked[which]
		}
	}
}
