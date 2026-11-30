package net.osmand.test.junit

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import net.osmand.plus.backup.BackupUtils
import net.osmand.plus.settings.backend.backup.exporttype.ExportType
import net.osmand.test.common.AndroidTest
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * `OsmandSettings` keeps its registered preferences in one map, and every `CommonPreference`
 * constructor adds itself to it from the thread that creates it. `registerBooleanPreference()`
 * read it with `containsKey()` and then `get()`: when another thread resized the map in between,
 * `get()` missed the entry, and `BackupUtils.getAutoBackupTypePref()` threw a
 * `NullPointerException` on the null it returned.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class OsmandSettingsConcurrentRegistrationTest : AndroidTest() {

	companion object {
		private const val NEW_PREFERENCES = 200_000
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
			try {
				while (!stop.get()) {
					BackupUtils.getAutoBackupTypePref(app, type)
					lookups.incrementAndGet()
				}
			} catch (error: Throwable) {
				failure.set(error)
			}
		}
		reader.start()
		started.await()

		val lookupsBefore = lookups.get()
		for (i in 0 until NEW_PREFERENCES) {
			settings.registerBooleanPreference("concurrent_registration_test_$i", false)
		}
		val lookupsDuring = lookups.get() - lookupsBefore
		stop.set(true)
		reader.join()

		failure.get()?.let { throw it }
		assertTrue("No lookup ran while the preferences were registered", lookupsDuring > 0)
	}
}
