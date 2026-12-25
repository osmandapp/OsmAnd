package net.osmand.test.junit;

import static java.util.concurrent.TimeUnit.MILLISECONDS;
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
import net.osmand.plus.plugins.monitoring.SaveGpxResult;
import net.osmand.plus.plugins.monitoring.SavingTrackHelper;
import net.osmand.plus.shared.SharedUtil;
import net.osmand.shared.gpx.primitives.WptPt;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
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
	private static final long BASE_TIME = 1764583200000L; // 2025-12-01 10:00 UTC
	private static final long TIMEOUT_MS = 60_000;

	private static final double LAT = 52.0;
	private static final double LON = 19.0;
	private static final double STEP_DEG = 0.001; // about 111 m north
	private static final long STEP_MS = 2000;

	// OsmAnd-Issues#3475 TC-04, a regression of #27433: a save must include the points still waiting for the writer,
	// which otherwise leaves them as a new recording nobody started
	@Test
	public void saveIncludesPointsQueuedBeforeIt() throws Exception {
		OsmandApplication app = getAppWithoutRecording();
		SavingTrackHelper helper = app.getSavingTrackHelper();
		ExecutorService writer = getTrackWriter(helper);
		File dir = new File(app.getCacheDir(), "race3475/rec");
		CountDownLatch release = new CountDownLatch(1);
		try {
			long start = System.currentTimeMillis() - TIMEOUT_MS; // in the past: a clear deletes the points up to now
			record(helper, start, 0);
			writer.submit(() -> release.await(TIMEOUT_MS, MILLISECONDS)); // the writer is busy
			record(helper, start, 1);
			record(helper, start, 2);
			Thread save = new Thread(() -> helper.saveDataToGpx(dir));
			save.start();
			// the save either finished without the queued points or waits for them: only now let the writer go on
			waitUntil("save finished or waiting", () -> save.getState() == Thread.State.TERMINATED
					|| save.getState() == Thread.State.WAITING);
			release.countDown();
			save.join(TIMEOUT_MS);
			assertFalse("save did not finish", save.isAlive());
			writer.submit(() -> {}).get();

			assertEquals("points in the saved track", 3, countTrkpt(dir));
			assertEquals("points left as a new recording", 0, countDbRows(helper));
		} finally {
			release.countDown();
			clearRecording(helper, writer);
			removeSavedTracks(app, dir.getParentFile());
		}
	}

	// OsmAnd-Issues#3475 TC-08, a regression of #27433: the points that wait out a save go into the next
	// recording, so their distance and time must count there, not before the save resets the counters
	@Test
	public void pointsRecordedDuringSaveCountInNextRecording() throws Exception {
		SavingTrackHelper helper = getAppWithoutRecording().getSavingTrackHelper();
		ExecutorService writer = getTrackWriter(helper);
		try {
			long start = System.currentTimeMillis() - TIMEOUT_MS;
			record(helper, start, 0);
			Thread writerThread = writer.submit(Thread::currentThread).get();
			// stands for a save started before points 1 and 2: it holds the lock and clears the recording at its end
			synchronized (helper) {
				record(helper, start, 1);
				record(helper, start, 2);
				waitUntil("writer waiting for the lock", () -> writerThread.getState() == Thread.State.BLOCKED);
				helper.clearRecordedData(true);
			}
			writer.submit(() -> {}).get();

			float[] step1 = new float[1];
			float[] step2 = new float[1];
			Location.distanceBetween(LAT, LON, LAT + STEP_DEG, LON, step1);
			Location.distanceBetween(LAT + STEP_DEG, LON, LAT + 2 * STEP_DEG, LON, step2);
			assertEquals("points of the new recording", 2, countDbRows(helper));
			assertEquals("distance of the new recording", step1[0] + step2[0], helper.getDistance(), 0.01f);
			assertEquals("duration of the new recording", 2 * STEP_MS, helper.getDuration());
		} finally {
			clearRecording(helper, writer);
		}
	}

	@Test
	public void concurrentCollectDoesNotLoseRecordedPoints() throws Exception {
		OsmandApplication app = getAppWithoutRecording();
		SavingTrackHelper helper = app.getSavingTrackHelper();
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

	@NonNull
	private static OsmandApplication getAppWithoutRecording() throws InterruptedException {
		OsmandApplication app = (OsmandApplication) InstrumentationRegistry.getInstrumentation()
				.getTargetContext().getApplicationContext();
		// AppInitializer saves or loads the recording at start
		waitUntil("application initialization", () -> !app.isApplicationInitializing());
		SavingTrackHelper helper = app.getSavingTrackHelper();
		assumeFalse("a trip is being recorded or not saved yet",
				helper.getIsRecording() || helper.hasDataToSave());
		return app;
	}

	// a point as updateLocation() passes it on after its filters: point i is STEP_DEG north of point i - 1
	private static void record(@NonNull SavingTrackHelper helper, long start, int i) throws ReflectiveOperationException {
		WptPt point = new WptPt(LAT + i * STEP_DEG, LON);
		point.setTime(start + i * STEP_MS);
		Method insertData = SavingTrackHelper.class.getDeclaredMethod("insertData", WptPt.class, String.class);
		insertData.setAccessible(true);
		insertData.invoke(helper, point, null);
	}

	private static void clearRecording(@NonNull SavingTrackHelper helper, @NonNull ExecutorService writer)
			throws Exception {
		writer.submit(() -> {}).get();
		InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {}); // the points passed to the main thread
		helper.clearRecordedData(true);
	}

	// the single thread that writes the recorded points, to keep it busy or to wait until it has written them
	@NonNull
	private static ExecutorService getTrackWriter(@NonNull SavingTrackHelper helper) throws ReflectiveOperationException {
		Field field = SavingTrackHelper.class.getDeclaredField("trackWriter");
		field.setAccessible(true);
		return (ExecutorService) field.get(helper);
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
