package net.osmand.test.junit

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.shared.api.SQLiteAPI.SQLiteConnection
import net.osmand.shared.gpx.GpxDatabase
import net.osmand.shared.gpx.GpxDatabase.Companion.GPX_DIR_TABLE_NAME
import net.osmand.shared.gpx.GpxDatabase.Companion.GPX_TABLE_NAME
import net.osmand.shared.gpx.GpxDbUtils
import net.osmand.shared.gpx.GpxParameter
import net.osmand.shared.util.PlatformUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
 *
 * The tests break the schema on purpose, so they use a database of their own.
 */
@RunWith(AndroidJUnit4::class)
class GpxDatabaseMissingColumnsTest {

	companion object {
		private const val TEST_DB_NAME = "gpx_database_missing_columns_test"
		private const val TEST_FILE_NAME = "GpxDatabaseMissingColumnsTest.gpx"
	}

	private lateinit var context: Context

	@Before
	fun setup() {
		context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
		context.deleteDatabase(TEST_DB_NAME)
		// Creates the database, the tests need one of the current version
		GpxDatabase(TEST_DB_NAME).openConnection(false)?.close()
	}

	@After
	fun deleteTestDatabase() {
		context.deleteDatabase(TEST_DB_NAME)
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

		withConnection(GpxDatabase(TEST_DB_NAME), readonly = true) { db ->
			assertEquals("1", queryString(db, "SELECT COUNT(*) FROM $GPX_TABLE_NAME " +
				"WHERE ${GpxParameter.FILE_NAME.columnName} = ?", TEST_FILE_NAME))
			assertEquals("1", queryString(db, "SELECT COUNT(*) FROM sqlite_master " +
				"WHERE type = 'index' AND tbl_name = ?", GPX_TABLE_NAME))
			assertEquals("1", queryString(db, "SELECT COUNT(*) FROM sqlite_master " +
				"WHERE type = 'trigger' AND tbl_name = ?", GPX_TABLE_NAME))
		}
	}

	/**
	 * A repair that failed must not hand out a connection: its queries would fail with the
	 * exception of the crash. It is tried again after a restart only.
	 */
	@Test
	fun failedRepairGivesNoConnectionUntilRestart() {
		removeColumn(GPX_DIR_TABLE_NAME, GpxParameter.getGpxDirParameters(), GpxParameter.LINE_STYLE)
		val database = GpxDatabase(TEST_DB_NAME)
		withWritableConnection { writer ->
			// The repair waits for this transaction until the busy timeout and fails
			writer.beginTransaction()
			try {
				assertNull(database.openConnection(true))
			} finally {
				writer.endTransaction()
			}
		}
		assertNull(database.openConnection(true))
		assertNull(database.openConnection(false))
		withWritableConnection { assertTrue(GpxDbUtils.hasMissingColumns(it)) }

		assertAllColumnsQueried(readonly = true)
	}

	@Test
	fun completeDatabaseIsOpenedReadOnly() {
		withWritableConnection { db ->
			assertFalse(GpxDbUtils.hasMissingColumns(db))
			assertFalse(GpxDbUtils.hasOutdatedAppearanceTriggers(db))
		}
		withConnection(GpxDatabase(TEST_DB_NAME), readonly = true) { db ->
			assertTrue(db.isReadOnly())
		}
	}

	@Test
	fun openRestoresMissingAppearanceTriggers() {
		withWritableConnection { db ->
			dropAppearanceTrigger(db, GPX_TABLE_NAME)
			dropAppearanceTrigger(db, GPX_DIR_TABLE_NAME)
		}
		assertAppearanceChangeIsStamped(GPX_TABLE_NAME)
		assertAppearanceChangeIsStamped(GPX_DIR_TABLE_NAME)
	}

	/** The upgrade drops both triggers and then creates them one by one. */
	@Test
	fun openRestoresOnlyMissingGpxDirAppearanceTrigger() {
		withWritableConnection { dropAppearanceTrigger(it, GPX_DIR_TABLE_NAME) }
		assertAppearanceChangeIsStamped(GPX_DIR_TABLE_NAME)
		assertAppearanceChangeIsStamped(GPX_TABLE_NAME)
	}

	/** An upgrade that stopped after it added the columns leaves the trigger of the old version. */
	@Test
	fun openReplacesOutdatedAppearanceTrigger() {
		val stampColumn = GpxParameter.APPEARANCE_LAST_MODIFIED_TIME.columnName
		withWritableConnection { db ->
			val triggerName = dropAppearanceTrigger(db, GPX_DIR_TABLE_NAME)
			db.execSQL("CREATE TRIGGER $triggerName AFTER UPDATE OF ${GpxParameter.COLOR.columnName} " +
				"ON $GPX_DIR_TABLE_NAME FOR EACH ROW BEGIN UPDATE $GPX_DIR_TABLE_NAME " +
				"SET $stampColumn = 1 WHERE rowid = NEW.rowid; END")
			assertTrue(GpxDbUtils.hasOutdatedAppearanceTriggers(db))
		}
		assertAppearanceChangeIsStamped(GPX_DIR_TABLE_NAME)
	}

	/**
	 * Opens the database the way the application does after a restart, with a new [GpxDatabase],
	 * and runs the queries that name every column. Without the repair they fail with the
	 * exception of the crash, "no such column: line_style".
	 */
	private fun assertAllColumnsQueried(readonly: Boolean) {
		val database = GpxDatabase(TEST_DB_NAME)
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

	/** Opens the database as after a restart and changes one appearance value of a row. */
	private fun assertAppearanceChangeIsStamped(tableName: String) {
		val nameColumn = GpxParameter.FILE_NAME.columnName
		val stampColumn = GpxParameter.APPEARANCE_LAST_MODIFIED_TIME.columnName
		withConnection(GpxDatabase(TEST_DB_NAME), readonly = false) { db ->
			assertFalse(GpxDbUtils.hasOutdatedAppearanceTriggers(db))
			db.execSQL("INSERT INTO $tableName ($nameColumn, ${GpxParameter.FILE_DIR.columnName}, " +
				"$stampColumn) VALUES (?, ?, 0)", arrayOf<Any?>(TEST_FILE_NAME, ""))
			db.execSQL("UPDATE $tableName SET ${GpxParameter.LINE_STYLE.columnName} = ? " +
				"WHERE $nameColumn = ?", arrayOf<Any?>("dashed", TEST_FILE_NAME))
			val stamp = queryString(db, "SELECT $stampColumn FROM $tableName WHERE $nameColumn = ?",
				TEST_FILE_NAME).toLong()
			assertTrue("$tableName: $stampColumn is $stamp after an appearance change", stamp > 1L)
		}
	}

	private fun dropAppearanceTrigger(db: SQLiteConnection, tableName: String): String {
		val triggerName = queryString(db, "SELECT name FROM sqlite_master " +
			"WHERE type = 'trigger' AND tbl_name = ?", tableName)
		db.execSQL("DROP TRIGGER $triggerName")
		return triggerName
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
		val db = PlatformUtil.getSQLiteAPI().getOrCreateDatabase(TEST_DB_NAME, false)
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
}