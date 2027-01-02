package net.osmand.plus.voice;

import static net.osmand.IndexConstants.TTSVOICE_INDEX_EXT_JS;
import static net.osmand.IndexConstants.VOICE_PROVIDER_SUFFIX;

import android.content.Intent;
import android.media.AudioAttributes;
import android.os.Build;
import android.speech.tts.TextToSpeech;
import android.speech.tts.TextToSpeech.OnUtteranceCompletedListener;
import android.speech.tts.Voice;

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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class JsTtsCommandPlayer extends CommandPlayer {

	private static final Log log = PlatformUtil.getLog(JsTtsCommandPlayer.class);

	private static final String PEBBLE_ALERT = "PEBBLE_ALERT";
	private static final long REJECTED_PROMPT_REPLAY_MS = 10000;

	private static TextToSpeech mTts;

	private final HashMap<String, String> params = new HashMap<>();

	/**
	 * Since TTS requests are asynchronous, playCommands() can be called before
	 * the TTS engine is done. We use this field to keep track of concurrent tts
	 * activity. Where tts activity is defined as the time between tts.speak()
	 * and the call back to onUtteranceCompletedListener().  This allows us to
	 * optimize use of requesting and abandoning audio focus.
	 */
	private static int ttsRequests;
	/**
	 * Incremented whenever ttsRequests is reset. Utterance ids carry it, so the completion callbacks of
	 * utterances that were stopped or lost before the reset do not count down the requests made after it.
	 */
	private static volatile int utteranceGeneration;
	private float cSpeechRate = 1;
	private boolean speechAllowed;
	private boolean restartedAfterError;
	@Nullable
	private CommandBuilder rejectedPrompt;
	private long rejectedPromptTime;
	@Nullable
	private TextToSpeech replacedTts;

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

	private void initializeEngine() {
		internalClear();

		if (mTts == null) {
			ttsVoiceStatus = "-";
			ttsVoiceUsed = "-";
			resetRequests();

			final TextToSpeech[] textToSpeech = new TextToSpeech[1];
			textToSpeech[0] = new TextToSpeech(app, status -> {
				if (mTts != textToSpeech[0]) {
					log.info("Obsolete TTS instance finished initializing. Shutting it down.");
					if (textToSpeech[0] != null) {
						textToSpeech[0].shutdown();
					}
					return;
				}
				if (replacedTts != null) {
					// TextToSpeech loses a shutdown() that comes while it reconnects by itself, so repeat it now
					replacedTts.shutdown();
					replacedTts = null;
				}
				if (status != TextToSpeech.SUCCESS) {
					ttsVoiceStatus = "NO INIT SUCCESS";
					internalClear();
					app.showToastMessage(R.string.tts_initialization_error);
				} else {
					TextToSpeech tts = mTts;
					if (tts != null) {
						Locale locale = new LocaleBuilder(app, tts, language).buildLocale();
						onSuccessfulTtsInit(locale, cSpeechRate);
						replayRejectedPrompt();
					}
				}
			});
			mTts = textToSpeech[0];

			mTts.setOnUtteranceCompletedListener(new OnUtteranceCompletedListener() {
				// The call back is on a binder thread.
				@Override
				public synchronized void onUtteranceCompleted(String utteranceId) {
					if (!isCurrentUtterance(utteranceId)) {
						log.debug("Completion of an utterance from before the reset: " + utteranceId);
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
	}

	private void onSuccessfulTtsInit(@NonNull Locale locale, float speechRate) {
		speechAllowed = true;
		TextToSpeech mTts = JsTtsCommandPlayer.mTts;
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
		if (mTts != null && !voiceRouter.isMute() && speechAllowed) {
			if (ttsRequests > 0 && !mTts.isSpeaking()) {
				// The engine is idle, but a completion callback never came (e.g. the engine died in the middle of
				// a prompt): the counter is stuck and the focus is still held, so this prompt would not request it.
				log.warn("TTS engine is idle with ttsRequests=" + ttsRequests + ", releasing the stale audio focus");
				resetRequests();
				abandonAudioFocus();
			}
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
				if (speak(bld.toString(), builder.getNameVoiceLanguages()) == TextToSpeech.ERROR) {
					// Not queued (the engine is unbound or died), so no completion callback will come
					stop();
					restartEngineAfterError(builder);
				} else {
					restartedAfterError = false;
				}
			} else {
				stop();
			}
			// Audio focus will be released when onUtteranceCompleted() completed is called by the TTS engine.
		}
		// #5966: TTS Utterance for debugging
		if (app != null && settings.DISPLAY_TTS_UTTERANCE.get()) {
			app.showToastMessage(bld.toString());
		}
		return execute;
	}

	private int speak(@NonNull String text, @NonNull Map<String, String> nameLanguages) {
		Voice commandVoice = nameLanguages.isEmpty() ? null : mTts.getVoice();
		if (commandVoice == null) {
			return mTts.speak(text, TextToSpeech.QUEUE_ADD, params);
		}
		for (String name : nameLanguages.keySet()) {
			text = text.replace(" " + name + " ", "\n" + name + "\n");
		}
		List<String> parts = new ArrayList<>(Arrays.asList(text.split("\n")));
		parts.removeIf(part -> part.codePoints().noneMatch(Character::isLetterOrDigit));
		ttsRequests += parts.size() - 1;
		int result = TextToSpeech.SUCCESS;
		for (String part : parts) {
			String language = nameLanguages.get(part);
			if (language != null && canSpeakLanguage(language)) {
				mTts.setLanguage(Locale.forLanguageTag(language));
			}
			result = Math.min(result, mTts.speak(part, TextToSpeech.QUEUE_ADD, params));
			mTts.setVoice(commandVoice);
		}
		return result;
	}

	@Override
	public boolean canSpeakLanguage(@NonNull String language) {
		return mTts != null && speechAllowed
				&& mTts.isLanguageAvailable(Locale.forLanguageTag(language)) >= TextToSpeech.LANG_AVAILABLE;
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
	public void stop() {
		resetRequests();
		// Before onInit the engine connection is still being set up under TextToSpeech's internal lock, so
		// stop() would wait for a slow engine on the main thread (ANR). Nothing can be speaking before onInit.
		if (mTts != null && speechAllowed) {
			mTts.stop();
		}
		abandonAudioFocus();
	}

	@Override
	public void clear() {
		super.clear();
		internalClear();
	}

	private void restartEngineAfterError(@NonNull CommandBuilder prompt) {
		if (restartedAfterError) {
			log.warn("Restarted TTS engine rejected a voice prompt too, not restarting it again");
			return;
		}
		// TextToSpeech does not bind again by itself once its engine service is gone
		log.warn("TTS engine rejected a voice prompt, restarting it");
		restartedAfterError = true;
		rejectedPrompt = prompt;
		rejectedPromptTime = System.currentTimeMillis();
		replacedTts = mTts;
		initializeEngine();
	}

	private synchronized void replayRejectedPrompt() {
		CommandBuilder prompt = rejectedPrompt;
		rejectedPrompt = null;
		// A navigation prompt that comes much later than its moment would mislead the driver
		if (prompt != null && System.currentTimeMillis() - rejectedPromptTime < REJECTED_PROMPT_REPLAY_MS) {
			log.info("Replaying the voice prompt rejected before the TTS engine restart");
			playCommands(prompt);
		}
	}

	private void internalClear() {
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

	private static void resetRequests() {
		ttsRequests = 0;
		utteranceGeneration++;
	}

	@NonNull
	private static String newUtteranceId() {
		return utteranceGeneration + "_" + System.currentTimeMillis();
	}

	private static boolean isCurrentUtterance(@Nullable String utteranceId) {
		return utteranceId != null && utteranceId.startsWith(utteranceGeneration + "_");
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
