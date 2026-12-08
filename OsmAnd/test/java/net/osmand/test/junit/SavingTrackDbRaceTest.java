package net.osmand.test.junit;

import static org.junit.Assert.assertEquals;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.plugins.monitoring.SavingTrackHelper;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Repro for OsmAnd-Issues#1496: SavingTrackHelper closes the shared SQLiteDatabase after every
 * operation, but collectRecordedData() is not synchronized with saveRecordedData(). Since
 * #22853 collectRecordedData() swallows the IllegalStateException of a database closed by
 * another thread, so saveRecordedData() can write an incomplete GPX and then
 * clearRecordedData(true) deletes every recorded point from the database.
 *
 * Thread B does what SaveCurrentTrackTask does (collectRecordedData), thread A saves the
 * recording (saveDataToGpx). Points lost = inserted - written to GPX - still in the database.
 */
@RunWith(AndroidJUnit4.class)
public class SavingTrackDbRaceTest {

	private static final String TAG = "Race1496";
	private static final int POINTS = 2000;
	private static final int ITERATIONS = 60;
	private static final long BASE_TIME = 1764583200000L; // 2025-12-01 10:00 UTC, one day file

	@Test
	public void concurrentCollectDoesNotLoseRecordedPoints() throws Exception {
		OsmandApplication app = (OsmandApplication) InstrumentationRegistry.getInstrumentation()
				.getTargetContext().getApplicationContext();
		SavingTrackHelper helper = app.getSavingTrackHelper();
		File dir = new File(app.getCacheDir(), "race1496/rec");

		int lossIterations = 0;
		int lostPoints = 0;
		AtomicInteger collectCalls = new AtomicInteger();
		for (int i = 0; i < ITERATIONS; i++) {
			deleteRecursively(dir.getParentFile());
			dir.mkdirs();
			resetDb(helper);

			AtomicBoolean stop = new AtomicBoolean();
			Thread collector = new Thread(() -> {
				while (!stop.get()) {
					helper.collectRecordedData();
					collectCalls.incrementAndGet();
				}
			});
			int before = collectCalls.get();
			collector.start();
			while (collectCalls.get() < before + 2) {
				Thread.sleep(1);
			}
			helper.saveDataToGpx(dir);
			stop.set(true);
			collector.join();

			int written = countTrkpt(dir);
			int left = countDbRows(helper);
			if (written + left < POINTS) {
				lossIterations++;
				lostPoints += POINTS - written - left;
				Log.w(TAG, "iteration " + i + ": inserted " + POINTS + ", written to GPX " + written
						+ ", left in DB " + left + " -> LOST " + (POINTS - written - left));
			}
		}
		Log.i(TAG, "iterations " + ITERATIONS + ", with loss " + lossIterations + ", lost points "
				+ lostPoints + ", collect calls " + collectCalls.get());
		deleteRecursively(dir.getParentFile());
		assertEquals("iterations that lost recorded points", 0, lossIterations);
	}

	private static void resetDb(@NonNull SavingTrackHelper helper) {
		SQLiteDatabase db = helper.getWritableDatabase();
		try {
			db.execSQL("DELETE FROM track");
			db.execSQL("DELETE FROM point");
			db.beginTransaction();
			try {
				for (int k = 0; k < POINTS; k++) {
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

	private static int countDbRows(@NonNull SavingTrackHelper helper) {
		SQLiteDatabase db = helper.getReadableDatabase();
		try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM track", null)) {
			return c.moveToFirst() ? c.getInt(0) : 0;
		} finally {
			db.close();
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

	private static void deleteRecursively(@NonNull File f) {
		File[] files = f.listFiles();
		if (files != null) {
			for (File c : files) {
				deleteRecursively(c);
			}
		}
		f.delete();
	}
}
