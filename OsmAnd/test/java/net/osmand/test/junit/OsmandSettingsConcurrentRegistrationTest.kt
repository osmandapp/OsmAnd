package net.osmand.test.junit

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import net.osmand.plus.backup.BackupUtils
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.backup.exporttype.ExportType
import net.osmand.plus.settings.backend.preferences.BooleanPreference
import net.osmand.test.common.AndroidTest
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.PrintWriter
import java.io.StringWriter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * `OsmandSettings` keeps its registered preferences in one map, and every `CommonPreference`
 * constructor adds itself to it from the thread that creates it (render style and plugin
 * preferences are created off the main thread). `registerBooleanPreference()` read it with
 * `containsKey()` and then `get()`: when another thread resized the map in between, `get()` missed
 * the entry, and `BackupUtils.getAutoBackupTypePref()` threw a `NullPointerException` on the null
 * it returned.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class OsmandSettingsConcurrentRegistrationTest : AndroidTest() {

	companion object {
		private const val NEW_PREFERENCES = 200_000
		private const val REGISTRATION_TIMEOUT_MS = 10_000L
	}

	@Test
	fun lookupWhileAnotherThreadRegistersPreferences() {
		val type = ExportType.FAVORITES
		BackupUtils.getAutoBackupTypePref(app, type)

		val stop = AtomicBoolean()
		val started = CountDownLatch(1)
		val lookups = AtomicLong()
		val failure = AtomicReference<Throwable?>(null)
		val reader = Thread {
			started.countDown()
			while (!stop.get()) {
				try {
					BackupUtils.getAutoBackupTypePref(app, type)
				} catch (error: Throwable) {
					failure.set(error)
					return@Thread
				}
				lookups.incrementAndGet()
			}
		}
		reader.start()
		started.await()

		val sizeBefore = settings.registeredPreferences.size
		val lookupsBefore = lookups.get()
		for (i in 0 until NEW_PREFERENCES) {
			settings.registerBooleanPreference("concurrent_registration_test_$i", false)
		}
		val lookupsDuring = lookups.get() - lookupsBefore
		stop.set(true)
		reader.join()

		assertNull("A lookup failed while preferences were registered:\n" + stackTraceOf(failure.get()), failure.get())
		assertTrue("No lookup ran while $sizeBefore -> ${settings.registeredPreferences.size} preferences were registered",
			lookupsDuring > 0)
	}

	/**
	 * `getRegisteredPreferences()` returned a live view of the map, and `getSavedPreferences()` looped
	 * over the map itself, both without its lock: a preference registered by another thread during
	 * the loop threw `ConcurrentModificationException`.
	 */
	@Test
	fun iterateRegisteredPreferencesWhileAnotherThreadRegistersPreferences() {
		val preferences = settings.registeredPreferences.values.iterator()
		preferences.next()
		registerPreferenceOnAnotherThread()
		while (preferences.hasNext()) {
			preferences.next()
		}
	}

	@Test
	fun savedPreferencesWhileAnotherThreadRegistersPreferences() {
		val id = "concurrent_iteration_test_${System.nanoTime()}"
		val testThread = Thread.currentThread()
		val registered = AtomicBoolean()
		// getSavedPreferences() asks it whether it is set for the mode: another thread registers a preference then
		object : BooleanPreference(settings, id + "_trigger", false) {
			override fun isSetForMode(mode: ApplicationMode?): Boolean {
				if (Thread.currentThread() == testThread && registered.compareAndSet(false, true)) {
					registerPreferenceOnAnotherThread()
				}
				return super.isSetForMode(mode)
			}
		}
		// so that the loop goes on after the trigger
		BooleanPreference(settings, id + "_next", false)

		settings.getSavedPreferences(ApplicationMode.DEFAULT)
		assertTrue("getSavedPreferences() did not reach the trigger preference", registered.get())
	}

	private fun registerPreferenceOnAnotherThread() {
		val id = "concurrent_iteration_test_${System.nanoTime()}"
		assertNull("$id is registered already", settings.getPreference(id))
		val registrar = Thread { settings.registerBooleanPreference(id, false) }
		registrar.start()
		registrar.join(REGISTRATION_TIMEOUT_MS)
		assertNotNull("Another thread did not register $id during the iteration", settings.getPreference(id))
	}

	private fun stackTraceOf(throwable: Throwable?): String {
		if (throwable == null) {
			return ""
		}
		val writer = StringWriter()
		throwable.printStackTrace(PrintWriter(writer))
		return writer.toString()
	}
}
