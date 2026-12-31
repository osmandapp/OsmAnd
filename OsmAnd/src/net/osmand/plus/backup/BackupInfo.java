package net.osmand.plus.backup;

import android.util.Pair;

import androidx.annotation.NonNull;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.inapp.InAppPurchaseUtils;
import net.osmand.plus.settings.backend.backup.exporttype.ExportType;
import net.osmand.plus.settings.backend.backup.items.SettingsItem;
import net.osmand.util.Algorithms;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class BackupInfo {

	public List<RemoteFile> filesToDownload = new ArrayList<>();
	public List<LocalFile> filesToUpload = new ArrayList<>();
	public List<RemoteFile> filesToDelete = new ArrayList<>();
	public List<LocalFile> localFilesToDelete = new ArrayList<>();
	public List<Pair<LocalFile, RemoteFile>> filesToMerge = new ArrayList<>();

	public List<SettingsItem> itemsToUpload;
	public List<SettingsItem> itemsToDelete;
	public List<SettingsItem> itemsToLocalDelete;
	public List<LocalFile> filteredFilesToUpload;
	public List<RemoteFile> filteredFilesToDelete;
	public List<RemoteFile> filteredFilesToDownload;
	public List<Pair<LocalFile, RemoteFile>> filteredFilesToMerge;
	public List<LocalFile> filteredLocalFilesToDelete;

	private final boolean autoSync;

	public BackupInfo(boolean autoSync) {
		this.autoSync = autoSync;
	}

	void createItemCollections(@NonNull OsmandApplication app) {
		createFilteredFilesToDownload(app);
		createFilteredFilesToUpload(app);
		createItemsToUpload();
		createFilteredFilesToDelete(app);
		createItemsToDelete();
		createFilteredFilesToMerge(app);
		createFilteredLocalFilesToDelete();
		createLocalItemsToDelete();
	}

	private void createItemsToUpload() {
		Set<SettingsItem> items = new HashSet<>();
		for (LocalFile localFile : filteredFilesToUpload) {
			SettingsItem item = localFile.item;
			if (item != null) {
				items.add(item);
			}
		}
		itemsToUpload = getSortedItems(items);
	}

	private void createItemsToDelete() {
		Set<SettingsItem> items = new HashSet<>();
		for (RemoteFile remoteFile : filteredFilesToDelete) {
			SettingsItem item = remoteFile.item;
			if (item != null) {
				items.add(item);
			}
		}
		itemsToDelete = getSortedItems(items);
	}

	private void createLocalItemsToDelete() {
		Set<SettingsItem> items = new HashSet<>();
		for (LocalFile localFile : filteredLocalFilesToDelete) {
			SettingsItem item = localFile.item;
			if (item != null) {
				items.add(item);
			}
		}
		itemsToLocalDelete = getSortedItems(items);
	}

	@NonNull
	private List<SettingsItem> getSortedItems(@NonNull Set<SettingsItem> settingsItems) {
		List<SettingsItem> items = new ArrayList<>(settingsItems);
		Collections.sort(items, (o1, o2) -> -Long.compare(o1.getLastModifiedTime(), o2.getLastModifiedTime()));
		return items;
	}

	private void createFilteredFilesToDownload(@NonNull OsmandApplication app) {
		List<RemoteFile> files = new ArrayList<>();
		BackupHelper helper = app.getBackupHelper();
		for (RemoteFile remoteFile : filesToDownload) {
			ExportType type = ExportType.findBy(remoteFile);
			// manual sync warns about a name too long for the device, auto sync would repeat it on every run
			boolean skip = autoSync && BackupUtils.isFileNameTooLong(remoteFile.getName());
			// a free account in a car syncs only the types of the free version
			skip |= autoSync && type != null && !InAppPurchaseUtils.isExportTypeAvailable(app, type);
			if (type != null && !skip && helper.getBackupTypePref(type, autoSync).get()) {
				files.add(remoteFile);
			}
		}
		filteredFilesToDownload = files;
	}

	private void createFilteredFilesToUpload(@NonNull OsmandApplication app) {
		List<LocalFile> files = new ArrayList<>();
		BackupHelper helper = app.getBackupHelper();
		for (LocalFile localFile : filesToUpload) {
			ExportType type = ExportType.findBy(localFile.item);
			if (type != null && helper.getBackupTypePref(type, autoSync).get()
					&& InAppPurchaseUtils.isExportTypeAvailable(app, type)
					&& (type.isAvailableInFreeVersion() || !helper.isFreeAccountOnServer())) {
				files.add(localFile);
			}
		}
		filteredFilesToUpload = files;
	}

	private void createFilteredFilesToDelete(@NonNull OsmandApplication app) {
		List<RemoteFile> files = new ArrayList<>();
		BackupHelper helper = app.getBackupHelper();
		for (RemoteFile remoteFile : filesToDelete) {
			ExportType type = ExportType.findBy(remoteFile);
			if (type != null && helper.getBackupTypePref(type, autoSync).get()) {
				files.add(remoteFile);
			}
		}
		filteredFilesToDelete = files;
	}

	private void createFilteredLocalFilesToDelete() {
		List<LocalFile> files = new ArrayList<>();
		for (LocalFile localFile : localFilesToDelete) {
			ExportType exportType = ExportType.findBy(localFile.item);
			if (exportType != null && exportType.isAvailable()) {
				files.add(localFile);
			}
		}
		filteredLocalFilesToDelete = files;
	}

	private void createFilteredFilesToMerge(@NonNull OsmandApplication app) {
		List<Pair<LocalFile, RemoteFile>> files = new ArrayList<>();
		Set<SettingsItem> items = new HashSet<>();
		BackupHelper helper = app.getBackupHelper();
		for (Pair<LocalFile, RemoteFile> pair : filesToMerge) {
			SettingsItem item = pair.first.item;
			if (!items.contains(item)) {
				ExportType type = ExportType.findBy(pair.second);
				if (type != null && helper.getBackupTypePref(type, autoSync).get()) {
					files.add(pair);
					items.add(item);
				}
			}
		}
		filteredFilesToMerge = files;
	}

	public boolean hasFilteredFiles() {
		return !Algorithms.isEmpty(filteredFilesToUpload)
				|| !Algorithms.isEmpty(filteredFilesToDelete)
				|| !Algorithms.isEmpty(filteredFilesToDownload)
				|| !Algorithms.isEmpty(filteredFilesToMerge)
				|| !Algorithms.isEmpty(filteredLocalFilesToDelete);
	}

	@NonNull
	@Override
	public String toString() {
		return "BackupInfo {" +
				" filesToDownload=" + filesToDownload.size() +
				", filesToUpload=" + filesToUpload.size() +
				", filesToDelete=" + filesToDelete.size() +
				", localFilesToDelete=" + localFilesToDelete.size() +
				", filesToMerge=" + filesToMerge.size() +
				" }";
	}
}
