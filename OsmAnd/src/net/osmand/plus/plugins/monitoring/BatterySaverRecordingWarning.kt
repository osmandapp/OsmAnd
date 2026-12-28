package net.osmand.plus.plugins.monitoring

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.fragment.app.FragmentActivity
import com.google.android.material.snackbar.Snackbar
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.base.dialog.interfaces.controller.IOnDialogDismissed
import net.osmand.plus.notifications.OsmandNotification.NotificationType
import net.osmand.plus.settings.bottomsheets.CustomizableQuestionBottomSheet
import net.osmand.plus.settings.enums.ThemeUsageContext
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.UiUtilities

class BatterySaverRecordingWarning(
	private val app: OsmandApplication,
	private val plugin: OsmandMonitoringPlugin
) {

	private val powerManager = app.getSystemService(Context.POWER_SERVICE) as PowerManager
	private var receiver: BroadcastReceiver? = null

	fun startListening() {
		if (receiver == null) {
			receiver = object : BroadcastReceiver() {
				override fun onReceive(context: Context, intent: Intent) = onPowerSaveModeChanged()
			}
			AndroidUtils.registerBroadcastReceiver(app, PowerManager.ACTION_POWER_SAVE_MODE_CHANGED, receiver)
		}
	}

	fun stopListening() {
		receiver?.let { app.unregisterReceiver(it) }
		receiver = null
	}

	fun isGpsStoppedWhenScreenOff(): Boolean {
		if (!powerManager.isPowerSaveMode) {
			return false
		}
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
			return true
		}
		return when (powerManager.locationPowerSaveMode) {
			PowerManager.LOCATION_MODE_GPS_DISABLED_WHEN_SCREEN_OFF,
			PowerManager.LOCATION_MODE_ALL_DISABLED_WHEN_SCREEN_OFF,
			PowerManager.LOCATION_MODE_THROTTLE_REQUESTS_WHEN_SCREEN_OFF -> true
			else -> false
		}
	}

	fun isRecordingAffected(): Boolean = plugin.isRecordingTrack && isGpsStoppedWhenScreenOff()

	fun showStartDialog(activity: FragmentActivity, onRecordAnyway: IOnDialogDismissed) {
		val controller = BatterySaverDialogController(app, this, onRecordAnyway)
		app.dialogManager.register(BatterySaverDialogController.PROCESS_ID, controller)
		CustomizableQuestionBottomSheet.showInstance(
			activity.supportFragmentManager, BatterySaverDialogController.PROCESS_ID, true)
	}

	fun openBatterySaverSettings(context: Context) {
		AndroidUtils.startActivityIfSafe(context, Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
	}

	private fun onPowerSaveModeChanged() {
		if (!plugin.isRecordingTrack) {
			return
		}
		app.notificationHelper.refreshNotification(NotificationType.GPX)

		val activity = plugin.mapActivity ?: return
		val recordingDialog = activity.supportFragmentManager
			.findFragmentByTag(TripRecordingBottomSheet.TAG) as? TripRecordingBottomSheet
		if (recordingDialog != null) {
			recordingDialog.updateBatterySaverWarning()
		} else if (isGpsStoppedWhenScreenOff()) {
			showSnackbar(activity)
		}
	}

	private fun showSnackbar(activity: MapActivity) {
		val nightMode = app.daynightHelper.isNightMode(ThemeUsageContext.OVER_MAP)
		val snackbar = Snackbar.make(activity.layout, R.string.battery_saver_track_gaps, Snackbar.LENGTH_LONG)
			.setAction(R.string.shared_string_settings) { openBatterySaverSettings(it.context) }
		UiUtilities.setupSnackbar(snackbar, nightMode)
		snackbar.show()
	}
}
