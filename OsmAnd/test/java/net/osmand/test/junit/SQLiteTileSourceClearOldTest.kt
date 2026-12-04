package net.osmand.test.junit

import android.database.sqlite.SQLiteDatabase
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.IndexConstants
import net.osmand.plus.OsmandApplication
import net.osmand.plus.resources.SQLiteTileSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.system.measureTimeMillis

/**
 * `MapLayers.updateMapSource()` calls `SQLiteTileSource.closeDB()` on the main thread on every map
 * resume. For a source with an expiry time it deleted the expired tiles and vacuumed the file
 * there, which takes seconds for a big source (ANR in `SQLiteDatabaseWrapper.execSQL`).
 */
@RunWith(AndroidJUnit4::class)
class SQLiteTileSourceClearOldTest {

	private lateinit var app: OsmandApplication
	private lateinit var file: File

	@Before
	fun setup() {
		app = InstrumentationRegistry.getInstrumentation()
			.targetContext.applicationContext as OsmandApplication
		file = File(app.getAppPath(IndexConstants.TILES_INDEX_DIR), "test_clear_old.sqlitedb")
		file.parentFile?.mkdirs()
		SQLiteDatabase.deleteDatabase(file)
	}

	@After
	fun tearDown() {
		SQLiteDatabase.deleteDatabase(file)
	}

	@Test
	fun closeDbClearsExpiredTilesOffTheCallingThread() {
		val source = createSource()
		assertTrue("time supported", source.isTimeSupported)
		assertEquals("expiration", EXPIRE_MINUTES * 60 * 1000L, source.expirationTimeMillis)

		val closeMs = whileFileIsLocked { other ->
			measureTimeMillis { source.closeDB() }.also {
				assertEquals("tiles while the write lock is held", listOf(EXPIRED_X, FRESH_X), tiles(other))
			}
		}
		assertTrue("closeDB() waited for the write lock: $closeMs ms", closeMs < BUSY_TIMEOUT_MS / 2)

		// The cleanup closes its connection once DELETE and VACUUM are done
		val deadline = SystemClock.elapsedRealtime() + WAIT_MS
		while (openFiles() > 0 && SystemClock.elapsedRealtime() < deadline) {
			Thread.sleep(50)
		}
		assertEquals("open files of ${file.name} after the cleanup", 0, openFiles())
		openOther().use { db ->
			assertEquals("tiles after the cleanup", listOf(FRESH_X), tiles(db))
			assertEquals("free pages after the cleanup", 0L, longValue(db, "PRAGMA freelist_count"))
		}
	}

	/**
	 * Since the cleanup runs in the background, Download tiles (deleteImage) and Clear tiles
	 * (deleteTiles) can start while it holds the write lock of the file. Their tasks catch nothing.
	 */
	@Test
	fun deleteImageOfLockedFileDoesNotThrow() {
		val source = createSource()
		try {
			whileFileIsLocked { other ->
				source.deleteImage(EXPIRED_X, 0, 0)
				assertEquals("tiles while the write lock is held", listOf(EXPIRED_X, FRESH_X), tiles(other))
			}
		} finally {
			source.closeConnection()
		}
	}

	@Test
	fun deleteTilesOfLockedFileDoesNotThrow() {
		val source = createSource()
		try {
			whileFileIsLocked { other ->
				source.deleteTiles(file.path)
				assertEquals("tiles while the write lock is held", listOf(EXPIRED_X, FRESH_X), tiles(other))
			}
		} finally {
			source.closeConnection()
		}
	}

	private fun createSource(): SQLiteTileSource {
		// No android_metadata table, so that auto_vacuum can still be turned off: then only VACUUM
		// gives back the pages of a deleted tile, as in sources made by other tools
		SQLiteDatabase.openDatabase(file.path, null,
			SQLiteDatabase.CREATE_IF_NECESSARY or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { db ->
			db.execSQL("PRAGMA auto_vacuum = NONE")
			db.execSQL("CREATE TABLE tiles (x int, y int, z int, s int, image blob, time long, PRIMARY KEY (x, y, z, s))")
			db.execSQL("CREATE TABLE info (tilenumbering TEXT, timecolumn TEXT, expireminutes TEXT)")
			// 'simple' numbering: the file stores the zoom as it is
			db.execSQL("INSERT INTO info VALUES ('simple', 'yes', '$EXPIRE_MINUTES')")
			db.execSQL("INSERT INTO tiles VALUES ($EXPIRED_X, 0, 0, 0, ?, 0)", arrayOf(ByteArray(TILE_BYTES)))
			db.execSQL("INSERT INTO tiles VALUES ($FRESH_X, 0, 0, 0, x'00', ?)", arrayOf(System.currentTimeMillis()))
		}
		return SQLiteTileSource(app, file, emptyList()).apply { initDatabaseIfNeeded() }
	}

	private fun openOther(): SQLiteDatabase = SQLiteDatabase.openDatabase(file.path, null,
		SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING)

	/** Holds the write lock, so a write of the source waits for it up to SQLite's busy timeout (2.5 s). */
	private fun <T> whileFileIsLocked(block: (SQLiteDatabase) -> T): T = openOther().use { other ->
		other.beginTransactionNonExclusive()
		try {
			block(other)
		} finally {
			other.endTransaction()
		}
	}

	private fun tiles(db: SQLiteDatabase): List<Int> =
		db.rawQuery("SELECT x FROM tiles ORDER BY x", null).use { cursor ->
			generateSequence { if (cursor.moveToNext()) cursor.getInt(0) else null }.toList()
		}

	private fun longValue(db: SQLiteDatabase, sql: String): Long =
		db.rawQuery(sql, null).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else -1 }

	private fun openFiles(): Int = File("/proc/self/fd").listFiles()!!.count { fd ->
		runCatching { fd.canonicalPath.contains(file.name) }.getOrDefault(false)
	}

	companion object {
		private const val EXPIRE_MINUTES = 60
		private const val EXPIRED_X = 1
		private const val FRESH_X = 2
		private const val TILE_BYTES = 64 * 1024
		private const val BUSY_TIMEOUT_MS = 2500
		private const val WAIT_MS = 10_000L
	}
}
