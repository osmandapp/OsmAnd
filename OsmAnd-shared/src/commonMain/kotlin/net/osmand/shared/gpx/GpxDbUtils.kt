package net.osmand.shared.gpx

import net.osmand.shared.IndexConstants
import net.osmand.shared.api.SQLiteAPI.*
import net.osmand.shared.gpx.GpxParameter.*
import net.osmand.shared.gpx.GpxDatabase.Companion.GPX_DIR_TABLE_NAME
import net.osmand.shared.gpx.GpxDatabase.Companion.GPX_TABLE_NAME
import net.osmand.shared.gpx.GpxTrackAnalysis.Companion.ANALYSIS_VERSION
import net.osmand.shared.io.KFile
import net.osmand.shared.util.KAlgorithms
import net.osmand.shared.util.PlatformUtil
import kotlin.collections.set

object GpxDbUtils {

	private const val GPX_TABLE_INDEX = "indexNameDir"
	private const val GPX_DIR_TABLE_INDEX = "gpxDirIndexNameDir"
	private const val GPX_APPEARANCE_TRIGGER = "triggerGpxAppearanceLastModified"
	private const val GPX_DIR_APPEARANCE_TRIGGER = "triggerGpxDirAppearanceLastModified"

	fun getCreateGpxTableQuery(): String {
		return getCreateTableQuery(GpxParameter.entries, GPX_TABLE_NAME)
	}

	fun getCreateGpxDirTableQuery(): String {
		return getCreateTableQuery(GpxParameter.getGpxDirParameters(), GPX_DIR_TABLE_NAME)
	}

	fun getSelectGpxQuery(): String {
		return getSelectQuery(GpxParameter.entries, GPX_TABLE_NAME)
	}

	fun getSelectGpxQuery(parameter: GpxParameter): String {
		return getSelectQuery(listOf(parameter), GPX_TABLE_NAME)
	}

	fun getSelectGpxDirQuery(): String {
		return getSelectQuery(GpxParameter.getGpxDirParameters(), GPX_DIR_TABLE_NAME)
	}

	fun getSelectGpxDirQuery(parameter: GpxParameter): String {
		return getSelectQuery(listOf(parameter), GPX_DIR_TABLE_NAME)
	}

	fun getCreateTableQuery(parameters: List<GpxParameter>, tableName: String): String {
		val builder = StringBuilder("CREATE TABLE IF NOT EXISTS $tableName (")
		val iterator = parameters.iterator()
		while (iterator.hasNext()) {
			val parameter = iterator.next()
			builder.append(" ${parameter.columnName} ${parameter.columnType}")
			if (iterator.hasNext()) {
				builder.append(", ")
			} else {
				builder.append(");")
			}
		}
		return builder.toString()
	}

	fun getSelectQuery(parameters: List<GpxParameter>, tableName: String): String {
		val builder = StringBuilder("SELECT ")
		val iterator = parameters.iterator()
		while (iterator.hasNext()) {
			val parameter = iterator.next()
			builder.append(parameter.columnName)
			if (iterator.hasNext()) {
				builder.append(", ")
			} else {
				builder.append(" FROM $tableName")
			}
		}
		return builder.toString()
	}

	fun getGpxIndexQuery(): String {
		return "CREATE INDEX IF NOT EXISTS $GPX_TABLE_INDEX ON $GPX_TABLE_NAME (${GpxParameter.FILE_NAME.columnName}, ${GpxParameter.FILE_DIR.columnName});"
	}

	fun getGpxDirIndexQuery(): String {
		return "CREATE INDEX IF NOT EXISTS $GPX_DIR_TABLE_INDEX ON $GPX_DIR_TABLE_NAME (${GpxParameter.FILE_NAME.columnName}, ${GpxParameter.FILE_DIR.columnName});"
	}

	fun onCreate(db: SQLiteConnection) {
		db.execSQL(getCreateGpxTableQuery())
		db.execSQL(getGpxIndexQuery())
		db.execSQL(getCreateGpxDirTableQuery())
		db.execSQL(getGpxDirIndexQuery())
		db.execSQL(getCreateAppearanceTriggerQuery(GPX_TABLE_NAME, GPX_APPEARANCE_TRIGGER))
		db.execSQL(getCreateAppearanceTriggerQuery(GPX_DIR_TABLE_NAME, GPX_DIR_APPEARANCE_TRIGGER))
	}

	fun onUpgrade(database: GpxDatabase, db: SQLiteConnection, oldVersion: Int, newVersion: Int) {
		val gpxCursor = db.rawQuery("SELECT * FROM $GPX_TABLE_NAME LIMIT 1", null)
		if (gpxCursor != null) {
			val columnNames = gpxCursor.getColumnNames().map { it.lowercase() }.toMutableSet()

			// temporary code to test failure
			addIfMissingGpxTableColumn(columnNames, db, FILE_NAME);
			addIfMissingGpxTableColumn(columnNames, db, FILE_DIR);
			addIfMissingGpxTableColumn(columnNames, db, TOTAL_DISTANCE);
			addIfMissingGpxTableColumn(columnNames, db, TOTAL_TRACKS);
			addIfMissingGpxTableColumn(columnNames, db, START_TIME);
			addIfMissingGpxTableColumn(columnNames, db, END_TIME);
			addIfMissingGpxTableColumn(columnNames, db, TIME_SPAN);
			addIfMissingGpxTableColumn(columnNames, db, EXPECTED_DURATION);
			addIfMissingGpxTableColumn(columnNames, db, TIME_MOVING);
			addIfMissingGpxTableColumn(columnNames, db, TOTAL_DISTANCE_MOVING);
			addIfMissingGpxTableColumn(columnNames, db, DIFF_ELEVATION_UP);
			addIfMissingGpxTableColumn(columnNames, db, DIFF_ELEVATION_DOWN);
			addIfMissingGpxTableColumn(columnNames, db, AVG_ELEVATION);
			addIfMissingGpxTableColumn(columnNames, db, MIN_ELEVATION);
			addIfMissingGpxTableColumn(columnNames, db, MAX_ELEVATION);
			addIfMissingGpxTableColumn(columnNames, db, MIN_SPEED);
			addIfMissingGpxTableColumn(columnNames, db, MAX_SPEED);
			addIfMissingGpxTableColumn(columnNames, db, AVG_SPEED);
			addIfMissingGpxTableColumn(columnNames, db, POINTS);
			addIfMissingGpxTableColumn(columnNames, db, WPT_POINTS);
			addIfMissingGpxTableColumn(columnNames, db, COLOR);
			addIfMissingGpxTableColumn(columnNames, db, FILE_LAST_MODIFIED_TIME);
			addIfMissingGpxTableColumn(columnNames, db, FILE_LAST_UPLOADED_TIME);
			addIfMissingGpxTableColumn(columnNames, db, FILE_CREATION_TIME);
			addIfMissingGpxTableColumn(columnNames, db, SPLIT_TYPE);
			addIfMissingGpxTableColumn(columnNames, db, SPLIT_INTERVAL);
			addIfMissingGpxTableColumn(columnNames, db, API_IMPORTED);
			addIfMissingGpxTableColumn(columnNames, db, WPT_CATEGORY_NAMES);
			addIfMissingGpxTableColumn(columnNames, db, SHOW_AS_MARKERS);
			addIfMissingGpxTableColumn(columnNames, db, JOIN_SEGMENTS);
			addIfMissingGpxTableColumn(columnNames, db, SHOW_ARROWS);
			addIfMissingGpxTableColumn(columnNames, db, LINE_STYLE);
			addIfMissingGpxTableColumn(columnNames, db, SHOW_START_FINISH);
			addIfMissingGpxTableColumn(columnNames, db, TRACK_VISUALIZATION_TYPE);
			addIfMissingGpxTableColumn(columnNames, db, TRACK_3D_WALL_COLORING_TYPE);
			addIfMissingGpxTableColumn(columnNames, db, TRACK_3D_LINE_POSITION_TYPE);
			addIfMissingGpxTableColumn(columnNames, db, ADDITIONAL_EXAGGERATION);
			addIfMissingGpxTableColumn(columnNames, db, ELEVATION_METERS);
			addIfMissingGpxTableColumn(columnNames, db, WIDTH);
			addIfMissingGpxTableColumn(columnNames, db, COLORING_TYPE);
			addIfMissingGpxTableColumn(columnNames, db, COLOR_PALETTE);
			addIfMissingGpxTableColumn(columnNames, db, SMOOTHING_THRESHOLD);
			addIfMissingGpxTableColumn(columnNames, db, MIN_FILTER_SPEED);
			addIfMissingGpxTableColumn(columnNames, db, MAX_FILTER_SPEED);
			addIfMissingGpxTableColumn(columnNames, db, MIN_FILTER_ALTITUDE);
			addIfMissingGpxTableColumn(columnNames, db, MAX_FILTER_ALTITUDE);
			addIfMissingGpxTableColumn(columnNames, db, MAX_FILTER_HDOP);
			addIfMissingGpxTableColumn(columnNames, db, START_LAT);
			addIfMissingGpxTableColumn(columnNames, db, START_LON);
			addIfMissingGpxTableColumn(columnNames, db, NEAREST_CITY_NAME);
			addIfMissingGpxTableColumn(columnNames, db, ACTIVITY_TYPE)
			addIfMissingGpxTableColumn(columnNames, db, MAX_SENSOR_TEMPERATURE);
			addIfMissingGpxTableColumn(columnNames, db, AVG_SENSOR_TEMPERATURE);
			addIfMissingGpxTableColumn(columnNames, db, MAX_SENSOR_SPEED);
			addIfMissingGpxTableColumn(columnNames, db, AVG_SENSOR_SPEED);
			addIfMissingGpxTableColumn(columnNames, db, MAX_SENSOR_POWER);
			addIfMissingGpxTableColumn(columnNames, db, AVG_SENSOR_POWER);
			addIfMissingGpxTableColumn(columnNames, db, MAX_SENSOR_CADENCE);
			addIfMissingGpxTableColumn(columnNames, db, AVG_SENSOR_CADENCE);
			addIfMissingGpxTableColumn(columnNames, db, MAX_SENSOR_HEART_RATE);
			addIfMissingGpxTableColumn(columnNames, db, MIN_SENSOR_HEART_RATE);
			addIfMissingGpxTableColumn(columnNames, db, AVG_SENSOR_HEART_RATE);
			addIfMissingGpxTableColumn(columnNames, db, DATA_VERSION);
			addIfMissingGpxTableColumn(columnNames, db, APPEARANCE_LAST_MODIFIED_TIME);

			addIfMissingGpxTableColumn(columnNames, db, AVG_OBD_ENGINE_LOAD);
			addIfMissingGpxTableColumn(columnNames, db, MAX_OBD_ENGINE_LOAD);
			addIfMissingGpxTableColumn(columnNames, db, AVG_OBD_THROTTLE_POSITION);
			addIfMissingGpxTableColumn(columnNames, db, MAX_OBD_THROTTLE_POSITION);
			addIfMissingGpxTableColumn(columnNames, db, AVG_OBD_ENGINE_OIL_TEMPERATURE);
			addIfMissingGpxTableColumn(columnNames, db, MAX_OBD_ENGINE_OIL_TEMPERATURE);
			addIfMissingGpxTableColumn(columnNames, db, AVG_OBD_FUEL_PRESSURE);
			addIfMissingGpxTableColumn(columnNames, db, MAX_OBD_FUEL_PRESSURE);
			addIfMissingGpxTableColumn(columnNames, db, AVG_OBD_BATTERY_VOLTAGE);
			addIfMissingGpxTableColumn(columnNames, db, MAX_OBD_BATTERY_VOLTAGE);
			addIfMissingGpxTableColumn(columnNames, db, AVG_OBD_AMBIENT_AIR_TEMPERATURE);
			addIfMissingGpxTableColumn(columnNames, db, MAX_OBD_AMBIENT_AIR_TEMPERATURE);
			addIfMissingGpxTableColumn(columnNames, db, AVG_OBD_ENGINE_RPM);
			addIfMissingGpxTableColumn(columnNames, db, MAX_OBD_ENGINE_RPM);
			addIfMissingGpxTableColumn(columnNames, db, AVG_OBD_ENGINE_RUNTIME);
			addIfMissingGpxTableColumn(columnNames, db, MAX_OBD_ENGINE_RUNTIME);
			addIfMissingGpxTableColumn(columnNames, db, AVG_OBD_VEHICLE_SPEED);
			addIfMissingGpxTableColumn(columnNames, db, MAX_OBD_VEHICLE_SPEED);
			addIfMissingGpxTableColumn(columnNames, db, AVG_OBD_AIR_INTAKE_TEMPERATURE);
			addIfMissingGpxTableColumn(columnNames, db, MAX_OBD_AIR_INTAKE_TEMPERATURE);
			addIfMissingGpxTableColumn(columnNames, db, AVG_OBD_ENGINE_COOLANT_TEMPERATURE);
			addIfMissingGpxTableColumn(columnNames, db, MAX_OBD_ENGINE_COOLANT_TEMPERATURE);
			addIfMissingGpxTableColumn(columnNames, db, AVG_OBD_FUEL_CONSUMPTION_RATE);
			addIfMissingGpxTableColumn(columnNames, db, MAX_OBD_FUEL_CONSUMPTION_RATE);
			addIfMissingGpxTableColumn(columnNames, db, AVG_OBD_FUEL_LEVEL);
			addIfMissingGpxTableColumn(columnNames, db, MAX_OBD_FUEL_LEVEL);
			// temporary code to test failure

			GpxParameter.entries.forEach { parameter ->
				if (!columnNames.contains(parameter.columnName.lowercase())) {
					addGpxTableColumn(db, parameter)
				}
			}
		}

		db.execSQL(getCreateGpxDirTableQuery())

		val gpxDirCursor = db.rawQuery("SELECT * FROM $GPX_DIR_TABLE_NAME LIMIT 1", null)
		if (gpxDirCursor != null) {
			val dirColumnNames = gpxDirCursor.getColumnNames().map { it.lowercase() }.toMutableSet()

			GpxParameter.getGpxDirParameters().forEach { parameter ->
				if (!dirColumnNames.contains(parameter.columnName.lowercase())) {
					addGpxDirTableColumn(db, parameter)
				}
			}
		}

		db.execSQL(getGpxIndexQuery())
		db.execSQL(getGpxDirIndexQuery())

		if (oldVersion < 29) {
			val colorsToUpdate = mutableMapOf<String, String>()
			val query = db.rawQuery("SELECT ${COLOR.columnName} FROM $GPX_TABLE_NAME", null)
			if (query != null && query.moveToFirst()) {
				do {
					var value = queryColumnValue(query, COLOR)
					if (value != null && value is String && !value.isEmpty()) {
						val colorInt = GpxUtilities.parseColor(value)
						if (colorInt != null) {
							val colorStr = KAlgorithms.colorToString(colorInt)
							if (value != colorStr) {
								colorsToUpdate[value] = colorStr
							}
						}
					}
				} while (query.moveToNext())
			}
			if (!colorsToUpdate.isEmpty()) {
				colorsToUpdate.forEach {
					db.execSQL("UPDATE $GPX_TABLE_NAME SET ${COLOR.columnName} = ? " +
							"WHERE ${COLOR.columnName} = ?", arrayOf(it.value, it.key))
				}
			}
		}
		if (oldVersion < 31) {
			db.execSQL(getCreateAppearanceTriggerQuery(GPX_TABLE_NAME, GPX_APPEARANCE_TRIGGER))
		}
		if (oldVersion < 33) {
			db.execSQL(getCreateAppearanceTriggerQuery(GPX_DIR_TABLE_NAME, GPX_DIR_APPEARANCE_TRIGGER))
		}
		if (oldVersion < 37) {
			runInTransaction(db) { recreateAppearanceTriggers(db) }
		}
	}

	private fun runInTransaction(db: SQLiteConnection, action: () -> Unit) {
		db.beginTransaction()
		try {
			action()
			db.setTransactionSuccessful()
		} finally {
			db.endTransaction()
		}
	}

	private fun recreateAppearanceTriggers(db: SQLiteConnection) {
		db.execSQL("DROP TRIGGER IF EXISTS $GPX_APPEARANCE_TRIGGER")
		db.execSQL("DROP TRIGGER IF EXISTS $GPX_DIR_APPEARANCE_TRIGGER")
		db.execSQL(getCreateAppearanceTriggerQuery(GPX_TABLE_NAME, GPX_APPEARANCE_TRIGGER))
		db.execSQL(getCreateAppearanceTriggerQuery(GPX_DIR_TABLE_NAME, GPX_DIR_APPEARANCE_TRIGGER))
	}

	fun hasMissingColumns(db: SQLiteConnection): Boolean {
		return getMissingColumns(db, GPX_TABLE_NAME, GpxParameter.entries).isNotEmpty()
				|| getMissingColumns(db, GPX_DIR_TABLE_NAME, GpxParameter.getGpxDirParameters()).isNotEmpty()
	}

	/**
	 * Restores the tables, columns, indexes and triggers of the current version. The database
	 * version is stored before onCreate() or onUpgrade() runs, so one that did not finish is
	 * never repeated and leaves the database without them.
	 */
	fun repairSchema(db: SQLiteConnection) {
		runInTransaction(db) {
			db.execSQL(getCreateGpxTableQuery())
			db.execSQL(getCreateGpxDirTableQuery())
			addMissingColumns(db, GPX_TABLE_NAME, GpxParameter.entries)
			addMissingColumns(db, GPX_DIR_TABLE_NAME, GpxParameter.getGpxDirParameters())
			db.execSQL(getGpxIndexQuery())
			db.execSQL(getGpxDirIndexQuery())
			recreateAppearanceTriggers(db)
		}
	}

	/** An upgrade interrupted before its last step leaves every column but not the current triggers. */
	fun hasOutdatedAppearanceTriggers(db: SQLiteConnection): Boolean {
		return !hasCurrentAppearanceTrigger(db, GPX_TABLE_NAME, GPX_APPEARANCE_TRIGGER)
				|| !hasCurrentAppearanceTrigger(db, GPX_DIR_TABLE_NAME, GPX_DIR_APPEARANCE_TRIGGER)
	}

	private fun hasCurrentAppearanceTrigger(db: SQLiteConnection, tableName: String, triggerName: String): Boolean {
		val cursor = db.rawQuery("SELECT sql FROM sqlite_master WHERE type = 'trigger' AND name = ?",
			arrayOf(triggerName)) ?: return false
		try {
			// SQLite stores "CREATE TRIGGER <name>" followed by the definition as it was written
			return cursor.moveToFirst() && cursor.getString(0).contains(getAppearanceTriggerDefinition(tableName))
		} finally {
			cursor.close()
		}
	}

	private fun addMissingColumns(db: SQLiteConnection, tableName: String, parameters: List<GpxParameter>) {
		getMissingColumns(db, tableName, parameters).forEach { parameter ->
			addTableColumn(db, tableName, parameter.columnName, parameter.columnType)
		}
	}

	private fun getMissingColumns(db: SQLiteConnection, tableName: String, parameters: List<GpxParameter>): List<GpxParameter> {
		val columnNames = getTableColumnNames(db, tableName)
		return parameters.filter { !columnNames.contains(it.columnName.lowercase()) }
	}

	// empty when the table does not exist
	private fun getTableColumnNames(db: SQLiteConnection, tableName: String): Set<String> {
		val columnNames = mutableSetOf<String>()
		val cursor = db.rawQuery("PRAGMA table_info($tableName)", null) ?: return columnNames
		try {
			if (cursor.moveToFirst()) {
				do {
					columnNames.add(cursor.getString(1).lowercase())
				} while (cursor.moveToNext())
			}
		} finally {
			cursor.close()
		}
		return columnNames
	}

	private fun addIfMissingGpxTableColumn(columnNamesLC: MutableSet<String>, db: SQLiteConnection, parameter: GpxParameter) {
		if (columnNamesLC.contains(parameter.columnName.lowercase())) {
			return
		}
		columnNamesLC.add(parameter.columnName.lowercase())
		addGpxTableColumn(db, parameter)
	}

	private fun addGpxTableColumn(db: SQLiteConnection, parameter: GpxParameter) {
		addTableColumn(db, GPX_TABLE_NAME, parameter.columnName, parameter.columnType)
	}

	private fun addGpxDirTableColumn(db: SQLiteConnection, parameter: GpxParameter) {
		addTableColumn(db, GPX_DIR_TABLE_NAME, parameter.columnName, parameter.columnType)
	}

	private fun addTableColumn(db: SQLiteConnection, tableName: String, columnName: String, columnType: String) {
		db.execSQL("ALTER TABLE $tableName ADD $columnName $columnType")
	}

	fun isAnalyseNeeded(item: GpxDataItem?): Boolean {
		return item == null || isAnalyseNeeded(item, item.file.lastModified())
	}

	internal fun isAnalyseNeeded(item: GpxDataItem, actualModifiedTime: Long): Boolean {
		return !item.hasData() || item.getAnalysis() == null
				|| item.getAnalysis()!!.wptCategoryNames == null
				|| (item.getAnalysis()!!.getLatLonStart() == null && item.getAnalysis()!!.points > 0)
				|| item.requireParameter(FILE_LAST_MODIFIED_TIME) as Long != actualModifiedTime
				|| item.requireParameter(FILE_CREATION_TIME) as Long <= 0
				|| createDataVersion(ANALYSIS_VERSION) > item.requireParameter(DATA_VERSION) as Int
	}

	fun getGpxFileDir(file: KFile): String {
		file.parent()?.let {
			val gpxDir = PlatformUtil.getOsmAndContext().getGpxDir()
			if (it == gpxDir.path) {
				return ""
			}
			val relativePath = KFile(file.path().replace("${gpxDir.path}/", ""))
			val fileDir = if (file.isDirectory()) relativePath.path else relativePath.parent()
			val res = fileDir.toString()
			return if (res == ".") "" else res
		}
		return ""
	}

	fun getItemParameters(item: DataItem): Map<GpxParameter, Any?> = item.getParameters()

	fun convertGpxParameters(parameters: Map<GpxParameter, Any?>): Map<String, Any?> {
		val map = LinkedHashMap<String, Any?>()
		parameters.forEach { (parameter, value) ->
			map[parameter.columnName] = parameter.convertToDbValue(value)
		}
		return map
	}

	fun getItemRowsToSearch(file: KFile): Map<String, Any?> {
		val map = LinkedHashMap<String, Any?>()
		map[GpxParameter.FILE_NAME.columnName] = file.name()
		map[GpxParameter.FILE_DIR.columnName] = getGpxFileDir(file)
		return map
	}

	fun getTableName(file: KFile): String {
		return if (file.exists()) {
			if (!file.isDirectory()) GPX_TABLE_NAME else GPX_DIR_TABLE_NAME
		} else {
			if (isGpxFile(file)) GPX_TABLE_NAME else GPX_DIR_TABLE_NAME
		}
	}

	fun queryColumnValue(query: SQLiteCursor, parameter: GpxParameter): Any? {
		val index = query.getColumnIndex(parameter.columnName)
		if (query.isNull(index)) {
			return null
		}
		return when (parameter.columnType) {
			"TEXT" -> query.getString(index)
			"double" -> query.getDouble(index)
			"int" -> {
				val value = query.getInt(index)
				if (parameter.typeClass == Boolean::class) value == 1 else value
			}
			"bigint", "long" -> query.getLong(index)
			else -> throw IllegalArgumentException("Unknown column type ${parameter.columnType}")
		}
	}

	fun isGpxFile(file: KFile): Boolean {
		return file.name().lowercase().endsWith(IndexConstants.GPX_FILE_EXT)
	}

	fun createDataVersion(analysisVersion: Int): Int {
		return (GpxDatabase.DB_VERSION shl 10) + analysisVersion
	}

	private fun getCreateAppearanceTriggerQuery(tableName: String, triggerName: String): String {
		return "CREATE TRIGGER IF NOT EXISTS $triggerName\n${getAppearanceTriggerDefinition(tableName)};"
	}

	private fun getAppearanceTriggerDefinition(tableName: String): String {
		val stampColumn = GpxParameter.APPEARANCE_LAST_MODIFIED_TIME.columnName
		val appearance = GpxParameter.getAppearanceParameters()
		val columnNames  = appearance.joinToString(", ") { it.columnName }
		val changeCondition = appearance.joinToString(" OR ") {
			"OLD.${it.columnName} IS NOT NEW.${it.columnName}"
		}
		val sb = StringBuilder()
		sb.appendLine("AFTER UPDATE OF $columnNames ON $tableName")
		sb.appendLine("FOR EACH ROW")
		sb.appendLine("WHEN $changeCondition")
		sb.appendLine("BEGIN")
		sb.appendLine("UPDATE $tableName")
		sb.appendLine("SET $stampColumn = CAST(strftime('%s','now') AS INTEGER) * 1000")
		sb.appendLine("WHERE rowid = NEW.rowid;")
		sb.append("END")
		return sb.toString()
	}
}
