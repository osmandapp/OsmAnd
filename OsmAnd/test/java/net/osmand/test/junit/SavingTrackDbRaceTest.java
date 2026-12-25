package net.osmand.test.junit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;
import androidx.test.platform.app.InstrumentationRegistry;

import net.osmand.Location;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.plugins.monitoring.OsmandMonitoringPlugin;
import net.osmand.plus.plugins.monitoring.SaveGpxResult;
import net.osmand.plus.plugins.monitoring.SavingTrackHelper;
import net.osmand.plus.shared.SharedUtil;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * Repro for OsmAnd-Issues#1496: SavingTrackHelper closes the shared SQLiteDatabase after every
 * operation, but collectRecordedData() and getLastTrackPointTime() are not synchronized with
 * saveRecordedData(). Since #22853 collectRecordedData() swallows the IllegalStateException of
 * a database closed by another thread, so saveRecordedData() can write an incomplete GPX and
 * then clearRecordedData(true) deletes every recorded point from the database.
 *
 * Thread B reads the recording like SaveCurrentTrackTask (collectRecordedData) and an AIDL
 * client asking for the recording info (getLastTrackPointTime), thread A saves the recording
 * (saveDataToGpx). Every save must write all inserted points and leave none in the database.
 * The race is not forced: without the fix about 1 iteration in 3 loses the whole track.
 *
 * The test empties the recording tables of the app, so it is skipped over a real recording.
 */
@LargeTest
@RunWith(AndroidJUnit4.class)
public class SavingTrackDbRaceTest {

	private static final String TAG = "Race1496";
	private static final int POINTS = 10_000;
	private static final int ITERATIONS = 20;
	private static final int QUEUED_ROWS = 200;
	private static final long BASE_TIME = 1764583200000L; // 2025-12-01 10:00 UTC
	private static final long TIMEOUT_MS = 60_000;

	@Test
	public void concurrentCollectDoesNotLoseRecordedPoints() throws Exception {
		OsmandApplication app = (OsmandApplication) InstrumentationRegistry.getInstrumentation()
				.getTargetContext().getApplicationContext();
		// AppInitializer saves or loads the recording at start
		waitUntil("application initialization", () -> !app.isApplicationInitializing());
		SavingTrackHelper helper = app.getSavingTrackHelper();
		assumeFalse("a trip is being recorded or not saved yet",
				helper.getIsRecording() || helper.hasDataToSave());
		File dir = new File(app.getCacheDir(), "race1496/rec");

		int failedIterations = 0;
		AtomicInteger collectCalls = new AtomicInteger();
		try {
			for (int i = 0; i < ITERATIONS; i++) {
				removeSavedTracks(app, dir.getParentFile());
				dir.mkdirs();
				resetDb(helper, POINTS);

				AtomicBoolean stop = new AtomicBoolean();
				Thread collector = new Thread(() -> {
					while (!stop.get()) {
						helper.collectRecordedData();
						collectCalls.incrementAndGet();
						helper.getLastTrackPointTime();
					}
				});
				SaveGpxResult result;
				try {
					int before = collectCalls.get();
					collector.start();
					waitUntil("collector running", () -> collectCalls.get() >= before + 2);
					result = helper.saveDataToGpx(dir);
				} finally {
					stop.set(true);
					collector.join(TIMEOUT_MS);
				}
				assertFalse("collector did not stop", collector.isAlive());

				int written = countTrkpt(dir);
				int left = countDbRows(helper);
				if (written != POINTS || left != 0 || !result.getWarnings().isEmpty()) {
					failedIterations++;
					Log.w(TAG, "iteration " + i + ": inserted " + POINTS + ", written to GPX " + written
							+ ", left in DB " + left + ", lost " + (POINTS - written - left)
							+ ", warnings " + result.getWarnings());
				}
			}
		} finally {
			removeSavedTracks(app, dir.getParentFile());
			resetDb(helper, 0);
		}
		Log.i(TAG, "iterations " + ITERATIONS + ", failed " + failedIterations
				+ ", collect calls " + collectCalls.get());
		assertEquals("iterations that did not save every recorded point", 0, failedIterations);
	}

	@Test
	public void saveIncludesQueuedPoints() throws Exception {
		OsmandApplication app = (OsmandApplication) InstrumentationRegistry.getInstrumentation()
				.getTargetContext().getApplicationContext();
		waitUntil("application initialization", () -> !app.isApplicationInitializing());
		SavingTrackHelper helper = app.getSavingTrackHelper();
		assumeFalse("a trip is being recorded or not saved yet",
				helper.getIsRecording() || helper.hasDataToSave());
		OsmandMonitoringPlugin plugin = PluginsHelper.getPlugin(OsmandMonitoringPlugin.class);
		boolean pluginActive = plugin.isActive();
		File dir = new File(app.getCacheDir(), "race1496/rec");
		dir.mkdirs();
		try {
			PluginsHelper.enablePluginIfNeeded(null, app, plugin, true);
			plugin.setRecordingTrack(true);
			for (int i = 0; i < QUEUED_ROWS; i++) {
				helper.startNewSegment();
			}
			Location location = new Location("test", 52.5163, 13.3777);
			location.setTime(System.currentTimeMillis());
			location.setAccuracy(1);
			location.setSpeed(10);
			helper.updateLocation(location, null);
			plugin.setRecordingTrack(false);
			helper.saveDataToGpx(dir);
			assertEquals("queued point in the saved file", 1, countTrkpt(dir));
		} finally {
			plugin.setRecordingTrack(false);
			PluginsHelper.enablePluginIfNeeded(null, app, plugin, pluginActive);
			removeSavedTracks(app, dir.getParentFile());
			resetDb(helper, 0);
		}
	}

	private static void waitUntil(@NonNull String what, @NonNull BooleanSupplier condition)
			throws InterruptedException {
		long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
		while (!condition.getAsBoolean()) {
			assertTrue("timed out waiting for " + what, SystemClock.elapsedRealtime() < deadline);
			Thread.sleep(1);
		}
	}

	// under the helper's lock like its own database operations, so that no other thread closes the database meanwhile
	private static void resetDb(@NonNull SavingTrackHelper helper, int points) {
		synchronized (helper) {
			SQLiteDatabase db = helper.getWritableDatabase();
			try {
				db.execSQL("DELETE FROM track");
				db.execSQL("DELETE FROM point");
				db.beginTransaction();
				try {
					for (int k = 0; k < points; k++) {
						db.execSQL("INSERT INTO track (lat, lon, altitude, speed, hdop, date, heading, plugins_info)"
										+ " VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
								new Object[] {50.45 + k * 1e-5, 30.52 + k * 1e-5, 100.0, 1.5, 5.0,
										BASE_TIME + k * 1000L, null, null});
					}
					db.setTransactionSuccessful();
				} finally {
					db.endTransaction();
				}
			} finally {
				db.close();
			}
		}
	}

	private static int countDbRows(@NonNull SavingTrackHelper helper) {
		synchronized (helper) {
			SQLiteDatabase db = helper.getReadableDatabase();
			try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM track", null)) {
				return c.moveToFirst() ? c.getInt(0) : 0;
			} finally {
				db.close();
			}
		}
	}

	private static int countTrkpt(@NonNull File file) throws IOException {
		int n = 0;
		File[] files = file.listFiles();
		if (files != null) {
			for (File f : files) {
				if (f.isDirectory()) {
					n += countTrkpt(f);
				} else if (f.getName().endsWith(".gpx")) {
					String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
					for (int p = s.indexOf("<trkpt"); p >= 0; p = s.indexOf("<trkpt", p + 6)) {
						n++;
					}
				}
			}
		}
		return n;
	}

	// saveDataToGpx() also adds every saved file to the app's GPX database
	private static void removeSavedTracks(@NonNull OsmandApplication app, @NonNull File f) {
		File[] files = f.listFiles();
		if (files != null) {
			for (File c : files) {
				removeSavedTracks(app, c);
			}
		}
		if (f.getName().endsWith(".gpx")) {
			app.getGpxDbHelper().remove(SharedUtil.kFile(f));
		}
		f.delete();
	}
}
