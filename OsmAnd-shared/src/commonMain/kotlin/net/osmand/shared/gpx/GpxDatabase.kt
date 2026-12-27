package net.osmand.shared.gpx

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.osmand.shared.api.SQLiteAPI.*
import net.osmand.shared.data.StringIntPair
import net.osmand.shared.extensions.currentTimeMillis
import net.osmand.shared.extensions.format
import net.osmand.shared.gpx.GpxParameter.*
import net.osmand.shared.io.KFile
import net.osmand.shared.routing.ColoringType
import net.osmand.shared.util.DbUtils
import net.osmand.shared.util.KLock
import net.osmand.shared.util.LoggerFactory
import net.osmand.shared.util.PlatformUtil
import net.osmand.shared.util.synchronized
import kotlin.concurrent.Volatile

class GpxDatabase(private val dbName: String) {

	private val schemaLock = KLock()

	@Volatile
	private var schemaState = SchemaState.UNCHECKED

	constructor() : this(DB_NAME)

	private enum class SchemaState { UNCHECKED, READY, REPAIR_FAILED }

	companion object {
		val log = LoggerFactory.getLogger("GpxDatabase")

		const val DB_VERSION = 37
		const val DB_NAME = "gpx_database"
		const val GPX_TABLE_NAME = "gpxTable"
		const val GPX_DIR_TABLE_NAME = "gpxDirTable"
		const val TMP_NAME_COLUMN_COUNT = "itemsCount"
		const val UNKNOWN_TIME_THRESHOLD = 10L
		val GPX_UPDATE_PARAMETERS_START = "UPDATE $GPX_TABLE_NAME SET "
		val GPX_FIND_BY_NAME_AND_DIR = " WHERE ${FILE_NAME.columnName} = ? AND ${FILE_DIR.columnName} = ?"
		val GPX_NAME_AND_DIR = "${FILE_NAME.columnName} = ? AND ${FILE_DIR.columnName} = ?"
		val GPX_MIN_CREATE_DATE =
			"SELECT MIN(${FILE_CREATION_TIME.columnName}) FROM $GPX_TABLE_NAME WHERE ${FILE_CREATION_TIME.columnName} > $UNKNOWN_TIME_THRESHOLD"
		val GPX_MAX_COLUMN_VALUE = "SELECT MAX(%s) FROM $GPX_TABLE_NAME"
		val CHANGE_NULL_TO_EMPTY_STRING_QUERY_PART =
			"case when %1\$s is null then '' else %1\$s end as %1\$s"
		val CHANGE_NULL_TO_EMPTY_GROUP_CONDITION_STRING_QUERY_PART =
			"case when %1\$s is null then '' else %1\$s end"
		val INCLUDE_NON_NULL_COLUMN_CONDITION = " WHERE %1\$s IS NOT NULL AND %1\$s <> '' "
		val GET_ITEM_COUNT_COLLECTION_BASE =
			"SELECT %s, count (*) as $TMP_NAME_COLUMN_COUNT FROM $GPX_TABLE_NAME%s group by %s ORDER BY %s %s"

		val BATCH_SIZE = 100

		internal fun resolveItemFile(
			appDir: KFile,
			gpxDir: KFile,
			fileName: String,
			storedFileDir: String,
			directory: Boolean
		): KFile {
			if (fileName == gpxDir.name()) {
				return gpxDir
			}
			val fileDir = getRelativeFileDir(appDir, gpxDir, storedFileDir)
			val storedDir = if (fileDir.isEmpty()) gpxDir else KFile(gpxDir, fileDir)
			// File rows store their parent directory, while nested directory rows store
			// the directory's own relative path in FILE_DIR.
			return if (directory && storedDir != gpxDir && storedDir.name() == fileName) {
				storedDir
			} else {
				KFile(storedDir, fileName)
			}
		}

		private fun getRelativeFileDir(appDir: KFile, gpxDir: KFile, storedFileDir: String): String {
			val appPath = appDir.path().trimEnd('/')
			val gpxPath = gpxDir.path().trimEnd('/')
			return when {
				storedFileDir == gpxPath -> ""
				storedFileDir.startsWith("$gpxPath/") -> storedFileDir.removePrefix("$gpxPath/")
				storedFileDir == appPath -> ""
				storedFileDir.startsWith("$appPath/") -> {
					val relativeToApp = storedFileDir.removePrefix("$appPath/")
					when {
						relativeToApp == gpxDir.name() -> ""
						relativeToApp.startsWith("${gpxDir.name()}/") ->
							relativeToApp.removePrefix("${gpxDir.name()}/")
						else -> relativeToApp
					}
				}
				else -> storedFileDir
			}
		}
	}

	fun openConnection(readonly: Boolean): SQLiteConnection? {
		// The repair is tried once per process, its queries would fail on the columns that are missing
		if (schemaState == SchemaState.REPAIR_FAILED) {
			return null
		}
		val conn = PlatformUtil.getSQLiteAPI().getOrCreateDatabase(dbName, readonly) ?: return null
		if (schemaState == SchemaState.READY && conn.getVersion() >= DB_VERSION) {
			return conn
		}
		// Other threads wait here until the tables and columns they are about to query exist
		return synchronized(schemaLock) { updateSchemaIfNeeded(conn, readonly) }
	}

	private fun updateSchemaIfNeeded(connection: SQLiteConnection, readonly: Boolean): SQLiteConnection? {
		if (schemaState == SchemaState.REPAIR_FAILED) {
			connection.close()
			return null
		}
		val upgradeNeeded = connection.getVersion() < DB_VERSION
		val repairNeeded = !upgradeNeeded && schemaState == SchemaState.UNCHECKED && isSchemaIncomplete(connection)
		var conn = connection
		if (upgradeNeeded || repairNeeded) {
			if (readonly) {
				conn.close()
				conn = PlatformUtil.getSQLiteAPI().getOrCreateDatabase(dbName, false) ?: return null
			}
			if (upgradeNeeded) {
				val version = conn.getVersion()
				conn.setVersion(DB_VERSION) // not correct version but dangerous for crash loop
				if (version == 0) {
					GpxDbUtils.onCreate(conn)
				} else {
					GpxDbUtils.onUpgrade(this, conn, version, DB_VERSION)
				}
				//conn.setVersion(DB_VERSION); // correct version but dangerous for crash loop
			} else if (!repairSchema(conn)) {
				schemaState = SchemaState.REPAIR_FAILED
				conn.close()
				return null
			}
		}
		schemaState = SchemaState.READY
		return conn
	}

	private fun isSchemaIncomplete(conn: SQLiteConnection): Boolean {
		return try {
			GpxDbUtils.hasMissingColumns(conn) || GpxDbUtils.hasOutdatedAppearanceTriggers(conn)
		} catch (e: Exception) {
			// The repair changes nothing in a complete schema and reports whether it can be used
			log.error("Failed to check GPX database schema", e)
			true
		}
	}

	private fun repairSchema(conn: SQLiteConnection): Boolean {
		return try {
			GpxDbUtils.repairSchema(conn)
			true
		} catch (e: Exception) {
			log.error("Failed to repair GPX database schema", e)
			false
		}
	}

	fun updateDataItem(item: DataItem): Boolean {
		return updateGpxParameters(item, GpxDbUtils.getItemParameters(item))
	}

	fun updateDataItemParameter(item: DataItem, gpxParameter: GpxParameter, value: Any?): Boolean {
		return updateGpxParameters(item, linkedMapOf(gpxParameter to value))
	}

	fun persistAnalyzedItem(item: GpxDataItem): GpxDataItem? {
		var db: SQLiteConnection? = null
		try {
			db = openConnection(false) ?: return null
			db.beginTransaction()
			try {
				// Re-read in the write transaction so analysis can only be merged into the
				// latest user-controlled values.
				val storedItem = getDataItem(item.file, db) as? GpxDataItem
				val itemToPersist = storedItem?.apply { copyAnalysisData(item) } ?: item
				val updateParameters = itemToPersist.getAnalysisUpdateParameters().toMutableMap()
				if (itemToPersist.normalizeAdditionalExaggeration()) {
					updateParameters[ADDITIONAL_EXAGGERATION] =
						itemToPersist.getParameter(ADDITIONAL_EXAGGERATION)
				}
				if (storedItem != null) {
					updateGpxParameters(
						db,
						GPX_TABLE_NAME,
						updateParameters,
						GpxDbUtils.getItemRowsToSearch(item.file)
					)
				} else {
					insertItem(itemToPersist, db)
				}
				db.setTransactionSuccessful()
				return itemToPersist
			} finally {
				db.endTransaction()
			}
		} catch (e: Exception) {
			log.error("Failed to persist analyzed GPX item ${item.file.path()}", e)
			return null
		} finally {
			db?.close()
		}
	}

	private fun updateGpxParameters(item: DataItem, map: Map<GpxParameter, Any?>): Boolean {
		val file = item.file
		val tableName = GpxDbUtils.getTableName(file)
		val success = updateGpxParameters(map, tableName, GpxDbUtils.getItemRowsToSearch(file))

		if (success) {
			updateAppearanceTimestamp(item)
		}
		return success
	}

	private fun updateGpxParameters(
		rowsToUpdate: Map<GpxParameter, Any?>,
		tableName: String,
		rowsToSearch: Map<String, Any?>
	): Boolean {
		var db: SQLiteConnection? = null
		try {
			db = openConnection(false)
			return db?.let { updateGpxParameters(it, tableName, rowsToUpdate, rowsToSearch) } ?: false
		} finally {
			db?.close()
		}
	}

	private fun updateGpxParameters(
		db: SQLiteConnection,
		tableName: String,
		rowsToUpdate: Map<GpxParameter, Any?>,
		rowsToSearch: Map<String, Any?>
	): Boolean {
		val map = GpxDbUtils.convertGpxParameters(rowsToUpdate)
		val pair = DbUtils.createDbUpdateQuery(tableName, map, rowsToSearch)
		db.execSQL(pair.first, pair.second)
		return true
	}

	fun rename(currentFile: KFile, newFile: KFile): Boolean {
		val map = linkedMapOf(
			FILE_NAME to newFile.name(),
			FILE_DIR to GpxDbUtils.getGpxFileDir(newFile)
		)
		val tableName = GpxDbUtils.getTableName(currentFile)
		return updateGpxParameters(map, tableName, GpxDbUtils.getItemRowsToSearch(currentFile))
	}

	fun remove(file: KFile): Boolean {
		var db: SQLiteConnection? = null
		try {
			db = openConnection(false)
			db?.let {
				val fileName = file.name()
				val fileDir = GpxDbUtils.getGpxFileDir(file)
				val tableName = GpxDbUtils.getTableName(file)
				db.execSQL(
					"DELETE FROM $tableName $GPX_FIND_BY_NAME_AND_DIR",
					arrayOf(fileName, fileDir)
				)
				return true
			}
			return false
		} finally {
			db?.close()
		}
	}

	fun remove(files: Collection<KFile>): Boolean {
		if (files.isEmpty()) return false

		val time = currentTimeMillis()
		var db: SQLiteConnection? = null
		try {
			db = openConnection(false)
			db?.let {
				val fileDeletionMap = files.groupBy { GpxDbUtils.getTableName(it) }
				fileDeletionMap.forEach { (tableName, files) ->
					files.chunked(BATCH_SIZE).forEach { batch ->
						val deleteConditions = batch.joinToString(separator = " OR ") { "($GPX_NAME_AND_DIR)" }
						val args: Array<Any?> = batch.flatMap { listOf(it.name(), GpxDbUtils.getGpxFileDir(it)) }.toTypedArray()
						db.execSQL("DELETE FROM $tableName WHERE $deleteConditions", args)
					}
				}
				log.info("Remove gpx files from db count=${files.size} in ${currentTimeMillis() - time} ms")
				return true
			}
			return false
		} finally {
			db?.close()
		}
	}

	fun add(item: DataItem): Boolean {
		var db: SQLiteConnection? = null
		try {
			db = openConnection(false)
			return db?.let {
				insertItem(item, it)
				true
			} ?: false
		} finally {
			db?.close()
		}
	}

	fun insertItem(item: DataItem, db: SQLiteConnection) {
		val file = item.file
		val tableName = GpxDbUtils.getTableName(file)
		val map = GpxDbUtils.convertGpxParameters(GpxDbUtils.getItemParameters(item))
		val query = DbUtils.createDbInsertQuery(tableName, map.keys)
		db.execSQL(query, map.values.toTypedArray())
	}

	private fun readGpxDataItem(query: SQLiteCursor): GpxDataItem {
		val file = readItemFile(query, directory = false)
		val item = GpxDataItem.fromDatabase(file)
		val analysis = GpxTrackAnalysis().apply { collectPointData = false }
		processItemParameters(item, query, entries, analysis)
		item.setAnalysis(analysis)
		return item
	}

	private fun readItemFile(query: SQLiteCursor, directory: Boolean): KFile {
		val fileDir: String = query.getString(query.getColumnIndex(FILE_DIR.columnName))
		val fileName = query.getString(query.getColumnIndex(FILE_NAME.columnName))

		val appDir = PlatformUtil.getOsmAndContext().getAppDir()
		val gpxDir = PlatformUtil.getOsmAndContext().getGpxDir()
		return resolveItemFile(appDir, gpxDir, fileName, fileDir, directory)
	}

	private fun processItemParameters(
		item: DataItem,
		query: SQLiteCursor,
		parameters: List<GpxParameter>,
		analysis: GpxTrackAnalysis?
	) {
		for (parameter in parameters) {
			var value = GpxDbUtils.queryColumnValue(query, parameter)
			if (value == null && !parameter.isAppearanceParameter()) {
				value = parameter.defaultValue
			}
			if (parameter.analysisParameter) {
				analysis?.setGpxParameter(parameter, value)
			} else {
				if (parameter == COLOR) {
					value = GpxUtilities.parseColor(value as String?)
				} else if (parameter == COLORING_TYPE) {
					val type = value as String?
					var coloringType = ColoringType.valueOf(ColoringPurpose.TRACK, type)
					val scaleType = GradientScaleType.getGradientTypeByName(type)
					if (coloringType == null && scaleType != null) {
						coloringType = ColoringType.valueOf(scaleType)
						value = coloringType?.getName(null)
					}
				}
				item.setParameter(parameter, value)
			}
		}
	}

	private fun readGpxDirItem(query: SQLiteCursor): GpxDirItem {
		val file = readItemFile(query, directory = true)
		val item = GpxDirItem.fromDatabase(file)
		processItemParameters(item, query, GpxParameter.getGpxDirParameters(), null)
		return item
	}

	fun getTracksMinCreateDate(): Long {
		var minDate = -1L
		var db: SQLiteConnection? = null
		try {
			db = openConnection(true)
			db?.let {
				var query: SQLiteCursor? = null
				try {
					query = db.rawQuery(GPX_MIN_CREATE_DATE, null)
					if (query != null && query.moveToFirst()) {
						minDate = query.getLong(0)
					}
				} finally {
					query?.close()
				}
			}
		} finally {
			db?.close()
		}
		return minDate
	}

	fun getColumnMaxValue(parameter: GpxParameter): String {
		var maxValue = ""
		var db: SQLiteConnection? = null
		try {
			db = openConnection(true)
			if (db != null) {
				val queryString = GPX_MAX_COLUMN_VALUE.format(parameter.columnName)
				var query: SQLiteCursor? = null
				try {
					query = db.rawQuery(queryString, null)
					if (query != null && query.moveToFirst()) {
						maxValue = query.getString(0)
					}
				}
				catch (error: Throwable){
					//Cursor.getString may produce exception when the column value is null or the column type is not a string type
				}
				finally {
					query?.close()
				}
			}
		} finally {
			db?.close()
		}
		return maxValue
	}

	fun getStringIntItemsCollection(
		columnName: String,
		includeEmptyValues: Boolean,
		sortByName: Boolean,
		sortDescending: Boolean
	): List<StringIntPair> {
		val column1 =
			if (includeEmptyValues) CHANGE_NULL_TO_EMPTY_STRING_QUERY_PART.format(columnName) else columnName
		val group =
			if (includeEmptyValues) CHANGE_NULL_TO_EMPTY_GROUP_CONDITION_STRING_QUERY_PART.format(columnName) else columnName
		val includeEmptyValuesPart =
			if (includeEmptyValues) "" else INCLUDE_NON_NULL_COLUMN_CONDITION.format(columnName)
		val orderBy = if (sortByName) columnName else TMP_NAME_COLUMN_COUNT
		val sortDirection = if (sortDescending) "DESC" else "ASC"
		val query = GET_ITEM_COUNT_COLLECTION_BASE.format(
			column1,
			includeEmptyValuesPart,
			group,
			orderBy,
			sortDirection
		)
		return getStringIntItemsCollection(query)
	}

	private fun getStringIntItemsCollection(dataQuery: String): List<StringIntPair> {
		val folderCollection = mutableListOf<StringIntPair>()
		var db: SQLiteConnection? = null
		try {
			db = openConnection(true)
			db?.let {
				var query: SQLiteCursor? = null
				try {
					query = db.rawQuery(dataQuery, null)
					if (query != null && query.moveToFirst()) {
						do {
							folderCollection.add(StringIntPair(query.getString(0), query.getInt(1)))
						} while (query.moveToNext())
					}
				} finally {
					query?.close()
				}
			}
		} finally {
			db?.close()
		}
		return folderCollection
	}

	fun getGpxDataItemsSync(): List<GpxDataItem> {
		val items = mutableSetOf<GpxDataItem>()
		var db: SQLiteConnection? = null
		try {
			db = openConnection(true)
			db?.let {
				var query: SQLiteCursor? = null
				try {
					query = db.rawQuery(GpxDbUtils.getSelectGpxQuery(), null)
					if (query != null && query.moveToFirst()) {
						do {
							items.add(readGpxDataItem(query))
						} while (query.moveToNext())
					}
				} finally {
					query?.close()
				}
			}
		} finally {
			db?.close()
		}
		return items.toList()
	}

	fun getRecentlyModifiedItems(limit: Int): List<GpxDataItem> {
		if (limit <= 0) return emptyList()

		val query = """
        ${GpxDbUtils.getSelectGpxQuery()}
        ORDER BY ${FILE_LAST_MODIFIED_TIME.columnName} DESC
        LIMIT ?
    	""".trimIndent()

		val db = openConnection(true) ?: return emptyList()
		try {
			val cursor = db.rawQuery(query, arrayOf(limit.toString())) ?: return emptyList()
			try {
				val items = mutableListOf<GpxDataItem>()
				while (cursor.moveToNext()) {
					items.add(readGpxDataItem(cursor))
				}
				return items
			} finally {
				cursor.close()
			}
		} finally {
			db.close()
		}
	}

	fun getGpxDataItemsBlocking(): List<GpxDataItem> = runBlocking { getGpxDataItems() }

	suspend fun getGpxDataItems(): List<GpxDataItem> = withContext(Dispatchers.IO) {
		val time = currentTimeMillis()
		val items = getGpxDataItemsSync()
		log.info("Loaded GPX database metadata count=${items.size} in ${currentTimeMillis() - time} ms")
		items
	}

	fun getGpxDirItems(): List<GpxDirItem> {
		val items = mutableSetOf<GpxDirItem>()
		var db: SQLiteConnection? = null
		try {
			db = openConnection(true)
			db?.let {
				var query: SQLiteCursor? = null
				try {
					query = db.rawQuery(GpxDbUtils.getSelectGpxDirQuery(), null)
					if (query != null && query.moveToFirst()) {
						do {
							items.add(readGpxDirItem(query))
						} while (query.moveToNext())
					}
				} finally {
					query?.close()
				}
			}

		} finally {
			db?.close()
		}
		return items.toList()
	}

	fun getGpxDataItem(file: KFile): GpxDataItem? {
		return if (GpxDbUtils.isGpxFile(file)) getDataItem(file) as? GpxDataItem else null
	}

	fun getGpxDirItem(file: KFile): GpxDirItem? {
		return if (file.isDirectory()) getDataItem(file) as? GpxDirItem else null
	}

	private fun getDataItem(file: KFile): DataItem? {
		var db: SQLiteConnection? = null
		try {
			db = openConnection(true)
			db?.let { return getDataItem(file, db) } ?: return null
		} finally {
			db?.close()
		}
	}

	fun getDataItem(file: KFile, db: SQLiteConnection): DataItem? {
		val name = file.name()
		val dir = GpxDbUtils.getGpxFileDir(file)
		val gpxFile = GpxDbUtils.isGpxFile(file)
		val selectQuery =
			if (gpxFile) GpxDbUtils.getSelectGpxQuery() else GpxDbUtils.getSelectGpxDirQuery()
		var query: SQLiteCursor? = null
		try {
			query = db.rawQuery("$selectQuery $GPX_FIND_BY_NAME_AND_DIR", arrayOf(name, dir))
			if (query != null && query.moveToFirst()) {
				return if (gpxFile) readGpxDataItem(query) else readGpxDirItem(query)
			}
		} finally {
			query?.close()
		}
		return null
	}

	fun isDataItemExists(file: KFile, db: SQLiteConnection): Boolean {
		val name = file.name()
		val dir = GpxDbUtils.getGpxFileDir(file)
		val gpxFile = GpxDbUtils.isGpxFile(file)
		val selectQuery =
			if (gpxFile) GpxDbUtils.getSelectGpxQuery(FILE_NAME) else GpxDbUtils.getSelectGpxDirQuery(FILE_NAME)
		var query: SQLiteCursor? = null
		try {
			query = db.rawQuery("$selectQuery $GPX_FIND_BY_NAME_AND_DIR", arrayOf(name, dir))
			if (query != null && query.moveToFirst()) {
				return true
			}
		} finally {
			query?.close()
		}
		return false
	}

	private fun updateAppearanceTimestamp(item: DataItem) {
		var db: SQLiteConnection? = null
		try {
			db = openConnection(true)
			db?.let {
				var cursor: SQLiteCursor? = null
				try {
					val fileName = item.file.name()
					val gpxFile = GpxDbUtils.isGpxFile(item.file)
					val fileDir = GpxDbUtils.getGpxFileDir(item.file)

					val selectQuery = if (gpxFile) GpxDbUtils.getSelectGpxQuery(APPEARANCE_LAST_MODIFIED_TIME)
						else GpxDbUtils.getSelectGpxDirQuery(APPEARANCE_LAST_MODIFIED_TIME)

					val query = "$selectQuery $GPX_FIND_BY_NAME_AND_DIR"

					cursor = it.rawQuery(query, arrayOf(fileName, fileDir))
					if (cursor != null && cursor.moveToFirst()) {
						val timestamp = cursor.getLong(0)
						item.setParameter(APPEARANCE_LAST_MODIFIED_TIME, timestamp)
					}
				} finally {
					cursor?.close()
				}
			}
		} finally {
			db?.close()
		}
	}
}
