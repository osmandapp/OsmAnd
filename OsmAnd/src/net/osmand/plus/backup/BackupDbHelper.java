package net.osmand.plus.backup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.api.SQLiteAPI.SQLiteConnection;
import net.osmand.plus.api.SQLiteAPI.SQLiteCursor;
import net.osmand.plus.utils.AndroidDbUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class BackupDbHelper {

	private final OsmandApplication app;
	private final CloudFileNameNormalizer normalizer;

	private static final String DB_NAME = "backup_files";
	private static final int DB_VERSION = 4;
	private static final String UPLOADED_FILES_TABLE_NAME = "uploaded_files";
	private static final String UPLOADED_FILE_COL_TYPE = "type";
	private static final String UPLOADED_FILE_COL_NAME = "name";
	private static final String UPLOADED_FILE_COL_UPLOAD_TIME = "upload_time";
	private static final String UPLOADED_FILE_COL_MD5_DIGEST = "md5_digest";

	private static final String UPLOADED_FILES_TABLE_CREATE = "CREATE TABLE IF NOT EXISTS " + UPLOADED_FILES_TABLE_NAME + " (" +
			UPLOADED_FILE_COL_TYPE + " TEXT, " +
			UPLOADED_FILE_COL_NAME + " TEXT, " +
			UPLOADED_FILE_COL_UPLOAD_TIME + " long, " +
			UPLOADED_FILE_COL_MD5_DIGEST + " TEXT);";

	private static final String UPLOADED_FILES_INDEX_TYPE_NAME = "indexTypeName";

	private static final String UPLOADED_FILE_ALL_COLUMNS =
					UPLOADED_FILE_COL_TYPE + ", " +
					UPLOADED_FILE_COL_NAME + ", " +
					UPLOADED_FILE_COL_UPLOAD_TIME + ", " +
					UPLOADED_FILE_COL_MD5_DIGEST;

	private static final String LAST_MODIFIED_TABLE_NAME = "last_modified_items";
	private static final String LAST_MODIFIED_COL_NAME = "name";
	private static final String LAST_MODIFIED_COL_MODIFIED_TIME = "last_modified_time";
	private static final String LAST_MODIFIED_TABLE_CREATE = "CREATE TABLE IF NOT EXISTS " + LAST_MODIFIED_TABLE_NAME + " (" +
			LAST_MODIFIED_COL_NAME + " TEXT, " +
			LAST_MODIFIED_COL_MODIFIED_TIME + " long);";

	private static final String STATISTICS_TABLE_NAME = "autosync_statistics";
	private static final String STATISTICS_COL_TYPE = "type";
	private static final String STATISTICS_COL_NAME = "name";
	private static final String STATISTICS_COL_TIME = "time";
	private static final String STATISTICS_COL_FILE_SIZE = "file_size";
	private static final String STATISTICS_COL_ACTION = "action";

	private static final String STATISTICS_TABLE_CREATE = "CREATE TABLE IF NOT EXISTS " + STATISTICS_TABLE_NAME + " (" +
			STATISTICS_COL_TYPE + " TEXT, " +
			STATISTICS_COL_NAME + " TEXT, " +
			STATISTICS_COL_TIME + " long, " +
			STATISTICS_COL_FILE_SIZE + " long, " +
			STATISTICS_COL_ACTION + " INTEGER);";

	private static final String STATISTICS_ALL_COLUMNS =
							STATISTICS_COL_TYPE + ", " +
							STATISTICS_COL_NAME + ", " +
							STATISTICS_COL_TIME + ", " +
							STATISTICS_COL_FILE_SIZE + ", " +
							STATISTICS_COL_ACTION;

	public enum AutoSyncActionType {
		UPLOAD,
		DOWNLOAD;

		public static AutoSyncActionType valueOf(int ordinal) {
			AutoSyncActionType[] values = AutoSyncActionType.values();
			return ordinal >= 0 && ordinal < values.length ? values[ordinal] : UPLOAD;
		}
	}

	public record AutoSyncEvent(@NonNull String type, @NonNull String name, long time,
	                            long fileSize, @NonNull AutoSyncActionType actionType) {

	}

	public BackupDbHelper(@NonNull OsmandApplication app, @NonNull CloudFileNameNormalizer normalizer) {
		this.app = app;
		this.normalizer = normalizer;
	}

	@Nullable
	public SQLiteConnection openConnection(boolean readonly) {
		SQLiteConnection conn = app.getSQLiteAPI().getOrCreateDatabase(DB_NAME, readonly);
		if (conn != null && conn.getVersion() < DB_VERSION) {
			if (readonly) {
				conn.close();
				conn = app.getSQLiteAPI().getOrCreateDatabase(DB_NAME, false);
			}
			if (conn != null) {
				int version = conn.getVersion();
				if (version == 0) {
					onCreate(conn);
				} else {
					onUpgrade(conn, version, DB_VERSION);
				}
				conn.setVersion(DB_VERSION);
			}
		}
		return conn;
	}

	public void onCreate(SQLiteConnection db) {
		db.execSQL(UPLOADED_FILES_TABLE_CREATE);
		db.execSQL("CREATE INDEX IF NOT EXISTS " + UPLOADED_FILES_INDEX_TYPE_NAME + " ON " + UPLOADED_FILES_TABLE_NAME
				+ " (" + UPLOADED_FILE_COL_TYPE + ", " + UPLOADED_FILE_COL_NAME + ");");
		db.execSQL(LAST_MODIFIED_TABLE_CREATE);
		db.execSQL(STATISTICS_TABLE_CREATE);
	}

	public void onUpgrade(SQLiteConnection db, int oldVersion, int newVersion) {
		if (oldVersion < 2) {
			db.execSQL(LAST_MODIFIED_TABLE_CREATE);
		}
		if (oldVersion < 3) {
			db.execSQL("ALTER TABLE " + UPLOADED_FILES_TABLE_NAME + " ADD " + UPLOADED_FILE_COL_MD5_DIGEST + " TEXT");
		}
		if (oldVersion < 4) {
			db.execSQL(STATISTICS_TABLE_CREATE);
		}
		db.execSQL("CREATE INDEX IF NOT EXISTS " + UPLOADED_FILES_INDEX_TYPE_NAME + " ON " + UPLOADED_FILES_TABLE_NAME
				+ " (" + UPLOADED_FILE_COL_TYPE + ", " + UPLOADED_FILE_COL_NAME + ");");
	}

	public boolean removeUploadedFileInfo(@NonNull UploadedFileInfo info) {
		SQLiteConnection db = openConnection(false);
		if (db != null) {
			try {
				for (String name : getStoredNames(db, info.getType(), info.getName())) {
					db.execSQL("DELETE FROM " + UPLOADED_FILES_TABLE_NAME + " WHERE " +
									UPLOADED_FILE_COL_TYPE + " = ? AND " + UPLOADED_FILE_COL_NAME + " = ?",
							new Object[] {info.getType(), name});
				}
			} finally {
				db.close();
			}
			return true;
		}
		return false;
	}

	// every row with the same normalized name, as sync matches them
	@NonNull
	private List<String> getStoredNames(@NonNull SQLiteConnection db, @NonNull String type, @NonNull String name) {
		List<String> forms = normalizer.getNameForms(name);
		if (forms.size() == 1) {
			return forms;
		}
		String normalizedName = normalizer.normalize(name);
		List<String> names = new ArrayList<>();
		SQLiteCursor query = db.rawQuery(
				"SELECT " + UPLOADED_FILE_COL_NAME +
						" FROM " + UPLOADED_FILES_TABLE_NAME +
						" WHERE " + UPLOADED_FILE_COL_TYPE + " = ?",
				new String[] {type});
		if (query != null && query.moveToFirst()) {
			do {
				String storedName = query.getString(0);
				if (normalizedName.equals(normalizer.normalize(storedName))) {
					names.add(storedName);
				}
			} while (query.moveToNext());
		}
		if (query != null) {
			query.close();
		}
		return names;
	}

	public boolean removeUploadedFileInfos() {
		SQLiteConnection db = openConnection(false);
		if (db != null) {
			try {
				db.execSQL("DELETE FROM " + UPLOADED_FILES_TABLE_NAME);
			} finally {
				db.close();
			}
			return true;
		}
		return false;
	}

	private void updateUploadedFileInfo(@NonNull SQLiteConnection db, @NonNull UploadedFileInfo info) {
		db.execSQL(
				"UPDATE " + UPLOADED_FILES_TABLE_NAME + " SET "
						+ UPLOADED_FILE_COL_UPLOAD_TIME + " = ?, "
						+ UPLOADED_FILE_COL_MD5_DIGEST + " = ? "
						+ "WHERE " + UPLOADED_FILE_COL_TYPE + " = ? AND " + UPLOADED_FILE_COL_NAME + " = ?",
				new Object[] {info.getUploadTime(), info.getMd5Digest(), info.getType(), info.getName()});
	}

	private void addUploadedFileInfo(@NonNull SQLiteConnection db, @NonNull UploadedFileInfo info) {
		Map<String, Object> rowsMap = new LinkedHashMap<>();
		rowsMap.put(UPLOADED_FILE_COL_TYPE, info.getType());
		rowsMap.put(UPLOADED_FILE_COL_NAME, info.getName());
		rowsMap.put(UPLOADED_FILE_COL_UPLOAD_TIME, info.getUploadTime());
		rowsMap.put(UPLOADED_FILE_COL_MD5_DIGEST, info.getMd5Digest());

		db.execSQL(AndroidDbUtils.createDbInsertQuery(UPLOADED_FILES_TABLE_NAME, rowsMap.keySet()), rowsMap.values().toArray());
	}

	@NonNull
	public List<UploadedFileInfo> getUploadedFileInfos() {
		List<UploadedFileInfo> infos = new ArrayList<>();
		SQLiteConnection db = openConnection(true);
		if (db != null) {
			try {
				SQLiteCursor query = db.rawQuery(
						"SELECT " + UPLOADED_FILE_ALL_COLUMNS +
								" FROM " + UPLOADED_FILES_TABLE_NAME, null);
				if (query != null && query.moveToFirst()) {
					do {
						UploadedFileInfo info = readUploadedFileInfo(query);
						infos.add(info);
					} while (query.moveToNext());
				}
				if (query != null) {
					query.close();
				}
			} finally {
				db.close();
			}
		}
		return infos;
	}

	@NonNull
	public Map<String, UploadedFileInfo> getUploadedFileInfoMap() {
		Map<String, UploadedFileInfo> infoMap = new HashMap<>();
		SQLiteConnection db = openConnection(true);
		if (db != null) {
			try {
				SQLiteCursor query = db.rawQuery(
						"SELECT " + UPLOADED_FILE_ALL_COLUMNS +
								" FROM " + UPLOADED_FILES_TABLE_NAME, null);
				if (query != null && query.moveToFirst()) {
					do {
						UploadedFileInfo info = readUploadedFileInfo(query);
						String key = getUploadedFileInfoKey(info.getType(), info.getName());
						if (normalizer.isPreferred(info, infoMap.get(key))) {
							infoMap.put(key, info);
						}
					} while (query.moveToNext());
				}
				if (query != null) {
					query.close();
				}
			} finally {
				db.close();
			}
		}
		return infoMap;
	}

	@NonNull
	public String getUploadedFileInfoKey(@NonNull String type, @NonNull String name) {
		return type + "___" + normalizer.normalize(name);
	}

	// the newer of the NFC and NFD rows, as getUploadedFileInfoMap picks, without reading the whole table
	@Nullable
	public UploadedFileInfo getUploadedFileInfoOfAnyForm(@NonNull String type, @NonNull String name) {
		SQLiteConnection db = openConnection(true);
		if (db == null) {
			return null;
		}
		try {
			UploadedFileInfo info = null;
			for (String formName : normalizer.getNameForms(name)) {
				UploadedFileInfo formInfo = getUploadedFileInfo(db, type, formName);
				if (formInfo != null && normalizer.isPreferred(formInfo, info)) {
					info = formInfo;
				}
			}
			return info;
		} finally {
			db.close();
		}
	}

	@Nullable
	public UploadedFileInfo getUploadedFileInfo(@NonNull String type, @NonNull String name) {
		UploadedFileInfo info = null;
		SQLiteConnection db = openConnection(true);
		if (db != null) {
			try {
				info = getUploadedFileInfo(db, type, name);
			} finally {
				db.close();
			}
		}
		return info;
	}

	@Nullable
	public UploadedFileInfo getUploadedFileInfo(@NonNull SQLiteConnection db, @NonNull String type, @NonNull String name) {
		UploadedFileInfo info = null;
		SQLiteCursor query = db.rawQuery(
				"SELECT " + UPLOADED_FILE_ALL_COLUMNS +
						" FROM " + UPLOADED_FILES_TABLE_NAME +
						" WHERE " + UPLOADED_FILE_COL_TYPE + " = ? AND " +
						UPLOADED_FILE_COL_NAME + " = ?",
				new String[] {type, name});
		if (query != null && query.moveToFirst()) {
			info = readUploadedFileInfo(query);
		}
		if (query != null) {
			query.close();
		}
		return info;
	}

	public void updateFileUploadTime(@NonNull String type, @NonNull String fileName, long updateTime) {
		SQLiteConnection db = openConnection(false);
		if (db != null) {
			try {
				UploadedFileInfo info = getUploadedFileInfo(db, type, fileName);
				if (info != null) {
					info.setUploadTime(updateTime);
					updateUploadedFileInfo(db, info);
				} else {
					info = new UploadedFileInfo(type, fileName, updateTime);
					addUploadedFileInfo(db, info);
				}
			} finally {
				db.close();
			}
		}
	}

	public void updateFileMd5Digest(@NonNull String type, @NonNull String fileName, @NonNull String md5Digest) {
		SQLiteConnection db = openConnection(false);
		if (db != null) {
			try {
				UploadedFileInfo info = getUploadedFileInfo(db, type, fileName);
				if (info != null) {
					info.setMd5Digest(md5Digest);
					updateUploadedFileInfo(db, info);
				} else {
					info = new UploadedFileInfo(type, fileName, 0, md5Digest);
					addUploadedFileInfo(db, info);
				}
			} finally {
				db.close();
			}
		}
	}

	public void updateUploadedFileInfo(@NonNull UploadedFileInfo info) {
		SQLiteConnection db = openConnection(false);
		if (db != null) {
			try {
				updateUploadedFileInfo(db, info);
			} finally {
				db.close();
			}
		}
	}

	@NonNull
	private UploadedFileInfo readUploadedFileInfo(SQLiteCursor query) {
		String type = query.getString(0);
		String name = query.getString(1);
		long uploadTime = query.getLong(2);
		String md5Digest = query.getString(3);
		return new UploadedFileInfo(type, name, uploadTime, md5Digest);
	}

	public void addAutoSyncEvent(@NonNull AutoSyncEvent event) {
		SQLiteConnection db = openConnection(false);
		if (db != null) {
			try {
				Map<String, Object> map = new LinkedHashMap<>();
				map.put(STATISTICS_COL_TYPE, event.type());
				map.put(STATISTICS_COL_NAME, event.name());
				map.put(STATISTICS_COL_TIME, event.time());
				map.put(STATISTICS_COL_FILE_SIZE, event.fileSize());
				map.put(STATISTICS_COL_ACTION, event.actionType().ordinal());

				db.execSQL(AndroidDbUtils.createDbInsertQuery(STATISTICS_TABLE_NAME, map.keySet()), map.values().toArray());
			} finally {
				db.close();
			}
		}
	}

	@NonNull
	public List<AutoSyncEvent> getAutoSyncEvents() {
		List<AutoSyncEvent> events = new ArrayList<>();
		SQLiteConnection db = openConnection(true);
		if (db != null) {
			try {
				SQLiteCursor query = db.rawQuery("SELECT " + STATISTICS_ALL_COLUMNS +
								" FROM " + STATISTICS_TABLE_NAME +
								" ORDER BY " + STATISTICS_COL_TIME + " DESC", null);
				if (query != null && query.moveToFirst()) {
					do {
						events.add(readAutoSyncEvent(query));
					} while (query.moveToNext());
				}
				if (query != null) {
					query.close();
				}
			} finally {
				db.close();
			}
		}
		return events;
	}

	@NonNull
	private AutoSyncEvent readAutoSyncEvent(@NonNull SQLiteCursor query) {
		String type = query.getString(0);
		String name = query.getString(1);
		long time = query.getLong(2);
		long fileSize = query.getLong(3);
		int actionType = query.getInt(4);
		return new AutoSyncEvent(type, name, time, fileSize, AutoSyncActionType.valueOf(actionType));
	}

	public boolean removeAutoSyncStatistics() {
		SQLiteConnection db = openConnection(false);
		if (db != null) {
			try {
				db.execSQL("DELETE FROM " + STATISTICS_TABLE_NAME);
			} finally {
				db.close();
			}
			return true;
		}
		return false;
	}

	public void setLastModifiedTime(@NonNull String name, long lastModifiedTime) {
		SQLiteConnection db = openConnection(false);
		if (db != null) {
			try {
				db.execSQL("DELETE FROM " + LAST_MODIFIED_TABLE_NAME +
						" WHERE " + LAST_MODIFIED_COL_NAME + " = ?", new Object[] {name});
				db.execSQL("INSERT INTO " + LAST_MODIFIED_TABLE_NAME + "(" + LAST_MODIFIED_COL_NAME + ", "
								+ LAST_MODIFIED_COL_MODIFIED_TIME + ") VALUES (?, ?)",
						new Object[] {name, lastModifiedTime});
			} finally {
				db.close();
			}
		}
	}

	public long getLastModifiedTime(@NonNull String name) {
		long res = 0;
		SQLiteConnection db = openConnection(true);
		if (db != null) {
			try {
				SQLiteCursor query = db.rawQuery(
						"SELECT " + LAST_MODIFIED_COL_MODIFIED_TIME +
								" FROM " + LAST_MODIFIED_TABLE_NAME +
								" WHERE " + LAST_MODIFIED_COL_NAME + " = ?",
						new String[] {name});
				if (query != null && query.moveToFirst()) {
					res = query.getLong(0);
				}
				if (query != null) {
					query.close();
				}
			} finally {
				db.close();
			}
		}
		return res;
	}
}
