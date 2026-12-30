package net.osmand.plus.backup;

import android.os.AsyncTask;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.IndexConstants;
import net.osmand.StateChangedListener;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.backup.PrepareBackupResult.RemoteFilesType;
import net.osmand.plus.settings.backend.backup.SettingsItemType;
import net.osmand.plus.settings.backend.backup.items.SettingsItem;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class ImportBackupItemsTask extends AsyncTask<Void, Void, Boolean> {

	private final OsmandApplication app;
	private final BackupImporter importer;
	private final ImportItemsListener listener;
	private final List<SettingsItem> items;
	private final RemoteFilesType filesType;
	private final StateChangedListener<String> localeListener;
	private final boolean forceReadData;
	private final boolean restoreDeleted;
	private boolean needRestart;

	ImportBackupItemsTask(@NonNull OsmandApplication app,
	                      @NonNull BackupImporter importer,
	                      @NonNull List<SettingsItem> items,
	                      @NonNull RemoteFilesType filesType,
	                      @Nullable ImportItemsListener listener,
	                      boolean forceReadData,
	                      boolean restoreDeleted) {
		this.app = app;
		this.importer = importer;
		this.items = items;
		this.filesType = filesType;
		this.listener = listener;
		this.forceReadData = forceReadData;
		this.restoreDeleted = restoreDeleted;
		localeListener = change -> needRestart = true;
	}

	@Override
	protected void onPreExecute() {
		app.getSettings().PREFERRED_LOCALE.addListener(localeListener);
	}

	@Override
	protected Boolean doInBackground(Void... voids) {
		try {
			List<RemoteFile> remoteFiles = getRemoteFilesForImport();
			importer.importItems(items, remoteFiles, forceReadData, restoreDeleted);
			return !importer.isCancelled();
		} catch (IllegalArgumentException e) {
			NetworkSettingsHelper.LOG.error("Failed to import items from backup", e);
		}
		return false;
	}

	@NonNull
	private List<RemoteFile> getRemoteFilesForImport() {
		PrepareBackupResult backup = app.getBackupHelper().getBackup();
		Map<String, RemoteFile> files = backup.getRemoteFiles(filesType);
		List<RemoteFile> remoteFiles = new ArrayList<>(files.values());
		if (filesType == RemoteFilesType.UNIQUE) {
			// As in isLegacyTrackDuplicate(), skip FILE/tracks/Ride.GPX when GPX/Ride.GPX exists.
			// Both restore to tracks/Ride.GPX, so the old FILE copy could overwrite the edited track.
			String legacyTrackPrefix = SettingsItemType.FILE.name() + "/" + IndexConstants.GPX_INDEX_DIR;
			remoteFiles.removeIf(file -> {
				String fileTypeKey = file.getTypeNamePath();
				if (!fileTypeKey.startsWith(legacyTrackPrefix)) {
					return false;
				}
				String trackName = fileTypeKey.substring(legacyTrackPrefix.length());
				String gpxTypeKey = SettingsItemType.GPX.name() + "/" + trackName;
				return files.containsKey(gpxTypeKey);
			});
		}
		return remoteFiles;
	}

	@Override
	protected void onPostExecute(Boolean success) {
		app.getSettings().PREFERRED_LOCALE.removeListener(localeListener);
		if (listener != null) {
			listener.onImportFinished(success, needRestart);
		}
	}

	public interface ImportItemsListener {
		void onImportFinished(boolean succeed, boolean needRestart);
	}
}
