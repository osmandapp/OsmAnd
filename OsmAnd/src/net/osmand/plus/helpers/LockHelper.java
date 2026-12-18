package net.osmand.plus.helpers;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Message;
import android.os.PowerManager;
import android.os.PowerManager.WakeLock;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.GestureDetector;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.PlatformUtil;
import net.osmand.StateChangedListener;
import net.osmand.plus.OsmAndConstants;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.quickaction.QuickAction;
import net.osmand.plus.quickaction.actions.LockScreenAction;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.OsmAndAppCustomization.OsmAndAppCustomizationListener;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.settings.backend.preferences.CommonPreference;
import net.osmand.plus.routing.VoiceRouter.VoiceMessageListener;
import net.osmand.plus.views.mapwidgets.configure.buttons.QuickActionButtonState;

import org.apache.commons.logging.Log;

import java.util.List;

public class LockHelper implements SensorEventListener, StateChangedListener<ApplicationMode> {

	private static final Log LOG = PlatformUtil.getLog(LockHelper.class);
	private static final int LOCK_SCREEN_MESSAGE = OsmAndConstants.UI_HANDLER_MAP_VIEW + 8;
	private static final int KEEP_SCREEN_ON_MESSAGE = OsmAndConstants.UI_HANDLER_MAP_VIEW + 9;

	private static final int SENSOR_SENSITIVITY = 4;
	private static final long MAP_STOPPED_LOCK_DELAY = 2000;

	private static boolean lockScreen = false;

	@Nullable
	private WakeLock wakeLock;

	private final Handler uiHandler;
	private final OsmandApplication app;
	private CommonPreference<Integer> turnScreenOnTime;
	private CommonPreference<Boolean> turnScreenOnSensor;
	private CommonPreference<Boolean> useSystemScreenTimeout;
	private CommonPreference<Boolean> turnScreenOnPowerButton;
	private CommonPreference<Boolean> turnScreenOnNavigationInstructions;

	private ApplicationMode lastApplicationMode;
	private long lastInteractionTime;
	@Nullable
	private LockUIAdapter lockUIAdapter;
	private final Runnable lockRunnable;
	private final Runnable mapStoppedRunnable;
	private final VoiceMessageListener voiceMessageListener;
	private LockGestureDetector gestureDetector;

	public interface LockUIAdapter {

		void lock();

		void unlock();

		void setKeepScreenOn(boolean keepScreenOn);
	}

	public LockHelper(OsmandApplication app) {
		this.app = app;
		uiHandler = new Handler();
		OsmandSettings settings = app.getSettings();
		turnScreenOnTime = settings.TURN_SCREEN_ON_TIME_INT;
		turnScreenOnSensor = settings.TURN_SCREEN_ON_SENSOR;
		useSystemScreenTimeout = settings.USE_SYSTEM_SCREEN_TIMEOUT;
		turnScreenOnPowerButton = settings.TURN_SCREEN_ON_POWER_BUTTON;
		turnScreenOnNavigationInstructions = settings.TURN_SCREEN_ON_NAVIGATION_INSTRUCTIONS;

		settings.APPLICATION_MODE.addListener(this);
		lockRunnable = this::lock;
		mapStoppedRunnable = this::lock;

		voiceMessageListener = (listCommands, played) -> {
			if (turnScreenOnNavigationInstructions.get()) {
				unlockEvent();
			}
		};

		OsmAndAppCustomizationListener customizationListener = () -> {
			OsmandSettings osmSettings = app.getSettings();
			turnScreenOnTime = osmSettings.TURN_SCREEN_ON_TIME_INT;
			turnScreenOnSensor = osmSettings.TURN_SCREEN_ON_SENSOR;
			useSystemScreenTimeout = osmSettings.USE_SYSTEM_SCREEN_TIMEOUT;
			turnScreenOnPowerButton = osmSettings.TURN_SCREEN_ON_POWER_BUTTON;
			turnScreenOnNavigationInstructions = osmSettings.TURN_SCREEN_ON_NAVIGATION_INSTRUCTIONS;
		};
		app.getAppCustomization().addListener(customizationListener);
		app.getRoutingHelper().getVoiceRouter().addVoiceMessageListener(voiceMessageListener);
	}

	private void releaseWakeLocks() {
		if (wakeLock != null) {
			if (wakeLock.isHeld()) {
				wakeLock.release();
			}
			wakeLock = null;
		}
	}

	@SuppressLint("WakelockTimeout")
	public void unlock() {
		if (lockUIAdapter != null) {
			lockUIAdapter.unlock();
		}
		PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
		if (pm != null) {
			wakeLock = pm.newWakeLock(PowerManager.FULL_WAKE_LOCK
					| PowerManager.ACQUIRE_CAUSES_WAKEUP, "OsmAnd:OnVoiceWakeupTag");
			wakeLock.acquire();
		}
	}

	public void lock() {
		releaseWakeLocks();
		if (lockUIAdapter != null && !isPowerButtonWakeEnabled()) {
			lockUIAdapter.lock();
		}
	}

	private boolean isPowerButtonWakeEnabled() {
		boolean keepScreenOn = useSystemScreenTimeout.get() || turnScreenOnTime.get() == 0;
		return keepScreenOn && turnScreenOnPowerButton.get();
	}

	/**
	 * The map stays above the lock screen only while a wake-up event holds the screen on,
	 * or permanently if the power button option is on.
	 */
	public boolean shouldShowWhenLocked() {
		return wakeLock != null || isPowerButtonWakeEnabled();
	}

	private void timedUnlock(long millis) {
		uiHandler.removeCallbacks(lockRunnable);
		uiHandler.removeCallbacks(mapStoppedRunnable);
		if (wakeLock == null || !isScreenOn()) {
			uiHandler.post(() -> {
				if (wakeLock == null || !isScreenOn()) {
					releaseWakeLocks();
					unlock();
				}
			});
		}
		if (millis > 0) {
			sendPostDelayedLockMessage(millis);
		}
	}

	private void unlockEvent() {
		int unlockTime = getUnlockTime();
		if (unlockTime > 0) {
			timedUnlock(unlockTime * 1000L);
		} else {
			timedUnlock(0);
		}
	}

	/**
	 * The map holds the screen on for the "Timeout after wake-up" since the last interaction,
	 * 0 s ("Keep screen on") means no timeout. The screen is never turned off earlier than the
	 * system does it on its own - an application can only keep it on for longer.
	 */
	public void setKeepScreenOn(boolean keepScreenOn) {
		uiHandler.removeMessages(KEEP_SCREEN_ON_MESSAGE);
		if (lockUIAdapter != null) {
			lockUIAdapter.setKeepScreenOn(keepScreenOn);
		}
		int timeout = getKeepScreenOnTimeout();
		if (keepScreenOn && timeout > 0) {
			lastInteractionTime = SystemClock.uptimeMillis();
			sendPostDelayedKeepScreenOnMessage(timeout * 1000L);
		}
	}

	public void onUserInteraction() {
		lastInteractionTime = SystemClock.uptimeMillis();
		resetLockTimerIfNeeded();
		if (getKeepScreenOnTimeout() > 0 && !uiHandler.hasMessages(KEEP_SCREEN_ON_MESSAGE)) {
			setKeepScreenOn(true);
		}
	}

	private void releaseKeepScreenOn() {
		long timeout = getKeepScreenOnTimeout() * 1000L;
		long idleTime = SystemClock.uptimeMillis() - lastInteractionTime;
		if (timeout > idleTime) {
			sendPostDelayedKeepScreenOnMessage(timeout - idleTime);
		} else if (lockUIAdapter != null) {
			lockUIAdapter.setKeepScreenOn(false);
		}
	}

	private void sendPostDelayedKeepScreenOnMessage(long delayMillis) {
		Message message = Message.obtain(uiHandler, this::releaseKeepScreenOn);
		message.what = KEEP_SCREEN_ON_MESSAGE;
		uiHandler.sendMessageDelayed(message, delayMillis);
	}

	private int getKeepScreenOnTimeout() {
		return useSystemScreenTimeout.get() ? 0 : turnScreenOnTime.get();
	}

	/**
	 * Keeps the screen turned on by a navigation instruction until the announced turn is passed,
	 * the usual timeout runs out after that. Never turns the screen on by itself.
	 */
	public void onTurnAhead() {
		if (turnScreenOnNavigationInstructions.get()) {
			uiHandler.post(this::resetLockTimerIfNeeded);
		}
	}

	private void resetLockTimerIfNeeded() {
		if (uiHandler.hasMessages(LOCK_SCREEN_MESSAGE)) {
			uiHandler.removeCallbacks(lockRunnable);
			int unlockTime = getUnlockTime();
			if (unlockTime > 0) {
				sendPostDelayedLockMessage(unlockTime * 1000L);
			}
		}
	}

	private void sendPostDelayedLockMessage(long delayMillis){
		Message message = Message.obtain(uiHandler, lockRunnable);
		message.what = LOCK_SCREEN_MESSAGE;
		uiHandler.sendMessageDelayed(message, delayMillis);
	}

	private int getUnlockTime() {
		int unlockTime = turnScreenOnTime.get();
		if (useSystemScreenTimeout.get()) {
			try {
				int screenOffTimeout = Settings.System.getInt(app.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, 0);
				if (screenOffTimeout > 0) {
					unlockTime = screenOffTimeout / 1000;
				}
			} catch (Exception e) {
				LOG.error(e.getMessage(), e);
			}
		}
		return unlockTime;
	}

	@Override
	public void onAccuracyChanged(Sensor sensor, int accuracy) {

	}

	@Override
	public void onSensorChanged(SensorEvent event) {
		if (event.sensor.getType() == Sensor.TYPE_PROXIMITY) {
			if (event.values[0] >= -SENSOR_SENSITIVITY && event.values[0] <= SENSOR_SENSITIVITY) {
				unlockEvent();
			}
		}
	}

	private void switchSensor(boolean on) {
		SensorManager sensorManager = (SensorManager) app.getSystemService(Context.SENSOR_SERVICE);
		if (sensorManager != null) {
			Sensor proximitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY);
			if (on) {
				sensorManager.registerListener(this, proximitySensor, SensorManager.SENSOR_DELAY_NORMAL);
			} else {
				sensorManager.unregisterListener(this);
			}
		}
	}

	public void onStart() {
		uiHandler.removeCallbacks(mapStoppedRunnable);
		switchSensor(false);
	}

	/**
	 * Android 10 stops the map for a moment when a wake-up shows it above a secure lock screen,
	 * so with the screen on the wake-up ends only if the map does not start again.
	 */
	public void onStop(@NonNull Activity activity) {
		if (!activity.isFinishing() && wakeLock != null && isScreenOn()) {
			uiHandler.postDelayed(mapStoppedRunnable, MAP_STOPPED_LOCK_DELAY);
		} else {
			lock();
		}
		if (!activity.isFinishing() && turnScreenOnSensor.get()) {
			switchSensor(true);
		}
	}

	private boolean isScreenOn() {
		PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
		return pm != null && pm.isInteractive();
	}

	public void setLockUIAdapter(@Nullable LockUIAdapter adapter) {
		lockUIAdapter = adapter;
	}

	/**
	 * LockScreenAction part
	 */

	public void toggleLockScreen() {
		lockScreen = !lockScreen;
	}

	public boolean isScreenLocked() {
		return lockScreen;
	}

	public void unlockScreen() {
		lockScreen = false;
	}

	@Override
	public void stateChanged(ApplicationMode mode) {
		List<QuickActionButtonState> buttonStates = app.getMapButtonsHelper().getQuickActionButtonsStates();
		ApplicationMode currentMode = app.getSettings().getApplicationMode();

		if (isScreenLocked() && lastApplicationMode != currentMode) {
			if (!hasLockScreenAction(buttonStates)) {
				unlockScreen();
			}
		}
		lastApplicationMode = currentMode;
	}

	private boolean hasLockScreenAction(@NonNull List<QuickActionButtonState> mapButtonStates) {
		for (QuickActionButtonState buttonState : mapButtonStates) {
			if (!buttonState.isEnabled()) {
				continue;
			}
			for (QuickAction action : buttonState.getQuickActions()) {
				if (action instanceof LockScreenAction) {
					return true;
				}
			}
		}
		return false;
	}

	public GestureDetector getLockGestureDetector(@NonNull MapActivity mapActivity) {
		if (gestureDetector == null) {
			gestureDetector = LockGestureDetector.getDetector(mapActivity);
		}
		return gestureDetector;
	}
}