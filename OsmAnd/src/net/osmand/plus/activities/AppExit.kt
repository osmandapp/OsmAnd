package net.osmand.plus.activities

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import androidx.car.app.HostException
import androidx.car.app.Session
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import net.osmand.PlatformUtil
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
	private val closedCarSessions = HashSet<Session>()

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
				|| (app.downloadTilesHelper.isDownloadStarted && !app.downloadTilesHelper.isDownloadFinished)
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
		if (isTrackRecording() || hasUnsavedTrack()) {
			stopTrackRecording(activity)
		}
		finishCarSessions(activeCarSessions())
		activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
			override fun onDestroy(owner: LifecycleOwner) {
				scheduleIdleCheck(0, FIRST_CHECK_DELAY_MS)
			}
		})
		activityManager.appTasks.forEach { it.finishAndRemoveTask() }
		activity.finish()
	}

	private fun stopWork() {
		app.downloadThread.cancelAllDownloads()
		app.downloadTilesHelper.clearDownload()
		app.aidlApi.stopLogcatTasks()
		app.locationProvider.locationSimulation.stop()
		if (isNavigationStarted()) {
			app.osmandMap.mapActions.stopNavigationWithoutConfirm()
		} else if (app.routingHelper.isRouteBeingCalculated) {
			app.routingHelper.stopCalculationImmediately()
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

	private fun endProcessWhenIdle(idleChecks: Int, carCloseChecks: Int = 0) {
		val reopened = app.isAppInForegroundOnRootDevice || activityManager.appTasks.isNotEmpty()
		if (reopened) {
			return
		}
		val workReturned = hasRunningWork()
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
			val carSessions = activeCarSessions()
			if (carSessions.isNotEmpty() && carCloseChecks < CAR_CLOSE_TIMEOUT_CHECKS) {
				finishCarSessions(carSessions)
				scheduleIdleCheck(idleChecks, carCloseChecks = carCloseChecks + 1)
			} else {
				app.notificationHelper.removeNotifications(false)
				RestartActivity.exitApp()
			}
		}
	}

	private fun activeCarSessions(): List<Session> {
		return buildList {
			app.carNavigationSession?.let(::add)
			addAll(app.carClusterSessions)
		}.filter { it.lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED) }
	}

	private fun finishCarSessions(sessions: List<Session>) {
		sessions.forEach { session ->
			if (session !in closedCarSessions) {
				try {
					session.carContext.finishCarApp()
					closedCarSessions.add(session)
				} catch (e: HostException) {
					LOG.error("Failed to close car session", e)
				} catch (e: SecurityException) {
					LOG.error("Failed to close car session", e)
				}
			}
		}
	}

	private fun scheduleIdleCheck(
		idleChecks: Int,
		delayMs: Long = CHECK_INTERVAL_MS,
		carCloseChecks: Int = 0
	) {
		app.runInUIThread({ endProcessWhenIdle(idleChecks, carCloseChecks) }, delayMs)
	}

	companion object {
		private val LOG = PlatformUtil.getLog(AppExit::class.java)
		private const val FIRST_CHECK_DELAY_MS = 1000L
		private const val CHECK_INTERVAL_MS = 100L
		private const val REQUIRED_IDLE_CHECKS = 10
		private const val CAR_CLOSE_TIMEOUT_CHECKS = 30
	}
}
