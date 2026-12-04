package net.osmand.plus.voice;

import static net.osmand.IndexConstants.TTSVOICE_INDEX_EXT_JS;
import static net.osmand.IndexConstants.VOICE_PROVIDER_SUFFIX;

import android.content.Intent;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.PlatformUtil;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.api.AudioFocusHelperImpl;
import net.osmand.plus.routing.VoiceRouter;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.preferences.OsmandPreference;

import org.apache.commons.logging.Log;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

public class JsTtsCommandPlayer extends CommandPlayer {

	private static final Log log = PlatformUtil.getLog(JsTtsCommandPlayer.class);

	private static final String PEBBLE_ALERT = "PEBBLE_ALERT";
	private static final long RECOVERY_PROMPT_MAX_AGE_MS = 5_000;
	private static final long RECOVERY_TIMEOUT_MS = 10_000;
	private static final long RECOVERY_RETRY_DELAY_MS = 10_000;
	private static final int MAX_RECOVERY_FAILURES = 2;

	private TextToSpeech mTts;

	private final HashMap<String, String> params = new HashMap<>();

	/**
	 * Since TTS requests are asynchronous, playCommands() can be called before
	 * the TTS engine is done. We use this field to keep track of concurrent tts
	 * activity. Where tts activity is defined as the time between tts.speak()
	 * and the call back to onUtteranceCompletedListener().  This allows us to
	 * optimize use of requesting and abandoning audio focus.
	 */
	private int ttsRequests;
	private int utteranceGeneration;
	private long utteranceSequence;
	private final Handler recoveryTimeoutHandler = new Handler(Looper.getMainLooper());
	private CompletableFuture<TextToSpeech> recoveringTts;
	private Runnable recoveryTimeout;
	private int consecutiveRecoveryFailures;
	private boolean recoveryAttempted;
	private long recoveryStartedAt;
	private long nextRecoveryTime;
	private String pendingSpeech;
	private long pendingSpeechTime;
	private float cSpeechRate = 1;
	private boolean speechAllowed;
	private boolean cleared;

	// Only for debugging
	private static String ttsVoiceStatus = "-";
	private static String ttsVoiceUsed = "-";

	protected JsTtsCommandPlayer(@NonNull OsmandApplication app,
	                             @NonNull ApplicationMode applicationMode,
	                             @NonNull VoiceRouter voiceRouter,
	                             @NonNull File voiceProviderDir) throws CommandPlayerException {
		super(app, applicationMode, voiceRouter, voiceProviderDir);

		if (app.accessibilityEnabled()) {
			cSpeechRate = settings.SPEECH_RATE.get();
		}
		initializeEngine();
		params.put(TextToSpeech.Engine.KEY_PARAM_STREAM, settings.AUDIO_MANAGER_STREAM
				.getModeValue(app.getRoutingHelper().getAppMode()).toString());
	}

	@NonNull
	@Override
	public File getTtsFileFromDir(@NonNull File voiceProviderDir) {
		String fileName = voiceProviderDir.getName().replace(VOICE_PROVIDER_SUFFIX, "_" + TTSVOICE_INDEX_EXT_JS);
		return new File(voiceProviderDir, fileName);
	}

	private synchronized void initializeEngine() {
		internalClear();

		if (mTts == null) {
			ttsVoiceStatus = "-";
			ttsVoiceUsed = "-";
			ttsRequests = 0;

			final TextToSpeech[] textToSpeech = new TextToSpeech[1];
			textToSpeech[0] = new TextToSpeech(app, status -> new Thread(() -> {
				synchronized (JsTtsCommandPlayer.this) {
					if (mTts != textToSpeech[0]) {
						log.info("Obsolete TTS instance finished initializing. Shutting it down.");
						if (textToSpeech[0] != null) {
							shutdownAsync(textToSpeech[0]);
						}
						return;
					}
					if (status != TextToSpeech.SUCCESS) {
						internalClear();
						ttsVoiceStatus = "NO INIT SUCCESS";
						app.showToastMessage(R.string.tts_initialization_error);
					} else {
						TextToSpeech tts = mTts;
						if (tts != null) {
							Locale locale = new LocaleBuilder(app, tts, language).buildLocale();
							onSuccessfulTtsInit(locale, cSpeechRate);
						}
					}
				}
			}, "OsmAndTTSInit").start());
			mTts = textToSpeech[0];

			setCompletionListener(mTts);
		}
	}

	private void setCompletionListener(@NonNull TextToSpeech tts) {
		tts.setOnUtteranceCompletedListener(utteranceId -> {
			synchronized (JsTtsCommandPlayer.this) {
				if (mTts != tts || utteranceId == null || !utteranceId.startsWith(utteranceGeneration + "_")) {
					return;
				}
				if (--ttsRequests <= 0) {
					abandonAudioFocus();
				}
				log.debug("ttsRequests=" + ttsRequests);
				if (ttsRequests < 0) {
					ttsRequests = 0;
				}
			}
		});
	}

	private void onSuccessfulTtsInit(@NonNull Locale locale, float speechRate) {
		speechAllowed = true;
		TextToSpeech mTts = this.mTts;
		if(mTts != null) {
			switch (mTts.isLanguageAvailable(locale)) {
				case TextToSpeech.LANG_NOT_SUPPORTED:
					ttsVoiceStatus = locale.getDisplayName() + ": LANG_NOT_SUPPORTED";
					ttsVoiceUsed = getVoiceUsed();
					break;
				case TextToSpeech.LANG_MISSING_DATA:
					ttsVoiceStatus = locale.getDisplayName() + ": LANG_MISSING_DATA";
					ttsVoiceUsed = getVoiceUsed();
					break;
				case TextToSpeech.LANG_AVAILABLE:
					ttsVoiceStatus = locale.getDisplayName() + ": LANG_AVAILABLE";
				case TextToSpeech.LANG_COUNTRY_AVAILABLE:
					ttsVoiceStatus = "-".equals(ttsVoiceStatus)
							? locale.getDisplayName() + ": LANG_COUNTRY_AVAILABLE"
							: ttsVoiceStatus;
				case TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE:
					try {
						mTts.setLanguage(locale);
					} catch (Exception e) {
						log.error(e);
						if (mTts.isLanguageAvailable(Locale.getDefault()) > 0) {
							mTts.setLanguage(Locale.getDefault());
						} else {
							app.showToastMessage("TTS language not available");
						}
					}
					if (speechRate != 1) {
						mTts.setSpeechRate(speechRate);
					}
					ttsVoiceStatus = "-".equals(ttsVoiceStatus)
							? locale.getDisplayName() + ": LANG_COUNTRY_VAR_AVAILABLE"
							: ttsVoiceStatus;
					ttsVoiceUsed = getVoiceUsed();
					break;
			}
		}
	}

	@NonNull
	private String getVoiceUsed() {
		try {
			if (mTts.getVoice() != null) {
				return mTts.getVoice().toString() + " (API " + Build.VERSION.SDK_INT + ")";
			}
		} catch (Exception e) {
			log.error(e);
		}
		return "-";
	}

	// Called from the calculating route thread.
	@NonNull
	@Override
	public synchronized List<String> playCommands(@NonNull CommandBuilder builder) {
		List<String> execute = builder.execute(); //list of strings, the speech text, play it
		StringBuilder bld = new StringBuilder();
		for (String s : execute) {
			bld.append(s).append(' ');
		}
		sendAlertToPebble(bld.toString());
		speak(bld.toString(), true);
		// #5966: TTS Utterance for debugging
		if (app != null && settings.DISPLAY_TTS_UTTERANCE.get()) {
			app.showToastMessage(bld.toString());
		}
		return execute;
	}

	// Only an immediate enqueue rejection is reported as ERROR, not skipped or deferred speech.
	private int speak(@NonNull String speech, boolean allowRecovery) {
		if (cleared || voiceRouter.isMute()) {
			return TextToSpeech.SUCCESS;
		}
		if (recoveringTts != null) {
			pendingSpeech = speech;
			pendingSpeechTime = SystemClock.elapsedRealtime();
			return TextToSpeech.SUCCESS;
		}
		if (mTts == null && allowRecovery && recoveryAttempted) {
			recoverEngine(speech);
			return TextToSpeech.SUCCESS;
		}
		if (mTts != null && speechAllowed) {
			if (ttsRequests++ == 0) {
				requestAudioFocus();
				mTts.setAudioAttributes(new AudioAttributes.Builder()
						.setUsage(settings.AUDIO_USAGE[settings.AUDIO_MANAGER_STREAM.getModeValue(app.getRoutingHelper().getAppMode())].get())
						.setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
						.build());
				// Delay first prompt of each batch to allow BT SCO link being established, or when VOICE_PROMPT_DELAY is set >0 for the other stream types
				if (app != null) {
					Integer streamModeValue = settings.AUDIO_MANAGER_STREAM.getModeValue(app.getRoutingHelper().getAppMode());
					OsmandPreference<Integer> pref = settings.VOICE_PROMPT_DELAY[streamModeValue];
					int vpd = pref == null ? 0 : pref.getModeValue(app.getRoutingHelper().getAppMode());
					if (vpd > 0) {
						ttsRequests++;
						mTts.playSilentUtterance(vpd, TextToSpeech.QUEUE_ADD, newUtteranceId());
					}
				}
			}
			log.debug("ttsRequests=" + ttsRequests);
			params.put(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, newUtteranceId());
			if (AudioFocusHelperImpl.playbackAuthorized) {
				if (mTts.speak(speech, TextToSpeech.QUEUE_ADD, params) == TextToSpeech.ERROR) {
					// Not queued (the engine is unbound or died), so no completion callback will come
					stop();
					if (allowRecovery) {
						recoverEngine(speech);
					}
					return TextToSpeech.ERROR;
				}
				consecutiveRecoveryFailures = 0;
			} else {
				stop();
			}
			// Audio focus will be released when onUtteranceCompleted() completed is called by the TTS engine.
		}
		return TextToSpeech.SUCCESS;
	}

	private void recoverEngine(@NonNull String speech) {
		long now = SystemClock.elapsedRealtime();
		if (consecutiveRecoveryFailures >= MAX_RECOVERY_FAILURES || now < nextRecoveryTime) {
			log.warn("TTS recovery suppressed by consecutive failure limit or cooldown");
			return;
		}
		recoveryAttempted = true;
		recoveryStartedAt = now;
		TextToSpeech previous = mTts;
		mTts = null;
		speechAllowed = false;
		pendingSpeech = speech;
		pendingSpeechTime = SystemClock.elapsedRealtime();
		CompletableFuture<TextToSpeech> recovery = new CompletableFuture<>();
		recoveringTts = recovery;
		recoveryTimeout = () -> runRecoveryTask(() -> finishRecovery(recovery, null, TextToSpeech.ERROR));
		recoveryTimeoutHandler.postDelayed(recoveryTimeout, RECOVERY_TIMEOUT_MS);
		log.warn("Starting TTS recovery after " + consecutiveRecoveryFailures + " consecutive failures");
		runRecoveryTask(() -> {
			try {
				if (previous != null) {
					previous.shutdown();
				}
				CompletableFuture<Integer> initialized = new CompletableFuture<>();
				TextToSpeech tts = new TextToSpeech(app, initialized::complete);
				recovery.complete(tts);
				initialized.thenAccept(status -> runRecoveryTask(() -> finishRecovery(recovery, tts, status)));
			} catch (RuntimeException e) {
				log.error("Failed to reconnect TTS", e);
				recovery.completeExceptionally(e);
				finishRecovery(recovery, null, TextToSpeech.ERROR);
			}
		});
	}

	private void runRecoveryTask(@NonNull Runnable task) {
		new Thread(task, "OsmAndTTSRecovery").start();
	}

	private synchronized void finishRecovery(@NonNull CompletableFuture<TextToSpeech> recovery, @Nullable TextToSpeech tts, int status) {
		if (recoveringTts != recovery) {
			return; // Cancellation already arranged shutdown of this detached engine.
		}
		nextRecoveryTime = SystemClock.elapsedRealtime() + RECOVERY_RETRY_DELAY_MS;
		if (status != TextToSpeech.SUCCESS || tts == null
				|| SystemClock.elapsedRealtime() - recoveryStartedAt >= RECOVERY_TIMEOUT_MS) {
			consecutiveRecoveryFailures++;
			cancelRecovery();
			ttsVoiceStatus = "NO INIT SUCCESS";
			ttsVoiceUsed = "-";
			log.warn("TTS recovery failed or timed out");
			app.showToastMessage(R.string.tts_initialization_error);
			return;
		}
		cancelRecoveryTimeout();
		recoveringTts = null;
		String speech = pendingSpeech;
		pendingSpeech = null;
		ttsVoiceStatus = "-";
		ttsVoiceUsed = "-";
		mTts = tts;
		setCompletionListener(tts);
		onSuccessfulTtsInit(new LocaleBuilder(app, tts, language).buildLocale(), cSpeechRate);
		if (speech != null && SystemClock.elapsedRealtime() - pendingSpeechTime <= RECOVERY_PROMPT_MAX_AGE_MS) {
			log.info("TTS engine reconnected; retrying pending voice prompt");
			if (speak(speech, false) == TextToSpeech.ERROR) {
				consecutiveRecoveryFailures++;
				log.warn("TTS recovery replay was rejected");
				app.showToastMessage(R.string.tts_initialization_error);
				return;
			}
		}
		consecutiveRecoveryFailures = 0;
	}

	private void cancelRecovery() {
		cancelRecoveryTimeout();
		if (recoveringTts != null) {
			// Dispose the candidate even if its constructor returns after cancellation.
			recoveringTts.thenAccept(this::shutdownAsync);
			recoveringTts = null;
		}
		pendingSpeech = null;
	}

	private void cancelRecoveryTimeout() {
		if (recoveryTimeout != null) {
			recoveryTimeoutHandler.removeCallbacks(recoveryTimeout);
			recoveryTimeout = null;
		}
	}

	private void shutdownAsync(@NonNull TextToSpeech tts) {
		// A detached engine must not release audio focus/SCO now owned by another player.
		new Thread(() -> {
			try {
				tts.shutdown();
			} catch (RuntimeException e) {
				log.error("Failed to shut down detached TTS", e);
			}
		}, "OsmAndTTSShutdown").start();
	}

	private void sendAlertToPebble(@NonNull String bld) {
		Intent i = new Intent("com.getpebble.action.SEND_NOTIFICATION");
		Map<String, Object> data = new HashMap<>();
		data.put("title", "Voice");
		data.put("body", bld);
		JSONObject jsonData = new JSONObject(data);
		String notificationData = new JSONArray().put(jsonData).toString();
		i.putExtra("messageType", PEBBLE_ALERT);
		i.putExtra("sender", "OsmAnd");
		i.putExtra("notificationData", notificationData);
		if (app != null) {
			app.sendBroadcast(i);
			log.info("Send message to pebble " + bld);
		}
	}

	@NonNull
	@Override
	public CommandBuilder newCommandBuilder() {
		JsCommandBuilder commandBuilder = new JsCommandBuilder(this);
		commandBuilder.setJSContext(jsScope);
		commandBuilder.setParameters(settings.METRIC_SYSTEM.get().toTTSString(), true);
		return commandBuilder;
	}

	@Override
	public void updateAudioStream(int streamType) {
		super.updateAudioStream(streamType);
		params.put(TextToSpeech.Engine.KEY_PARAM_STREAM, streamType + "");
	}

	@Override
	public synchronized void stop() {
		// A cancelled direction must not be replayed after the engine reconnects.
		pendingSpeech = null;
		resetRequests();
		// Before onInit the engine connection is still being set up under TextToSpeech's internal lock, so
		// stop() would wait for a slow engine on the main thread (ANR). Nothing can be speaking before onInit.
		if (mTts != null && speechAllowed) {
			mTts.stop();
		}
		abandonAudioFocus();
	}

	@Override
	public synchronized void clear() {
		cleared = true;
		super.clear();
		internalClear();
	}

	private void internalClear() {
		cancelRecovery();
		resetRequests();
		speechAllowed = false;
		if (mTts != null) {
			mTts.shutdown();
			mTts = null;
		}
		abandonAudioFocus();
		ttsVoiceStatus = "-";
		ttsVoiceUsed = "-";
	}

	private void resetRequests() {
		ttsRequests = 0;
		utteranceGeneration++;
	}

	private String newUtteranceId() {
		return utteranceGeneration + "_" + ++utteranceSequence;
	}

	@Override
	public boolean supportsStructuredStreetNames() {
		return true;
	}

	@NonNull
	public static String getTtsVoiceStatus() {
		return ttsVoiceStatus;
	}

	@NonNull
	public static String getTtsVoiceUsed() {
		return ttsVoiceUsed;
	}

	public static boolean isMyData(@NonNull File dir) {
		String name = dir.getName();
		if (!name.contains("tts")) {
			return false;
		}
		File file = getLangFile(dir);
		return file != null && file.exists();
	}

	@Nullable
	public static File getLangFile(@NonNull File dir) {
		String name = dir.getName();
		if (!name.contains("tts")) {
			return null;
		}
		String langName = name.replace(VOICE_PROVIDER_SUFFIX, "");
		return new File(dir, langName + "_" + TTSVOICE_INDEX_EXT_JS);
	}
}
