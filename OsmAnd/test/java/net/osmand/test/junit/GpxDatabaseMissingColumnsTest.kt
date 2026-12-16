package net.osmand.test.junit

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.plus.OsmandApplication
import net.osmand.shared.api.SQLiteAPI.SQLiteConnection
import net.osmand.shared.gpx.GpxDatabase
import net.osmand.shared.gpx.GpxDatabase.Companion.GPX_DIR_TABLE_NAME
import net.osmand.shared.gpx.GpxDatabase.Companion.GPX_TABLE_NAME
import net.osmand.shared.gpx.GpxDbHelper
import net.osmand.shared.gpx.GpxDbUtils
import net.osmand.shared.gpx.GpxParameter
import net.osmand.shared.util.PlatformUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Crash loop `SQLiteException: no such column: line_style` on the main thread.
 *
 * `GpxDatabase.openConnection()` stores the new database version before it runs the upgrade, so an
 * upgrade that did not finish is never repeated: the database keeps the current version without
 * the columns added by that upgrade, and every query that names them fails on each start.
 */
@RunWith(AndroidJUnit4::class)
class GpxDatabaseMissingColumnsTest {

	companion object {
		private const val WAIT_TIMEOUT_MS = 180_000L
		private const val TEST_FILE_NAME = "GpxDatabaseMissingColumnsTest.gpx"
	}

	@Before
	fun setup() {
		val app = InstrumentationRegistry.getInstrumentation()
			.targetContext.applicationContext as OsmandApplication
		// The application must not query a table while a test takes its column away
		waitUntil("application initialization") { !app.isApplicationInitializing }
		waitUntil("GPX readers") { !GpxDbHelper.isReading() }
		// Creates or upgrades the database, the tests need one of the current version
		GpxDbHelper.getGPXDatabase().openConnection(false)?.close()
	}

	@After
	fun restoreSchema() {
		withWritableConnection { db ->
			db.execSQL("DELETE FROM $GPX_TABLE_NAME WHERE ${GpxParameter.FILE_NAME.columnName} = ?",
				arrayOf<Any?>(TEST_FILE_NAME))
			if (GpxDbUtils.hasMissingColumns(db)) {
				GpxDbUtils.repairSchema(db)
			}
		}
	}

	@Test
	fun readOnlyOpenRestoresMissingGpxColumn() {
		removeColumn(GPX_TABLE_NAME, GpxParameter.entries, GpxParameter.LINE_STYLE)
		assertAllColumnsQueried(readonly = true)
	}

	@Test
	fun writableOpenRestoresMissingGpxColumn() {
		removeColumn(GPX_TABLE_NAME, GpxParameter.entries, GpxParameter.LINE_STYLE)
		assertAllColumnsQueried(readonly = false)
	}

	@Test
	fun openRestoresMissingGpxDirColumn() {
		removeColumn(GPX_DIR_TABLE_NAME, GpxParameter.getGpxDirParameters(), GpxParameter.LINE_STYLE)
		assertAllColumnsQueried(readonly = true)
	}

	@Test
	fun openRestoresMissingGpxDirTable() {
		withWritableConnection { it.execSQL("DROP TABLE $GPX_DIR_TABLE_NAME") }
		assertAllColumnsQueried(readonly = true)
	}

	@Test
	fun openRestoresSeveralMissingColumns() {
		val removed = listOf(GpxParameter.LINE_STYLE, GpxParameter.entries.last())
		removeColumns(GPX_TABLE_NAME, GpxParameter.entries, removed)
		assertAllColumnsQueried(readonly = true)
	}

	@Test
	fun repairKeepsRowsAndRestoresIndexAndTrigger() {
		withWritableConnection { db ->
			db.execSQL("INSERT INTO $GPX_TABLE_NAME (${GpxParameter.FILE_NAME.columnName}, " +
				"${GpxParameter.FILE_DIR.columnName}) VALUES (?, ?)", arrayOf<Any?>(TEST_FILE_NAME, ""))
		}
		// Dropping the table drops its index and trigger as well
		removeColumn(GPX_TABLE_NAME, GpxParameter.entries, GpxParameter.LINE_STYLE)

		withConnection(GpxDatabase(), readonly = true) { db ->
			assertEquals("1", queryString(db, "SELECT COUNT(*) FROM $GPX_TABLE_NAME " +
				"WHERE ${GpxParameter.FILE_NAME.columnName} = ?", TEST_FILE_NAME))
			assertEquals("1", queryString(db, "SELECT COUNT(*) FROM sqlite_master " +
				"WHERE type = 'index' AND tbl_name = ?", GPX_TABLE_NAME))
			assertEquals("1", queryString(db, "SELECT COUNT(*) FROM sqlite_master " +
				"WHERE type = 'trigger' AND tbl_name = ?", GPX_TABLE_NAME))
		}
	}

	@Test
	fun completeDatabaseIsOpenedReadOnly() {
		withConnection(GpxDatabase(), readonly = true) { db ->
			assertTrue(db.isReadOnly())
			assertFalse(GpxDbUtils.hasMissingColumns(db))
		}
	}

	/**
	 * Opens the database the way the application does after a restart, with a new [GpxDatabase],
	 * and runs the queries that name every column. Without the repair they fail with the
	 * exception of the crash, "no such column: line_style".
	 */
	private fun assertAllColumnsQueried(readonly: Boolean) {
		val database = GpxDatabase()
		withConnection(database, readonly) { db ->
			queryFirstRow(db, GpxDbUtils.getSelectGpxQuery())
			queryFirstRow(db, GpxDbUtils.getSelectGpxDirQuery())
			assertFalse(GpxDbUtils.hasMissingColumns(db))
		}
		// The connection that repaired the database was writable, the following ones are not
		withConnection(database, readonly) { db ->
			assertEquals(readonly, db.isReadOnly())
			queryFirstRow(db, GpxDbUtils.getSelectGpxQuery())
		}
	}

	private fun removeColumn(tableName: String, parameters: List<GpxParameter>, removed: GpxParameter) {
		removeColumns(tableName, parameters, listOf(removed))
	}

	/** Leaves the table as an unfinished upgrade does: the version is current, the columns are not. */
	private fun removeColumns(tableName: String, parameters: List<GpxParameter>, removed: List<GpxParameter>) {
		val keptColumns = parameters.filter { it !in removed }.joinToString(", ") { it.columnName }
		val copyName = "${tableName}_copy"
		withWritableConnection { db ->
			db.beginTransaction()
			try {
				db.execSQL("CREATE TABLE $copyName AS SELECT $keptColumns FROM $tableName")
				db.execSQL("DROP TABLE $tableName")
				db.execSQL("ALTER TABLE $copyName RENAME TO $tableName")
				db.setTransactionSuccessful()
			} finally {
				db.endTransaction()
			}
			assertTrue(GpxDbUtils.hasMissingColumns(db))
			assertEquals(GpxDatabase.DB_VERSION, db.getVersion())
		}
	}

	private fun <T> withWritableConnection(action: (SQLiteConnection) -> T): T {
		val db = PlatformUtil.getSQLiteAPI().getOrCreateDatabase(GpxDatabase.DB_NAME, false)
			?: throw AssertionError("could not open the GPX database")
		try {
			return action(db)
		} finally {
			db.close()
		}
	}

	private fun <T> withConnection(database: GpxDatabase, readonly: Boolean, action: (SQLiteConnection) -> T): T {
		val db = database.openConnection(readonly)
			?: throw AssertionError("could not open the GPX database readonly=$readonly")
		try {
			return action(db)
		} finally {
			db.close()
		}
	}

	private fun queryFirstRow(db: SQLiteConnection, sql: String) {
		val cursor = db.rawQuery(sql, null) ?: throw AssertionError("no cursor for: $sql")
		try {
			cursor.moveToFirst()
		} finally {
			cursor.close()
		}
	}

	private fun queryString(db: SQLiteConnection, sql: String, argument: String): String {
		val cursor = db.rawQuery(sql, arrayOf(argument)) ?: throw AssertionError("no cursor for: $sql")
		try {
			assertTrue("no row for: $sql", cursor.moveToFirst())
			return cursor.getString(0)
		} finally {
			cursor.close()
		}
	}

	private fun waitUntil(what: String, condition: () -> Boolean) {
		val deadline = SystemClock.elapsedRealtime() + WAIT_TIMEOUT_MS
		while (!condition()) {
			assertTrue("timed out waiting for $what", SystemClock.elapsedRealtime() < deadline)
			SystemClock.sleep(100L)
		}
	}
}