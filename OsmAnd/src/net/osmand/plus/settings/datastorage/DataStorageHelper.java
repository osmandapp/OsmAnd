package net.osmand.plus.settings.datastorage;

import android.app.ProgressDialog;
import android.os.Environment;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;

import net.osmand.IProgress;
import net.osmand.data.ValueHolder;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.ProgressImplementation;
import net.osmand.plus.R;
import net.osmand.plus.resources.ReloadIndexesTask.ReloadIndexesListener;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.settings.datastorage.item.StorageItem;
import net.osmand.plus.utils.FileUtils;

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;

public class DataStorageHelper {

	public static final String INTERNAL_STORAGE = "internal_storage";
	public static final String EXTERNAL_STORAGE = "external_storage";
	public static final String SHARED_STORAGE = "shared_storage";
	public static final String MULTIUSER_STORAGE = "multiuser_storage";
	public static final String VISIBLE_EXTERNAL_STORAGE = "visible_external_storage";
	public static final String MANUALLY_SPECIFIED = "manually_specified";

	private final OsmandApplication app;
	private final List<StorageItem> storageItems = new ArrayList<>();

	private StorageItem currentDataStorage;
	private StorageItem manuallySpecified;

	private int currentStorageType;
	private String currentStoragePath;

	public DataStorageHelper(@NonNull OsmandApplication app) {
		this.app = app;
		prepareData();
	}

	@NonNull
	public List<StorageItem> getStorageItems() {
		return storageItems;
	}

	public StorageItem getCurrentStorage() {
		return currentDataStorage;
	}

	private void prepareData() {
		initStorageItems();
	}

	private void initStorageItems() {
		OsmandSettings settings = app.getSettings();
		if (settings.getExternalStorageDirectoryTypeV19() >= 0) {
			currentStorageType = settings.getExternalStorageDirectoryTypeV19();
		} else {
			ValueHolder<Integer> vh = new ValueHolder<>();
			if (vh.value != null && vh.value >= 0) {
				currentStorageType = vh.value;
			} else {
				currentStorageType = 0;
			}
		}
		currentStoragePath = settings.getExternalStorageDirectory().getAbsolutePath();

		//internal storage
		StorageItem internalStorageItem = StorageItem.builder()
				.setKey(INTERNAL_STORAGE)
				.setTitle(app.getString(R.string.storage_directory_internal_app))
				.setDirectory(settings.getInternalAppPath().getAbsolutePath())
				.setDescription(app.getString(R.string.internal_app_storage_description))
				.setType(OsmandSettings.EXTERNAL_STORAGE_TYPE_INTERNAL_FILE)
				.setIconResIds(R.drawable.ic_action_phone, R.drawable.ic_action_phone_filled)
				.createItem();
		addItem(internalStorageItem);

		//shared storage, offered only while it is in use or the legacy folder still exists
		StorageItem sharedStorageItem = StorageItem.builder()
				.setKey(SHARED_STORAGE)
				.setTitle(app.getString(R.string.storage_directory_shared))
				.setDirectory(settings.getDefaultInternalStorage().getAbsolutePath())
				.setDescription(app.getString(R.string.shared_app_storage_description))
				.setType(OsmandSettings.EXTERNAL_STORAGE_TYPE_DEFAULT)
				.setIconResId(R.drawable.ic_action_device_alert)
				.createItem();
		if (currentStorageType == OsmandSettings.EXTERNAL_STORAGE_TYPE_DEFAULT || settings.getDefaultInternalStorage().isDirectory()) {
			addItem(sharedStorageItem);
		}

		//external storage
		File[] externals = app.getExternalFilesDirs(null);
		if (externals != null) {
			listStorages(externals, EXTERNAL_STORAGE, R.string.storage_directory_external, null,
					OsmandSettings.EXTERNAL_STORAGE_TYPE_EXTERNAL_FILE);
		}

		//media storage, open to file managers and USB
		@SuppressWarnings("deprecation")
		File[] mediaDirs = app.getExternalMediaDirs();
		if (mediaDirs != null) {
			listStorages(mediaDirs, VISIBLE_EXTERNAL_STORAGE, R.string.storage_directory_media,
					app.getString(R.string.media_app_storage_description),
					OsmandSettings.EXTERNAL_STORAGE_TYPE_MEDIA);
		}

		//multi user storage
		File[] obbDirs = app.getObbDirs();
		if (obbDirs != null) {
			listStorages(obbDirs, MULTIUSER_STORAGE, R.string.storage_directory_multiuser, null,
					OsmandSettings.EXTERNAL_STORAGE_TYPE_OBB);
		}

		//manually specified storage
		manuallySpecified = StorageItem.builder()
				.setKey(MANUALLY_SPECIFIED)
				.setTitle(app.getString(R.string.storage_directory_manual))
				.setDirectory(currentStoragePath)
				.setType(OsmandSettings.EXTERNAL_STORAGE_TYPE_SPECIFIED)
				.setIconResId(R.drawable.ic_action_folder)
				.createItem();
		storageItems.add(manuallySpecified);

		if (currentDataStorage == null) {
			currentDataStorage = manuallySpecified;
		}
	}

	private void listStorages(File[] dirs, String keyPrefix, int titleRes, @Nullable String description, int storageType) {
		int visibleIndex = 0;
		for (File dir : dirs) {
			if (dir != null) {
				visibleIndex++;
				int notSelectedIcon = getIconResForExternalStorage(dir, false);
				int selectedIcon = getIconResForExternalStorage(dir, true);
				StorageItem item = StorageItem.builder()
						.setKey(keyPrefix + visibleIndex)
						.setTitle(storageType == OsmandSettings.EXTERNAL_STORAGE_TYPE_MEDIA && dirs.length == 1
								? app.getString(titleRes) : app.getString(titleRes) + " " + visibleIndex)
						.setDirectory(dir.getAbsolutePath())
						.setDescription(description)
						.setType(storageType)
						.setIconResIds(notSelectedIcon, selectedIcon)
						.createItem();
				addItem(item);
			}
		}
	}

	@DrawableRes
	private int getIconResForExternalStorage(File dir, boolean selected) {
		return Environment.isExternalStorageRemovable(dir)
				? selected ? R.drawable.ic_actiond_sdcard_filled : R.drawable.ic_sdcard
				: R.drawable.ic_action_folder;
	}

	private void addItem(StorageItem item) {
		if (currentStorageType == item.getType() && (SHARED_STORAGE.equals(item.getKey())
				? isSharedStorageDirectory(new File(currentStoragePath), new File(item.getDirectory()))
				: currentStoragePath.equals(item.getDirectory()))) {
			currentDataStorage = item;
		}
		storageItems.add(item);
	}

	/**
	 * Google Play clears the obb folders of an app when it installs an update.
	 */
	public static boolean isClearedOnAppUpdate(@NonNull OsmandApplication app, @NonNull String directory) {
		File[] obbDirs = app.getObbDirs();
		if (obbDirs != null) {
			for (File dir : obbDirs) {
				if (dir != null && (directory + File.separator).startsWith(dir.getAbsolutePath() + File.separator)) {
					return true;
				}
			}
		}
		return false;
	}

	public static boolean isSharedStorageDirectory(@NonNull File directory, @NonNull File sharedStorage) {
		if (isSameDirectory(directory, sharedStorage)) {
			return true;
		}
		// The primary shared volume also accepts case variants of the legacy folder name.
		File parent = directory.getParentFile();
		File sharedParent = sharedStorage.getParentFile();
		return parent != null && sharedParent != null && directory.getName().equalsIgnoreCase(sharedStorage.getName())
				&& isSameDirectory(parent, sharedParent);
	}

	private static boolean isSameDirectory(@NonNull File first, @NonNull File second) {
		if (first.equals(second)) {
			return true;
		}
		try {
			return first.getCanonicalFile().equals(second.getCanonicalFile());
		} catch (IOException e) {
			return false;
		}
	}

	public StorageItem getManuallySpecified() {
		return manuallySpecified;
	}

	public StorageItem getStorage(String key) {
		if (key != null) {
			for (StorageItem storageItem : storageItems) {
				if (key.equals(storageItem.getKey())) {
					return storageItem;
				}
			}
		}
		return null;
	}

	public static String getFormattedMemoryInfo(long bytes, String[] formatStrings) {
		int type = 0;
		double memory = (double) bytes / 1024;
		while (memory > 1024 && type < formatStrings.length) {
			++type;
			memory = memory / 1024;
		}
		String formattedUsed = new DecimalFormat("#.##").format(memory);
		return String.format(formatStrings[type], formattedUsed);
	}

	public static boolean saveFilesLocation(@NonNull OsmandApplication app, @NonNull FragmentActivity activity, int type, @NonNull File selectedFile) {
		boolean writable = FileUtils.isWritable(selectedFile);
		if (writable) {
			app.setExternalStorageDirectory(type, selectedFile.getAbsolutePath());
			reloadData(app, activity);
		} else {
			app.showToastMessage(R.string.specified_directiory_not_writeable);
		}
		return writable;
	}

	public static void checkAssetsAsync(@NonNull OsmandApplication app) {
		app.getResourceManager().checkAssetsAsync(IProgress.EMPTY_PROGRESS, true, false, null);
	}

	public static void updateDownloadIndexes(@NonNull OsmandApplication app) {
		app.getDownloadThread().runReloadIndexFilesSilent();
	}

	public static void reloadData(@NonNull OsmandApplication app, @NonNull FragmentActivity activity) {
		WeakReference<FragmentActivity> activityRef = new WeakReference<>(activity);
		app.getResourceManager().reloadIndexesAsync(IProgress.EMPTY_PROGRESS, new ReloadIndexesListener() {

			private ProgressImplementation progress;

			@Override
			public void reloadIndexesStarted() {
				FragmentActivity activity = activityRef.get();
				if (activity != null) {
					progress = ProgressImplementation.createProgressDialog(activity, app.getString(R.string.loading_data),
							app.getString(R.string.loading_data), ProgressDialog.STYLE_HORIZONTAL);
				}
			}

			@Override
			public void reloadIndexesFinished(@NonNull List<String> warnings) {
				try {
					if (progress != null && progress.getDialog().isShowing()) {
						progress.getDialog().dismiss();
					}
				} catch (Exception e) {
					//ignored
				}
			}
		});
	}
}
