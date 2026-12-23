package net.osmand.plus.settings.backend.backup;

import static net.osmand.IndexConstants.OSMAND_SETTINGS_FILE_EXT;
import static net.osmand.util.CollectionUtils.filterElementsWithCondition;
import static net.osmand.util.CollectionUtils.removeAllFromList;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.backup.BackupUtils;
import net.osmand.plus.importfiles.ImportHelper;
import net.osmand.plus.settings.backend.backup.items.FileSettingsItem;
import net.osmand.plus.settings.backend.backup.items.GlobalSettingsItem;
import net.osmand.plus.settings.backend.backup.items.SettingsItem;
import net.osmand.util.Algorithms;

import org.json.JSONException;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

class SettingsImporter {

	private final OsmandApplication app;
	private final SettingsContext settingsContext;

	SettingsImporter(@NonNull OsmandApplication app, @NonNull SettingsContext settingsContext) {
		this.app = app;
		this.settingsContext = settingsContext;
	}

	List<SettingsItem> collectItems(@NonNull File file) throws IllegalArgumentException, IOException {
		return processItems(file, null);
	}

	void importItems(@NonNull File file, @NonNull List<SettingsItem> items) throws IllegalArgumentException, IOException {
		// Always import global settings first so profiles can resolve references to shared data.
		List<SettingsItem> globals = filterElementsWithCondition(items, GlobalSettingsItem.class::isInstance);
		if (!globals.isEmpty() && globals.size() < items.size()) {
			processItems(file, globals);
			items = removeAllFromList(items, globals);
		}
		processItems(file, items);
	}

	private List<SettingsItem> getItemsFromJson(@NonNull File file) throws IOException {
		List<SettingsItem> items = new ArrayList<>();
		ZipInputStream zis = new ZipInputStream(new FileInputStream(file));
		InputStream ois = new BufferedInputStream(zis);
		try {
			ZipEntry entry;
			while ((entry = zis.getNextEntry()) != null) {
				String fileName = checkEntryName(entry.getName());
				if (fileName.equals("items.json")) {
					String itemsJson = null;
					try {
						itemsJson = ImportHelper.getNfcName(Algorithms.readFromInputStream(ois, false).toString());
					} catch (IOException e) {
						SettingsHelper.LOG.error("Error reading items.json", e);
						throw new IllegalArgumentException("No items");
					} finally {
						zis.closeEntry();
					}
					try {
						SettingsItemsFactory itemsFactory = new SettingsItemsFactory(app, itemsJson);
						List<SettingsItem> settingsItemList = itemsFactory.getItems();
						if (!settingsItemList.isEmpty()) {
							updateFilesInfo(file, settingsItemList);
							items.addAll(settingsItemList);
						}
					} catch (IllegalArgumentException | JSONException e) {
						SettingsHelper.LOG.error("Error parsing items: " + itemsJson, e);
						throw new IllegalArgumentException("No items");
					}
					break;
				}
			}
		} catch (IOException ex) {
			SettingsHelper.LOG.error("Failed to read next entry", ex);
		} finally {
			Algorithms.closeStream(ois);
			Algorithms.closeStream(zis);
		}
		return items;
	}

	private void updateFilesInfo(@NonNull File file, List<SettingsItem> settingsItemList) throws IOException {
		// A folder is written as one entry per file: sum their sizes, so that getSize() does not walk the local folder of the same name
		Map<FileSettingsItem, String> foldersPrefixes = new IdentityHashMap<>();
		for (SettingsItem settingsItem : settingsItemList) {
			if (settingsItem instanceof FileSettingsItem fileSettingsItem) {
				foldersPrefixes.put(fileSettingsItem, BackupUtils.removeLeadingSlash(fileSettingsItem.getFileName()) + File.separator);
			}
		}
		Map<FileSettingsItem, Long> foldersSizes = new IdentityHashMap<>();
		try (ZipFile zipfile = new ZipFile(file.getPath())) {
			Enumeration<? extends ZipEntry> zipEnum = zipfile.entries();
			while (zipEnum.hasMoreElements()) {
				ZipEntry zipEntry = zipEnum.nextElement();
				long size = zipEntry.getSize();
				String entryName = checkEntryName(zipEntry.getName());
				for (SettingsItem settingsItem : settingsItemList) {
					if (settingsItem instanceof FileSettingsItem
							&& zipEntry.getName().equals(settingsItem.getFileName())) {
						FileSettingsItem fileSettingsItem = (FileSettingsItem) settingsItem;
						fileSettingsItem.setSize(size);
						fileSettingsItem.setLastModifiedTime(zipEntry.getTime());
						break;
					}
					if (settingsItem instanceof FileSettingsItem fileSettingsItem
							&& entryName.startsWith(foldersPrefixes.get(fileSettingsItem))) {
						foldersSizes.merge(fileSettingsItem, size, Long::sum);
						break;
					}
				}
			}
		}
		foldersSizes.forEach(FileSettingsItem::setSize);
	}

	private List<SettingsItem> processItems(@NonNull File file, @Nullable List<SettingsItem> items) throws IllegalArgumentException, IOException {
		boolean collecting = items == null;
		if (collecting) {
			items = getItemsFromJson(file);
		}
		if (items.isEmpty()) {
			throw new IllegalArgumentException("No items");
		}
		try (ZipFile zip = new ZipFile(file)) {
			Enumeration<? extends ZipEntry> entries = zip.entries();
			while (entries.hasMoreElements()) {
				ZipEntry entry = entries.nextElement();
				String fileName = checkEntryName(entry.getName());
				SettingsItem item = null;
				for (SettingsItem settingsItem : items) {
					if (settingsItem != null && settingsItem.applyFileName(fileName)) {
						item = settingsItem;
						break;
					}
				}
				if (item != null && item.shouldReadOnCollecting() == collecting) {
					try (InputStream ois = new BufferedInputStream(zip.getInputStream(entry))) {
						SettingsItemReader<? extends SettingsItem> reader = item.getReader(settingsContext);
						if (reader != null) {
							reader.readFromStream(ois, file, fileName);
						}
						item.applyAdditionalParams(reader);
					} catch (IllegalArgumentException | IOException e) {
						item.getWarnings().add(app.getString(R.string.settings_item_read_error, item.getName()));
						SettingsHelper.LOG.error("Error reading item data: " + item.getName(), e);
					}
				}
			}
		}
		return items;
	}

	private String checkEntryName(String entryName) {
		String fileExt = OSMAND_SETTINGS_FILE_EXT + "/";
		int index = entryName.indexOf(fileExt);
		if (index != -1) {
			entryName = entryName.substring(index + fileExt.length());
		}

		return ImportHelper.getNfcName(entryName);
	}
}
