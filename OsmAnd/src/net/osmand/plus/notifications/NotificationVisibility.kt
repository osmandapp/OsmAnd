package net.osmand.plus.notifications

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.View
import android.view.ViewTreeObserver
import android.view.inspector.WindowInspector
import net.osmand.plus.OsmandApplication

class NotificationVisibility(
	private val app: OsmandApplication,
	private val onBecameVisible: Runnable
) : Application.ActivityLifecycleCallbacks {

	private val powerManager = app.getSystemService(Context.POWER_SERVICE) as PowerManager
	private val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { scheduleUpdate() }

	private var resumedActivity: Activity? = null
	private var observedView: View? = null

	@Volatile
	private var visible = true

	init {
		app.registerActivityLifecycleCallbacks(this)
		val receiver = object : BroadcastReceiver() {
			override fun onReceive(context: Context, intent: Intent) = update()
		}
		val filter = IntentFilter(Intent.ACTION_SCREEN_ON)
		filter.addAction(Intent.ACTION_SCREEN_OFF)
		app.registerReceiver(receiver, filter)
	}

	fun canBeSeen(): Boolean = visible

	private fun scheduleUpdate() {
		app.runInUIThread({ update() }, WINDOW_CHANGE_DELAY_MS)
	}

	private fun update() {
		val wasVisible = visible
		visible = powerManager.isInteractive && !isOwnWindowFocused()
		if (visible && !wasVisible) {
			onBecameVisible.run()
		}
	}

	private fun isOwnWindowFocused(): Boolean {
		val activity = resumedActivity ?: return false
		return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			WindowInspector.getGlobalWindowViews().any { it.hasWindowFocus() }
		} else {
			activity.hasWindowFocus()
		}
	}

	private fun observeWindowFocus(view: View?) {
		observedView?.viewTreeObserver?.removeOnWindowFocusChangeListener(focusListener)
		observedView = view
		view?.viewTreeObserver?.addOnWindowFocusChangeListener(focusListener)
	}

	override fun onActivityResumed(activity: Activity) {
		resumedActivity = activity
		observeWindowFocus(activity.window.decorView)
		scheduleUpdate()
	}

	override fun onActivityPaused(activity: Activity) {
		if (resumedActivity === activity) {
			resumedActivity = null
			observeWindowFocus(null)
			scheduleUpdate()
		}
	}

	override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

	override fun onActivityStarted(activity: Activity) = Unit

	override fun onActivityStopped(activity: Activity) = Unit

	override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

	override fun onActivityDestroyed(activity: Activity) = Unit

	private companion object {
		const val WINDOW_CHANGE_DELAY_MS = 300L
	}
}
