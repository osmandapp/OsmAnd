package net.osmand.plus.helpers

import android.app.LocaleManager
import android.content.ComponentCallbacks
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import android.view.View
import androidx.core.app.LocaleManagerCompat
import androidx.core.os.LocaleListCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.settings.backend.OsmandSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The app language on Android 13+, where Android keeps its own per-app language next to
 * OsmAnd's Display language setting (#25887). The per-app language is set the way
 * Android Settings > Apps > OsmAnd > Language sets it.
 */
@RunWith(AndroidJUnit4::class)
class LocaleHelperTest {

	companion object {
		// LocaleHelper.LOCALE_STATE_PREFS: the last language Android reported for the app
		private const val LOCALE_STATE_PREFS = "locale_helper"
	}

	private val instrumentation = InstrumentationRegistry.getInstrumentation()
	private lateinit var app: OsmandApplication
	private lateinit var localeHelper: LocaleHelper
	private lateinit var settingsPrefs: SharedPreferences
	private lateinit var localeState: SharedPreferences
	private lateinit var preferredLocaleId: String

	private var savedPreferredLocale: String? = null
	private lateinit var savedLocaleState: Map<String, *>
	private lateinit var savedAppLocales: LocaleListCompat
	private lateinit var systemLanguage: String
	private lateinit var appLanguage: String

	@Before
	fun setup() {
		assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
		app = instrumentation.targetContext.applicationContext as OsmandApplication
		localeHelper = app.localeHelper
		settingsPrefs = app.getSharedPreferences(OsmandSettings.getSharedPreferencesName(null), Context.MODE_PRIVATE)
		localeState = app.getSharedPreferences(LOCALE_STATE_PREFS, Context.MODE_PRIVATE)
		preferredLocaleId = app.settings.PREFERRED_LOCALE.id

		savedPreferredLocale = settingsPrefs.getString(preferredLocaleId, null)
		savedLocaleState = HashMap(localeState.all)
		savedAppLocales = LocaleManagerCompat.getApplicationLocales(app)

		systemLanguage = LocaleManagerCompat.getSystemLocales(app)[0]!!.language
		// A language other than the system one, so that the switch back to the system is visible
		appLanguage = if (systemLanguage == "de") "uk" else "de"
	}

	@After
	fun restore() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
			return
		}
		writePreferredLocale(savedPreferredLocale)
		val editor = localeState.edit().clear()
		savedLocaleState.forEach { (key, value) -> editor.putString(key, value as String) }
		editor.commit()
		setAppLocales(savedAppLocales)
		instrumentation.runOnMainSync { localeHelper.checkPreferredLocale() }
	}

	@Test
	fun systemDefaultInAppInfoResetsTheLanguage() {
		// A language in App info, which OsmAnd takes over at its next check
		setAppLocales(LocaleListCompat.forLanguageTags(appLanguage))
		instrumentation.runOnMainSync { localeHelper.checkPreferredLocale() }
		instrumentation.waitForIdleSync() // the preference listener posts its own hand-over to Android
		assertEquals(appLanguage, app.settings.PREFERRED_LOCALE.get())

		// Then System default in App info
		setAppLocales(LocaleListCompat.getEmptyLocaleList())
		instrumentation.runOnMainSync { localeHelper.checkPreferredLocale() }

		assertEquals("", app.settings.PREFERRED_LOCALE.get())
		assertNull(localeHelper.preferredLocale)
		assertEquals(systemLanguage, Locale.getDefault().language)
	}

	@Test
	fun systemDefaultInAppInfoResetsLanguageChosenInOsmAnd() {
		startOnSystemDefault()

		// Display language in OsmAnd settings. Without an activity AppCompat cannot hand the language
		// to Android, so the test does it before the hand-over runs, the way the hand-over would
		setAppLocales(LocaleListCompat.forLanguageTags(appLanguage)) { app.settings.PREFERRED_LOCALE.set(appLanguage) }

		// Then System default in App info, while the app is still running
		setAppLocales(LocaleListCompat.getEmptyLocaleList())
		instrumentation.runOnMainSync { localeHelper.checkPreferredLocale() }

		assertEquals("", app.settings.PREFERRED_LOCALE.get())
	}

	@Test
	fun keepsTheLatestOfTwoQuickChoices() {
		startOnSystemDefault()

		// Android already has the first language when its hand-over runs
		setAppLocales(LocaleListCompat.forLanguageTags(appLanguage))
		// Two changes before the main thread gets to the first hand-over, as two AIDL calls in a row
		instrumentation.runOnMainSync {
			app.settings.PREFERRED_LOCALE.set(appLanguage)
			app.settings.PREFERRED_LOCALE.set("")
		}
		instrumentation.waitForIdleSync()

		assertEquals("", app.settings.PREFERRED_LOCALE.get())
	}

	@Test
	fun languageInAppInfoReplacesSystemDefaultWhileRunning() {
		startOnSystemDefault()

		// A language in App info while OsmAnd runs on System default
		setAppLocales(LocaleListCompat.forLanguageTags(appLanguage))

		assertEquals(appLanguage, app.settings.PREFERRED_LOCALE.get())
		assertEquals(appLanguage, localeHelper.preferredLocale?.language)
	}

	@Test
	fun systemDefaultInAppInfoResetsTheLanguageEachTime() {
		startOnSystemDefault()

		repeat(2) {
			setAppLocales(LocaleListCompat.forLanguageTags(appLanguage))

			assertEquals(appLanguage, app.settings.PREFERRED_LOCALE.get())
			assertEquals(appLanguage, app.resources.configuration.locales[0].language)
			assertEquals(settingsTitle(Locale.forLanguageTag(appLanguage)), app.getString(R.string.shared_string_settings))

			setAppLocales(LocaleListCompat.getEmptyLocaleList())

			assertEquals("", app.settings.PREFERRED_LOCALE.get())
			assertNull(localeHelper.preferredLocale)
			assertEquals(systemLanguage, app.resources.configuration.locales[0].language)
			assertEquals(systemLanguage, Locale.getDefault().language)
			assertEquals(settingsTitle(localeHelper.defaultLocale), app.getString(R.string.shared_string_settings))
		}
	}

	@Test
	fun anotherLanguageInAppInfoReplacesTheFirstWhileRunning() {
		startOnSystemDefault()
		setAppLocales(LocaleListCompat.forLanguageTags(appLanguage))

		setAppLocales(LocaleListCompat.forLanguageTags("fr"))

		assertEquals("fr", app.settings.PREFERRED_LOCALE.get())
		assertEquals("fr", localeHelper.preferredLocale?.language)
		assertEquals("fr", Locale.getDefault().language)
		assertEquals(settingsTitle(Locale.FRENCH), app.getString(R.string.shared_string_settings))
	}

	@Test
	fun systemDefaultInAppInfoResetsRegionalVariant() {
		startOnSystemDefault()
		val systemLocale = localeHelper.defaultLocale
		val region = if (systemLocale.country == "GB") "US" else "GB"
		setAppLocales(LocaleListCompat.forLanguageTags("$systemLanguage-$region"))
		assertNotEquals("", app.settings.PREFERRED_LOCALE.get())

		setAppLocales(LocaleListCompat.getEmptyLocaleList())

		assertEquals("", app.settings.PREFERRED_LOCALE.get())
		assertNull(localeHelper.preferredLocale)
		assertEquals(systemLocale.stripExtensions(), app.resources.configuration.locales[0].stripExtensions())
		assertEquals(settingsTitle(systemLocale), app.getString(R.string.shared_string_settings))
	}

	@Test
	fun getLocalizedResourcesRebuildsWhenCallerConfigurationChanges() {
		setAppLocales(LocaleListCompat.getEmptyLocaleList())
		localeState.edit().clear().commit()
		writePreferredLocale(appLanguage)
		instrumentation.runOnMainSync { localeHelper.checkPreferredLocale() }

		for (orientation in listOf(Configuration.ORIENTATION_PORTRAIT, Configuration.ORIENTATION_LANDSCAPE)) {
			val context = createContext(Locale.forLanguageTag(systemLanguage)) { this.orientation = orientation }
			val resources = localeHelper.getLocalizedResources(context, context.resources)

			assertEquals(appLanguage, resources!!.configuration.locales[0].language)
			assertEquals(orientation, resources.configuration.orientation)
		}
	}

	@Test
	fun getLocalizedResourcesOverridesMismatchedContextOnSystemDefault() {
		startOnSystemDefault()

		val context = createContext(Locale.forLanguageTag(appLanguage))
		val resources = localeHelper.getLocalizedResources(context, context.resources)

		assertEquals(systemLanguage, resources!!.configuration.locales[0].language)
	}

	@Test
	fun getLocalizedResourcesRestoresRtlLayoutDirection() {
		setAppLocales(LocaleListCompat.getEmptyLocaleList())
		localeState.edit().clear().commit()
		writePreferredLocale("ar")
		instrumentation.runOnMainSync { localeHelper.checkPreferredLocale() }

		val context = createContext(Locale.forLanguageTag("ar")) { setLayoutDirection(Locale.ENGLISH) }
		val resources = localeHelper.getLocalizedResources(context, context.resources)

		assertEquals(View.LAYOUT_DIRECTION_RTL, resources!!.configuration.layoutDirection)
	}

	@Test
	fun keepsLanguageAndroidNeverReported() {
		// A key/value backup restore, an upgrade from Android 12 or a language the firmware rejected:
		// OsmAnd has a language that Android does not report and never reported
		setAppLocales(LocaleListCompat.getEmptyLocaleList())
		localeState.edit().clear().commit()
		writePreferredLocale(appLanguage)

		instrumentation.runOnMainSync { localeHelper.checkPreferredLocale() }

		assertEquals(appLanguage, app.settings.PREFERRED_LOCALE.get())
		assertEquals(appLanguage, localeHelper.preferredLocale?.language)
	}

	@Test
	fun systemDefaultIsFirstSystemLanguageWithTranslations() {
		// OsmAnd has Estonian strings, though Estonian is not in SupportedLocale
		assertEquals(Locale.forLanguageTag("et-EE"),
			localeHelper.resolveSystemLocale(LocaleListCompat.forLanguageTags("et-EE,en-US")))
		// No Maltese strings in the app, so Android uses the next system language
		assertEquals(Locale.forLanguageTag("de-DE"),
			localeHelper.resolveSystemLocale(LocaleListCompat.forLanguageTags("mt-MT,de-DE")))
	}

	private fun startOnSystemDefault() {
		writePreferredLocale("")
		localeState.edit().clear().commit()
		setAppLocales(LocaleListCompat.getEmptyLocaleList())
		instrumentation.runOnMainSync { localeHelper.checkPreferredLocale() }
	}

	private fun createContext(locale: Locale, change: Configuration.() -> Unit = {}): Context {
		val config = Configuration(app.baseContext.resources.configuration)
		config.setLocale(locale)
		config.change()
		return app.createConfigurationContext(config)
	}

	private fun settingsTitle(locale: Locale): String =
		createContext(locale).getString(R.string.shared_string_settings)

	// Writes the file as a backup restore does, without the listener that hands the language to Android
	private fun writePreferredLocale(value: String?) {
		val editor = settingsPrefs.edit()
		if (value == null) editor.remove(preferredLocaleId) else editor.putString(preferredLocaleId, value)
		editor.commit()
	}

	// Sets the language as App info does, right after beforeChange on the main thread. When the language the app gets
	// changes, waits until Android has passed it to the running app and the app has handled it, so that no change
	// reaches a later step
	private fun setAppLocales(locales: LocaleListCompat, beforeChange: () -> Unit = {}) {
		val systemLocale = LocaleManagerCompat.getSystemLocales(app)[0]
		val appLocale = { list: LocaleListCompat -> if (list.isEmpty) systemLocale else list[0] }
		val changes = appLocale(locales) != appLocale(LocaleManagerCompat.getApplicationLocales(app))
		// Android may add the system regional preferences to the app language as extensions
		val expectedLocale = appLocale(locales)!!.stripExtensions()
		val delivered = CountDownLatch(1)
		val callbacks = object : ComponentCallbacks {
			override fun onConfigurationChanged(newConfig: Configuration) {
				if (newConfig.locales[0].stripExtensions() == expectedLocale) {
					delivered.countDown()
				}
			}

			override fun onLowMemory() {}
		}
		app.registerComponentCallbacks(callbacks)
		try {
			instrumentation.runOnMainSync {
				beforeChange()
				app.getSystemService(LocaleManager::class.java).applicationLocales = locales.unwrap() as LocaleList
			}
			assertEquals(locales, LocaleManagerCompat.getApplicationLocales(app))
			if (changes) {
				assertTrue("Android did not pass the language to the app", delivered.await(10, TimeUnit.SECONDS))
			}
		} finally {
			app.unregisterComponentCallbacks(callbacks)
		}
		instrumentation.waitForIdleSync()
	}
}
