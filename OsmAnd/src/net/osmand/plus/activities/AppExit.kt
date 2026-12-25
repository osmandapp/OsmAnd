package net.osmand.plus.activities

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import net.osmand.plus.NavigationService
import net.osmand.plus.OsmAndTaskManager
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.plugins.aistracker.AisTrackerPlugin
import net.osmand.plus.plugins.audionotes.AudioVideoNotesPlugin
import net.osmand.plus.plugins.monitoring.OsmandMonitoringPlugin
import net.osmand.plus.widgets.alert.AlertDialogData
import net.osmand.plus.widgets.alert.CustomAlert

class AppExit(private val app: OsmandApplication) {

	private val activityManager = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

	fun request(activity: MapActivity, nightMode: Boolean) {
		if (hasRunningWork() || hasUnsavedTrack()) {
			val dialogData = AlertDialogData(activity, nightMode)
				.setTitle(R.string.shared_string_exit)
				.setNegativeButton(R.string.shared_string_cancel, null)
				.setPositiveButton(R.string.shared_string_exit) { _, _ -> exit(activity) }
			CustomAlert.showSimpleMessage(dialogData, R.string.exit_app_running_work_warning)
		} else {
			exit(activity)
		}
	}

	private fun hasRunningWork(): Boolean {
		return isNavigationStarted() || isTrackRecording()
				|| app.navigationService != null || app.downloadThread.isDownloading
	}

	private fun hasUnsavedTrack(): Boolean {
		return PluginsHelper.getPlugin(OsmandMonitoringPlugin::class.java)?.hasDataToSave() == true
	}

	private fun isNavigationStarted(): Boolean {
		return app.settings.FOLLOW_THE_ROUTE.get()
	}

	private fun isTrackRecording(): Boolean {
		return PluginsHelper.getActivePlugin(OsmandMonitoringPlugin::class.java)?.isRecordingTrack == true
	}

	private fun exit(activity: MapActivity) {
		PluginsHelper.getActivePlugin(AudioVideoNotesPlugin::class.java)?.finishCurrentRecording(activity)
		stopWork()
		stopTrackRecording(activity)
		activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
			override fun onDestroy(owner: LifecycleOwner) {
				scheduleIdleCheck(0, FIRST_CHECK_DELAY_MS)
			}
		})
		activityManager.appTasks.forEach { it.finishAndRemoveTask() }
		// A map opened through the API is in the task of the other app
		activity.finish()
	}

	private fun stopWork() {
		app.downloadThread.cancelAllDownloads()
		app.downloadTilesHelper.clearDownload()
		app.aidlApi.stopLogcatTasks()
		app.locationProvider.locationSimulation.stop()
		if (isNavigationStarted()) {
			app.osmandMap.mapActions.stopNavigationWithoutConfirm()
		}
		PluginsHelper.getActivePlugin(AisTrackerPlugin::class.java)?.stopAisListener()
	}

	private fun stopTrackRecording(activity: MapActivity?) {
		val plugin = PluginsHelper.getPlugin(OsmandMonitoringPlugin::class.java)
		if (app.unavailableStorageDirectoryAtStartup == null) {
			plugin?.saveCurrentTrack(null, activity)
		} else {
			plugin?.stopRecording()
		}
	}

	private fun endProcessWhenIdle(idleChecks: Int) {
		val reopened = app.isAppInForegroundOnRootDevice || activityManager.appTasks.isNotEmpty()
		if (reopened) {
			return
		}
		// Android Auto opens a closed navigation app again and shows an error if its process ends
		val usedByCar = app.carNavigationSession != null || app.hasCarClusterSession()
		val workReturned = !usedByCar && hasRunningWork()
		if (workReturned) {
			stopWork()
			if (isTrackRecording()) {
				stopTrackRecording(null)
			}
			app.stopService(Intent(app, NavigationService::class.java))
		}
		if (workReturned || app.isApplicationInitializing || OsmAndTaskManager.hasUnfinishedTasks()) {
			scheduleIdleCheck(0)
		} else if (idleChecks < REQUIRED_IDLE_CHECKS) {
			scheduleIdleCheck(idleChecks + 1)
		} else {
			app.notificationHelper.removeNotifications(usedByCar)
			if (!usedByCar) {
				RestartActivity.exitApp()
			}
		}
	}

	private fun scheduleIdleCheck(idleChecks: Int, delayMs: Long = CHECK_INTERVAL_MS) {
		app.runInUIThread({ endProcessWhenIdle(idleChecks) }, delayMs)
	}

	companion object {
		// ProcessLifecycleOwner reports that the app left the screen after 700 ms
		private const val FIRST_CHECK_DELAY_MS = 1000L
		private const val CHECK_INTERVAL_MS = 100L
		// Covers the pauses between tasks and the notification refresh 500 ms after NavigationService stops
		private const val REQUIRED_IDLE_CHECKS = 10
	}
}
