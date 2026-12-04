package net.osmand.test.junit

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.Location
import net.osmand.plus.OsmandApplication
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.plugins.monitoring.OsmandMonitoringPlugin
import net.osmand.plus.plugins.monitoring.SaveGpxResult
import net.osmand.plus.plugins.monitoring.SavingTrackHelper
import net.osmand.plus.settings.backend.preferences.CommonPreference
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.shared.SharedUtil
import net.osmand.shared.io.KFile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * ANR with the main thread blocked on the monitor in `SavingTrackHelper.execWithClose()` (crash
 * reports of 28-30.11.2026). A location recorded on the main thread inserts its row under the
 * helper's monitor, and `saveDataToGpx()` holds that monitor while it reads the whole recording,
 * writes the GPX file and clears the database - seconds for a long recording. "Save and continue"
 * keeps recording during that save, and the save of an old recording at start-up runs while new
 * fixes arrive, so the main thread waited for the whole save.
 *
 * The save is held inside `saveDataToGpx()` by the directory it is given, whose `mkdirs()` - its
 * first call under the monitor - waits until the test lets it go.
 */
@RunWith(AndroidJUnit4::class)
class SavingTrackHelperSaveTest {

	companion object {
		private const val RECORDED_POINTS = 1_000
		private const val MAIN_THREAD_WAIT_MS = 3_000L
		private const val WAIT_TIMEOUT_MS = 60_000L
	}

	private lateinit var app: OsmandApplication
	private lateinit var helper: SavingTrackHelper
	private lateinit var saveDir: HeldDir
	private val mainHandler = Handler(Looper.getMainLooper())
	private val restoreActions = mutableListOf<() -> Unit>()

	@Before
	fun setup() {
		app = InstrumentationRegistry.getInstrumentation()
			.targetContext.applicationContext as OsmandApplication
		waitUntil("application initialization") { !app.isApplicationInitializing }
		helper = app.savingTrackHelper
		// The test clears the recording database: never run it over a recording of the app's user
		assumeFalse("the app has an unsaved trip recording", helper.hasDataToSave())
		saveDir = HeldDir(File(app.cacheDir, "saving-track-helper-test").path)

		val plugin = PluginsHelper.getPlugin(OsmandMonitoringPlugin::class.java)!!
		if (!plugin.isEnabled) {
			@Suppress("UNCHECKED_CAST")
			val enabledPlugins = app.settings.getPreference("enabled_plugins") as OsmandPreference<String>
			val storedPlugins = enabledPlugins.get()
			runOnMain { PluginsHelper.enablePlugin(null, app, plugin, true) }
			restoreActions += {
				runOnMain { PluginsHelper.enablePlugin(null, app, plugin, false) }
				enabledPlugins.set(storedPlugins)
			}
		}
		// Record every location the test gives, whatever the profile's recording settings are
		val settings = app.settings
		pin(settings.SAVE_GLOBAL_TRACK_TO_GPX, true)
		pin(settings.SAVE_TRACK_TO_GPX, false)
		pin(settings.SAVE_GLOBAL_TRACK_INTERVAL, 0)
		pin(settings.SAVE_TRACK_MIN_DISTANCE, 0f)
		pin(settings.SAVE_TRACK_PRECISION, 0f)
		pin(settings.SAVE_TRACK_MIN_SPEED, 0f)

		runOnMain { helper.clearRecordedData(true) }
		fillRecording()
	}

	@After
	fun tearDown() {
		if (!::saveDir.isInitialized) {
			return
		}
		saveDir.release.countDown()
		runOnMain { helper.clearRecordedData(true) }
		saveDir.walkBottomUp().forEach { file ->
			if (file.isFile) {
				app.gpxDbHelper.remove(KFile(file.absolutePath))
			}
			file.delete()
		}
		restoreActions.asReversed().forEach { it() }
	}

	@Test
	fun locationDuringSaveIsRecordedAfterItWithoutWaiting() {
		val save = startHeldSave()
		val updated = onMain { helper.updateLocation(newLocation(), null) }
		val mainWasFree = updated.await(MAIN_THREAD_WAIT_MS, TimeUnit.MILLISECONDS)
		finishSave(save, updated)

		assertTrue("updateLocation() on the main thread waited for the save", mainWasFree)
		assertSavedPoints(save.result)
		// The location came while the save held the recording: it starts the next one
		assertEquals("rows of the next recording", 1, countTrackRows())
		assertEquals("points of the next recording", 1, helper.trkPoints)
	}

	@Test
	fun locationBeforePauseDuringSaveIsRecorded() {
		val save = startHeldSave()
		onMain { helper.updateLocation(newLocation(), null) }
		// The user pauses the recording while the save still runs
		val paused = onMain { app.settings.SAVE_GLOBAL_TRACK_TO_GPX.set(false) }
		val mainWasFree = paused.await(MAIN_THREAD_WAIT_MS, TimeUnit.MILLISECONDS)
		finishSave(save, paused)

		assertTrue("updateLocation() on the main thread waited for the save", mainWasFree)

		assertSavedPoints(save.result)
		assertEquals("rows of the next recording", 1, countTrackRows())
		assertEquals("points of the next recording", 1, helper.trkPoints)
	}

	private class HeldDir(path: String) : File(path) {
		val entered = CountDownLatch(1)
		val release = CountDownLatch(1)

		override fun mkdirs(): Boolean {
			entered.countDown()
			release.await(WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
			return super.mkdirs()
		}
	}

	private class Save(val thread: Thread) {
		@Volatile
		var result: SaveGpxResult? = null
	}

	private fun startHeldSave(): Save {
		lateinit var save: Save
		save = Save(Thread({ save.result = helper.saveDataToGpx(saveDir) }, "save-recording"))
		save.thread.start()
		assertTrue("the save did not start", saveDir.entered.await(WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS))
		// The save thread now waits inside saveDataToGpx(), holding the recording database
		assertTrue(save.thread.isAlive)
		return save
	}

	private fun finishSave(save: Save, lastMainAction: CountDownLatch) {
		saveDir.release.countDown()
		save.thread.join(WAIT_TIMEOUT_MS)
		assertFalse("save not finished in $WAIT_TIMEOUT_MS ms", save.thread.isAlive)
		assertTrue(lastMainAction.await(WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS))
		// Let the main thread run what the save left for it
		InstrumentationRegistry.getInstrumentation().waitForIdleSync()
	}

	private fun assertSavedPoints(result: SaveGpxResult?) {
		assertTrue(result?.warnings.toString(), result != null && result.warnings.isEmpty())
		val files = saveDir.walk().filter { it.isFile && it.name.endsWith(".gpx") }.toList()
		val points = files.sumOf { SharedUtil.loadGpxFile(it).getAllSegmentsPoints().size }
		assertEquals("points in the saved files $files", RECORDED_POINTS, points)
	}

	private fun newLocation() = Location("gps", 50.4501, 30.5234).apply { time = System.currentTimeMillis() }

	private fun fillRecording() {
		val lat = 50.4501
		val lon = 30.5234
		val step = 15 / (111_320 * 0.6374)
		val end = System.currentTimeMillis() - 60_000
		synchronized(helper) {
			val db = helper.writableDatabase
			try {
				db.beginTransaction()
				val insert = db.compileStatement("INSERT INTO track (lat, lon, altitude, speed, hdop, date) "
						+ "VALUES (?, ?, 150, 15, 5, ?)")
				for (i in 0 until RECORDED_POINTS) {
					insert.bindDouble(1, lat)
					insert.bindDouble(2, lon + i * step)
					insert.bindLong(3, end - (RECORDED_POINTS - i) * 1000L)
					insert.executeInsert()
				}
				db.setTransactionSuccessful()
			} finally {
				db.endTransaction()
				db.close()
			}
		}
	}

	private fun countTrackRows(): Int {
		synchronized(helper) {
			val db = helper.readableDatabase
			try {
				db.rawQuery("SELECT COUNT(*) FROM track", null).use {
					it.moveToFirst()
					return it.getInt(0)
				}
			} finally {
				db.close()
			}
		}
	}

	private fun <T> pin(preference: CommonPreference<T>, value: T) {
		val old = preference.get()
		preference.set(value)
		restoreActions += { preference.set(old) }
	}

	private fun onMain(action: () -> Unit): CountDownLatch {
		val done = CountDownLatch(1)
		mainHandler.post {
			action()
			done.countDown()
		}
		return done
	}

	private fun runOnMain(action: () -> Unit) {
		InstrumentationRegistry.getInstrumentation().runOnMainSync(action)
	}

	private fun waitUntil(what: String, condition: () -> Boolean) {
		val deadline = SystemClock.elapsedRealtime() + WAIT_TIMEOUT_MS
		while (!condition()) {
			if (SystemClock.elapsedRealtime() > deadline) {
				throw AssertionError("Timed out waiting for $what")
			}
			SystemClock.sleep(5)
		}
	}
}
