package net.osmand.aiconnector

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log

/** Foreground service that keeps the MCP server and the OsmAnd connection alive. */
class ConnectorService : Service() {

	companion object {
		private const val TAG = "OsmAndAiConnector"
		private const val CHANNEL = "connector"
		private const val NOTIFICATION_RUNNING = 1
		private const val NOTIFICATION_STOPPED = 2

		/** URL of the running server, null when it is stopped. */
		@Volatile
		var runningUrl: String? = null
			private set

		@Volatile
		var tools: OsmAndTools? = null
			private set

		private const val EXTRA_FOREGROUND = "foreground"

		/** The screen stays on this long after the assistant's last tool call. */
		private const val SCREEN_ON_MS = 10 * 60 * 1000L

		/**
		 * BACKGROUND: a foreground service, Doze does not stop it; SCREEN: a plain service the visible activity
		 * starts and stops, no notification.
		 */
		fun start(ctx: Context) {
			val background = ConnectorSettings.runMode(ctx) == ConnectorSettings.RunMode.BACKGROUND
			val intent = Intent(ctx, ConnectorService::class.java).putExtra(EXTRA_FOREGROUND, background)
			if (background) ctx.startForegroundService(intent) else ctx.startService(intent)
		}

		fun stop(ctx: Context) {
			ctx.stopService(Intent(ctx, ConnectorService::class.java))
		}
	}

	private var server: McpHttpServer? = null
	private var bridge: OsmAndBridge? = null
	private var discovery: ConnectorDiscovery? = null
	private var screenLock: PowerManager.WakeLock? = null

	override fun onBind(intent: Intent?): IBinder? = null

	override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
		val foreground = intent?.getBooleanExtra(EXTRA_FOREGROUND, true) ?: true
		if (foreground) {
			if (!startForegroundCompat()) {
				turnOff()
				return START_NOT_STICKY
			}
		} else {
			stopForeground(STOP_FOREGROUND_REMOVE)
		}
		restart()
		if (foreground) {
			updateNotification()
		}
		return if (foreground) START_STICKY else START_NOT_STICKY
	}

	/**
	 * The system killed the process and restarts the sticky service while the app is not on the screen: Android 12+
	 * does not let it become a foreground service again. The connector turns off and stays off until the user
	 * turns it on in the app; the switch there shows it.
	 */
	private fun turnOff() {
		Log.w(TAG, "Cannot run in the background after a restart by the system, the connector is turned off")
		ConnectorSettings.setEnabled(this, false)
		val nm = getSystemService(NotificationManager::class.java)
		if (nm.areNotificationsEnabled()) {
			nm.notify(NOTIFICATION_STOPPED, Notification.Builder(this, CHANNEL)
				.setSmallIcon(R.drawable.ic_notification)
				.setContentTitle(getString(R.string.notification_stopped_title))
				.setContentText(getString(R.string.notification_stopped_text))
				.setContentIntent(openIntent())
				.setAutoCancel(true)
				.build())
		}
		stopSelf()
	}

	private fun restart() {
		stopServer()
		val b = OsmAndBridge(applicationContext, ConnectorSettings.osmandPackage(this))
		val t = OsmAndTools(b, assets)
		val s = McpHttpServer(ConnectorSettings.bindHost(this), ConnectorSettings.PORT, ConnectorSettings.token(this), t, readBridgeScript()) { keepScreenOn() }
		try {
			s.start(60_000, true)
			bridge = b
			server = s
			tools = t
			runningUrl = ConnectorSettings.url(this)
			Log.i(TAG, "MCP server on $runningUrl")
			if (ConnectorSettings.access(this) == ConnectorSettings.Access.WIFI) {
				discovery = ConnectorDiscovery(this).also { it.register(ConnectorSettings.PORT, ConnectorSettings.token(this)) }
			}
		} catch (e: Exception) {
			runningUrl = null
			Log.e(TAG, "Cannot start the server", e)
		}
	}

	/**
	 * Keeps the screen on for a while after each tool call: a phone that locks under the assistant stops
	 * screenshots and restarts of the connector. Does not wake a screen that is already off.
	 */
	@Suppress("DEPRECATION")
	@Synchronized
	private fun keepScreenOn() {
		if (!ConnectorSettings.keepScreenOn(this)) {
			return
		}
		val lock = screenLock ?: getSystemService(PowerManager::class.java)
			.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "OsmAndAiConnector:assistant")
			.also { it.setReferenceCounted(false); screenLock = it }
		lock.acquire(SCREEN_ON_MS)
	}

	private fun readBridgeScript(): String? = try {
		assets.open(McpHttpServer.BRIDGE_FILE).bufferedReader().use { it.readText() }
	} catch (e: Exception) {
		Log.e(TAG, "No bridge script in assets", e)
		null
	}

	private fun stopServer() {
		discovery?.unregister()
		discovery = null
		server?.stop()
		bridge?.disconnect()
		server = null
		bridge = null
		tools = null
		runningUrl = null
		screenLock?.takeIf { it.isHeld }?.release()
	}

	override fun onDestroy() {
		stopServer()
		super.onDestroy()
	}

	private fun updateNotification() {
		getSystemService(NotificationManager::class.java).notify(NOTIFICATION_RUNNING, buildNotification())
	}

	private fun openIntent(): PendingIntent =
		PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_COMPUTER, true)
			// the open screen switches to the computer connection instead of a second screen on top of it
			.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
			PendingIntent.FLAG_IMMUTABLE)

	private fun buildNotification(): Notification {
		val address = runningUrl?.removePrefix("http://")?.removeSuffix("/mcp")
		return Notification.Builder(this, CHANNEL)
			.setSmallIcon(R.drawable.ic_notification)
			.setContentTitle(getString(R.string.notification_title))
			.setContentText(if (address != null) getString(R.string.notification_text, address)
				else getString(R.string.status_cannot_start, ConnectorSettings.PORT))
			.setContentIntent(openIntent())
			.setOngoing(true)
			.build()
	}

	/** False when Android refuses a foreground service started from the background (a restart by the system). */
	private fun startForegroundCompat(): Boolean {
		val nm = getSystemService(NotificationManager::class.java)
		nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.notification_channel),
			NotificationManager.IMPORTANCE_LOW))
		val notification = buildNotification()
		try {
			if (Build.VERSION.SDK_INT >= 34) {
				startForeground(NOTIFICATION_RUNNING, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
			} else {
				startForeground(NOTIFICATION_RUNNING, notification)
			}
		} catch (e: IllegalStateException) {
			if (Build.VERSION.SDK_INT >= 31 && e is ForegroundServiceStartNotAllowedException) {
				return false
			}
			throw e
		}
		nm.cancel(NOTIFICATION_STOPPED)
		return true
	}
}
