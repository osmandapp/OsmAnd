package net.osmand.plus.plugins.monitoring

import androidx.fragment.app.FragmentActivity
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.base.dialog.BaseDialogController
import net.osmand.plus.base.dialog.data.DialogExtra
import net.osmand.plus.base.dialog.data.DisplayData
import net.osmand.plus.base.dialog.data.DisplayDialogButtonItem
import net.osmand.plus.base.dialog.interfaces.controller.IDisplayDataProvider
import net.osmand.plus.base.dialog.interfaces.controller.IOnDialogDismissed
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.widgets.dialogbutton.DialogButtonType

class BatterySaverDialogController(
	app: OsmandApplication,
	private val warning: BatterySaverRecordingWarning,
	private val onRecordAnyway: IOnDialogDismissed
) : BaseDialogController(app), IDisplayDataProvider, IOnDialogDismissed {

	private var recordAnyway = false

	override fun getProcessId(): String = PROCESS_ID

	override fun getDisplayData(processId: String): DisplayData {
		val settingsButton = DisplayDialogButtonItem()
			.setTitleId(R.string.battery_saver_settings)
			.setButtonType(DialogButtonType.PRIMARY)
			.setOnClickListener {
				warning.openBatterySaverSettings(activity ?: app)
				dialogManager.askDismissDialog(PROCESS_ID)
			}
		val recordButton = DisplayDialogButtonItem()
			.setTitleId(R.string.record_anyway)
			.setButtonType(DialogButtonType.SECONDARY)
			.setOnClickListener {
				recordAnyway = true
				dialogManager.askDismissDialog(PROCESS_ID)
			}
		val cancelButton = DisplayDialogButtonItem()
			.setTitleId(R.string.shared_string_cancel)
			.setButtonType(DialogButtonType.SECONDARY)

		val warningColor = ColorUtilities.getWarningColor(app, isNightMode)
		return DisplayData().apply {
			putExtra(DialogExtra.TITLE, getString(R.string.battery_saver_is_on))
			putExtra(DialogExtra.DESCRIPTION, getString(R.string.battery_saver_recording_desc))
			putExtra(DialogExtra.DRAWABLE, app.uiUtilities.getPaintedIcon(R.drawable.ic_action_battery, warningColor))
			putExtra(DialogExtra.DIALOG_BUTTONS, arrayOf(settingsButton, recordButton, cancelButton))
		}
	}

	override fun onDialogDismissed(activity: FragmentActivity) {
		if (recordAnyway) {
			onRecordAnyway.onDialogDismissed(activity)
		}
	}

	companion object {
		const val PROCESS_ID = "battery_saver_recording_warning"
	}
}
