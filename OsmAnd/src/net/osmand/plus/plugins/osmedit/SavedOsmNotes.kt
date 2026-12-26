package net.osmand.plus.plugins.osmedit

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import net.osmand.PlatformUtil
import net.osmand.data.QuadRect
import net.osmand.plus.plugins.osmedit.OsmBugsLayer.OpenStreetNote
import org.json.JSONArray
import org.json.JSONException
import java.util.concurrent.TimeUnit

/**
 * OSM notes as they were loaded last. The map shows these, so it does not depend on the connection.
 */
class SavedOsmNotes(context: Context, name: String) : SQLiteOpenHelper(context, name, null, DB_VERSION) {

	private val log = PlatformUtil.getLog(SavedOsmNotes::class.java)

	override fun onCreate(db: SQLiteDatabase) {
		db.execSQL("CREATE TABLE $TABLE ($ID INTEGER PRIMARY KEY, $LAT REAL, $LON REAL, " +
				"$OPENED INTEGER, $COMMENTS TEXT, $LOADED INTEGER)")
		db.execSQL("CREATE INDEX ${TABLE}_$LAT ON $TABLE ($LAT)")
	}

	override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
	}

	/**
	 * @param complete the server sent all notes of the area, so other saved notes there are gone
	 * @param closed the notes include closed ones, otherwise the saved closed notes are kept
	 * @return true if this changes the notes of the area
	 */
	fun save(bounds: QuadRect, notes: List<OpenStreetNote>, complete: Boolean, closed: Boolean): Boolean {
		val now = System.currentTimeMillis()
		val oldValues = mutableMapOf<Long, Pair<Boolean, String>>()
		val replaced = if (closed) IN_BOUNDS else "$IN_BOUNDS AND $OPENED = 1"
		val newValues = notes.associate { it.id to Pair(it.isOpened, toJson(it)) }
		try {
			val db = writableDatabase
			db.beginTransaction()
			try {
				db.delete(TABLE, "$LOADED < ?", arrayOf((now - KEEP_TIME).toString()))
				query(db, bounds, replaced) { oldValues[it.getLong(0)] = Pair(it.getInt(3) == 1, it.getString(4)) }
				if (complete) {
					db.delete(TABLE, replaced, boundsArgs(bounds))
				}
				for (note in notes) {
					val values = ContentValues()
					values.put(ID, note.id)
					values.put(LAT, note.latitude)
					values.put(LON, note.longitude)
					values.put(OPENED, if (note.isOpened) 1 else 0)
					values.put(COMMENTS, newValues[note.id]?.second)
					values.put(LOADED, now)
					db.insertWithOnConflict(TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE)
				}
				db.setTransactionSuccessful()
			} finally {
				db.endTransaction()
			}
		} catch (e: RuntimeException) {
			log.error("Error saving OSM notes", e)
		}
		return if (complete) oldValues != newValues else newValues.any { oldValues[it.key] != it.value }
	}

	fun setOpened(id: Long, opened: Boolean) {
		try {
			val values = ContentValues()
			values.put(OPENED, if (opened) 1 else 0)
			writableDatabase.update(TABLE, values, "$ID = ?", arrayOf(id.toString()))
		} catch (e: RuntimeException) {
			log.error("Error updating a saved OSM note", e)
		}
	}

	fun get(bounds: QuadRect): List<OpenStreetNote> {
		val notes = mutableListOf<OpenStreetNote>()
		try {
			query(readableDatabase, bounds, IN_BOUNDS) {
				val note = OpenStreetNote()
				note.id = it.getLong(0)
				note.latitude = it.getDouble(1)
				note.longitude = it.getDouble(2)
				note.isOpened = it.getInt(3) == 1
				addComments(note, it.getString(4))
				notes.add(note)
			}
		} catch (e: RuntimeException) {
			log.error("Error reading saved OSM notes", e)
		} catch (e: JSONException) {
			log.error("Error reading saved OSM notes", e)
		}
		return notes
	}

	private fun query(db: SQLiteDatabase, bounds: QuadRect, selection: String, onRow: (Cursor) -> Unit) {
		db.query(TABLE, arrayOf(ID, LAT, LON, OPENED, COMMENTS), selection, boundsArgs(bounds), null, null, null).use {
			while (it.moveToNext()) {
				onRow(it)
			}
		}
	}

	private fun toJson(note: OpenStreetNote): String {
		val json = JSONArray()
		for (comment in note.comments) {
			json.put(JSONArray(listOf(comment.date, comment.user, comment.text)))
		}
		return json.toString()
	}

	private fun addComments(note: OpenStreetNote, comments: String) {
		val json = JSONArray(comments)
		for (i in 0 until json.length()) {
			val comment = json.getJSONArray(i)
			note.addComment(comment.getString(0), comment.getString(1), comment.getString(2))
		}
	}

	private fun boundsArgs(bounds: QuadRect) = arrayOf(
		bounds.bottom.toString(), bounds.top.toString(), bounds.left.toString(), bounds.right.toString())

	companion object {
		private const val DB_VERSION = 1

		private const val TABLE = "notes"
		private const val ID = "id"
		private const val LAT = "latitude"
		private const val LON = "longitude"
		private const val OPENED = "opened"
		private const val COMMENTS = "comments"
		private const val LOADED = "loaded"

		private const val IN_BOUNDS = "$LAT BETWEEN ? AND ? AND $LON BETWEEN ? AND ?"

		private val KEEP_TIME = TimeUnit.DAYS.toMillis(90)
	}
}
