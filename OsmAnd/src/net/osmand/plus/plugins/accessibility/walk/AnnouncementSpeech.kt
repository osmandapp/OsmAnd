package net.osmand.plus.plugins.accessibility.walk

import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import java.util.Locale

/**
 * The speech engine of the walk announcements. Not the navigation voice: it may be a recorded one, which cannot say
 * free text, and the announcements must also work without navigation. Use it from the UI thread.
 */
class AnnouncementSpeech(private val app: OsmandApplication) {

	private var tts: TextToSpeech? = null
	private var ready = false
	/** Said once the engine is ready. */
	private val pending = mutableListOf<String>()

	fun speak(text: String) {
		val engine = tts
		when {
			engine == null -> {
				pending.add(text)
				tts = TextToSpeech(app) { status -> onInit(status) }
			}
			ready -> say(engine, text)
			else -> pending.add(text)
		}
	}

	fun shutdown() {
		tts?.shutdown()
		tts = null
		ready = false
		pending.clear()
	}

	private fun onInit(status: Int) {
		val engine = tts ?: return
		if (status != TextToSpeech.SUCCESS) {
			LOG.error("Text to speech initialization failed: $status")
			return
		}
		ready = true
		engine.setAudioAttributes(AudioAttributes.Builder()
			.setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
			.setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
			.build())
		engine.language = app.localeHelper.preferredLocale ?: Locale.getDefault()
		pending.forEach { say(engine, it) }
		pending.clear()
	}

	private fun say(engine: TextToSpeech, text: String) {
		engine.setSpeechRate(app.settings.SPEECH_RATE.get())
		// Queued, not flushed: a metro entrance and the next junction can come at the same check, both must be heard
		engine.speak(text, TextToSpeech.QUEUE_ADD, null, UTTERANCE_ID)
	}

	private companion object {
		val LOG = PlatformUtil.getLog(AnnouncementSpeech::class.java)
		const val UTTERANCE_ID = "walk_announcement"
	}
}
