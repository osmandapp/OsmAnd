package net.osmand.plus.utils;

import static android.system.OsConstants.S_IRWXG;
import static android.system.OsConstants.S_IRWXO;
import static android.system.OsConstants.S_IRWXU;
import static net.osmand.IndexConstants.*;
import static net.osmand.plus.plugins.development.OsmandDevelopmentPlugin.DOWNLOAD_BUILD_META_NAME;
import static net.osmand.plus.plugins.development.OsmandDevelopmentPlugin.DOWNLOAD_BUILD_NAME;
import static net.osmand.plus.plugins.development.OsmandDevelopmentPlugin.DOWNLOAD_BUILD_PART_NAME;
import static net.osmand.util.Algorithms.XML_FILE_SIGNATURE;

import android.system.ErrnoException;
import android.system.Os;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;

import net.osmand.PlatformUtil;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.configmap.tracks.TrackSortModesHelper;
import net.osmand.plus.dialogs.RenameFileBottomSheet;
import net.osmand.plus.resources.ResourceManager;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.shared.SharedUtil;
import net.osmand.plus.track.GpxSelectionParams;
import net.osmand.plus.track.helpers.GpxDisplayHelper;
import net.osmand.plus.track.helpers.GpxFileLoaderTask;
import net.osmand.plus.track.helpers.GpxSelectionHelper;
import net.osmand.plus.track.helpers.SelectedGpxFile;
import net.osmand.plus.track.helpers.save.SaveGpxHelper;
import net.osmand.shared.gpx.GpxDataItem;
import net.osmand.shared.gpx.GpxDbHelper;
import net.osmand.shared.gpx.GpxFile;
import net.osmand.shared.gpx.GpxParameter;
import net.osmand.shared.gpx.TrackItem;
import net.osmand.shared.gpx.data.TrackFolder;
import net.osmand.shared.io.KFile;
import net.osmand.shared.palette.domain.PaletteItem;
import net.osmand.shared.routing.ColoringType;
import net.osmand.util.Algorithms;
import net.osmand.util.CollectionUtils;

import org.apache.commons.logging.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public class FileUtils {

	private static final Log LOG = PlatformUtil.getLog(FileUtils.class);

	public static final int APPROXIMATE_FILE_SIZE_BYTES = 5 * 1024 * 1024;
	private static final long STALE_BUILD_PART_MS = 3 * 24 * 60 * 60 * 1000L;

	public static final String ILLEGAL_FILE_NAME_CHARS = "/ \\ : * ? \" < > |";
	public static final String ILLEGAL_PATH_NAME_CHARS = "\\ : * ? \" < > |";
	public static final Pattern ILLEGAL_FILE_NAME_CHARACTERS = Pattern.compile("[" + Pattern.quote(ILLEGAL_FILE_NAME_CHARS.replace(" ", "")) + "]");
	public static final Pattern ILLEGAL_PATH_NAME_CHARACTERS = Pattern.compile("[" + Pattern.quote(ILLEGAL_PATH_NAME_CHARS.replace(" ", "")) + "]");

	public static void renameFile(@NonNull FragmentActivity activity, @NonNull File file,
			@Nullable Fragment target, boolean usedOnMap) {
		if (file.exists()) {
			FragmentManager fragmentManager = activity.getSupportFragmentManager();
			RenameFileBottomSheet.showInstance(fragmentManager, target, file, usedOnMap);
		}
	}

	@Nullable
	public static File renameSQLiteFile(@NonNull OsmandApplication app, @NonNull File source,
			@NonNull String newName, @Nullable RenameCallback callback) {
		File dest = checkRenamePossibility(app, source, newName, false);
		if (dest == null) {
			return null;
		}
		File destDir = dest.getParentFile();
		if (!destDir.exists()) {
			destDir.mkdirs();
		}
		if (source.renameTo(dest)) {
			String[] suffixes = {"-journal", "-wal", "-shm"};
			for (String s : suffixes) {
				File file = new File(app.getDatabasePath(source + s).toString());
				if (file.exists()) {
					file.renameTo(app.getDatabasePath(dest + s));
				}
			}
			if (callback != null) {
				callback.fileRenamed(source, dest);
			}
			return dest;
		} else {
			app.showToastMessage(R.string.file_can_not_be_renamed);
		}
		return null;
	}

	@Nullable
	public static File renameGpxFile(@NonNull OsmandApplication app, @NonNull File source,
			@NonNull String newName, boolean dirAllowed, @Nullable RenameCallback callback) {
		File dest = checkRenamePossibility(app, source, newName, dirAllowed);
		if (dest == null) {
			return null;
		}
		File res = renameGpxFile(app, source, dest);
		if (res != null) {
			if (callback != null) {
				callback.fileRenamed(source, res);
			}
		} else {
			app.showToastMessage(R.string.file_can_not_be_renamed);
		}
		return res;
	}

	@Nullable
	public static File renameFile(@NonNull OsmandApplication app, @NonNull File source,
			@NonNull String newName, boolean dirAllowed, RenameCallback callback) {
		File dest = checkRenamePossibility(app, source, newName, dirAllowed);
		if (dest == null) {
			return null;
		}
		File destDir = dest.getParentFile();
		if (!destDir.exists()) {
			destDir.mkdirs();
		}
		File res = source.renameTo(dest) ? dest : null;
		if (res != null) {
			if (callback != null) {
				callback.fileRenamed(source, res);
			}
		} else {
			app.showToastMessage(R.string.file_can_not_be_renamed);
		}
		return res;
	}

	@Nullable
	public static File renameGpxFile(@NonNull OsmandApplication app, @NonNull File src,
			@NonNull File dest) {
		File destDir = dest.getParentFile();
		if (!destDir.exists()) {
			destDir.mkdirs();
		}
		if (src.renameTo(dest)) {
			updateRenamedGpx(app, src, dest);
			return dest;
		}
		return null;
	}

	public static void updateRenamedGpx(@NonNull OsmandApplication app, @NonNull File src, @NonNull File dest) {
		GpxFile gpxFile = null;
		app.getGpxDbHelper().rename(SharedUtil.kFile(src), SharedUtil.kFile(dest));
		app.getMapButtonsHelper().onRenameGpxFile(src.getAbsolutePath(), dest.getAbsolutePath());

		GpxSelectionHelper gpxSelectionHelper = app.getSelectedGpxHelper();
		gpxSelectionHelper.renamePendingSelection(src.getAbsolutePath(), dest.getAbsolutePath());
		SelectedGpxFile selectedGpxFile = gpxSelectionHelper.getSelectedFileByPath(src.getAbsolutePath());
		if (selectedGpxFile != null) {
			gpxFile = selectedGpxFile.getGpxFile();
			gpxFile.setPath(dest.getAbsolutePath());
			app.getOsmandMap().getMapLayers().getGpxLayer().fileRenamed(src, dest);

			gpxSelectionHelper.updateSelectedGpxFile(selectedGpxFile);
			GpxDisplayHelper gpxDisplayHelper = app.getGpxDisplayHelper();
			gpxDisplayHelper.updateDisplayGroupsNames(selectedGpxFile);
		}
		updateGpxMetadata(gpxFile, dest);
	}

	private static void updateGpxMetadata(@Nullable GpxFile gpxFile, @NonNull File dest) {
		String name = Algorithms.getFileNameWithoutExtension(dest.getName());
		if (gpxFile != null) {
			updateGpxMetadata(gpxFile, name);
		} else {
			GpxFileLoaderTask.loadGpxFile(dest, null, gpx -> {
				updateGpxMetadata(gpx, name);
				return true;
			});
		}
	}

	private static void updateGpxMetadata(@NonNull GpxFile gpxFile, @NonNull String name) {
		if (gpxFile.isOsmAndOrigin()) {
			if (!Algorithms.stringsEqual(name, gpxFile.getMetadata().getName())) {
				gpxFile.updateTrackName(name);
				SaveGpxHelper.saveGpx(gpxFile);
			}
		}
	}

	public static void updateMovedTrackFolder(@NonNull OsmandApplication app,
			@NonNull TrackFolder trackFolder,
			@NonNull File srcDir, @NonNull File destDir) {
		List<File> files = new ArrayList<>();
		for (TrackItem trackItem : trackFolder.getFlattenedTrackItems()) {
			KFile file = trackItem.getFile();
			if (file != null) {
				files.add(SharedUtil.jFile(file));
			}
		}
		updateMovedGpxFiles(app, files, srcDir, destDir);

		TrackSortModesHelper sortModesHelper = app.getTrackSortModesHelper();
		sortModesHelper.onTrackFolderIdChanged(trackFolder, srcDir, destDir);
	}

	public static void updateAfterDeleteTrackFolder(@NonNull OsmandApplication app,
			@NonNull TrackFolder trackFolder) {
		TrackSortModesHelper sortModesHelper = app.getTrackSortModesHelper();
		sortModesHelper.onTrackFolderDeleted(trackFolder);
	}

	private static void updateMovedGpxFiles(@NonNull OsmandApplication app,
			@NonNull List<File> files,
			@NonNull File srcDir, @NonNull File destDir) {
		for (File srcFile : files) {
			String path = srcFile.getAbsolutePath();
			String newPath = path.replace(srcDir.getAbsolutePath(), destDir.getAbsolutePath());

			File destFile = new File(newPath);
			if (destFile.exists()) {
				updateRenamedGpx(app, srcFile, destFile);
			}
		}
	}

	public static boolean removeGpxFile(@NonNull OsmandApplication app, @NonNull File file) {
		GpxSelectionHelper helper = app.getSelectedGpxHelper();
		helper.cancelPendingSelection(file.getAbsolutePath());
		if (file.exists()) {
			SelectedGpxFile selected = helper.getSelectedFileByPath(file.getAbsolutePath());
			file.delete();
			if (selected != null) {
				GpxSelectionParams params = GpxSelectionParams.newInstance()
						.hideFromMap().syncGroup().saveSelection();
				helper.selectGpxFile(selected.getGpxFile(), params);
			}
			app.getGpxDbHelper().remove(SharedUtil.kFile(file));
			app.getSmartFolderHelper().onGpxFileDeleted(SharedUtil.kFile(file));
			return true;
		}
		return false;
	}

	public static File checkRenamePossibility(@NonNull OsmandApplication app, @NonNull File source,
			@NonNull String newName, boolean dirAllowed) {
		if (Algorithms.isEmpty(newName)) {
			app.showToastMessage(R.string.empty_filename);
			return null;
		}
		Pattern illegalCharactersPattern = dirAllowed ? ILLEGAL_PATH_NAME_CHARACTERS : ILLEGAL_FILE_NAME_CHARACTERS;
		if (illegalCharactersPattern.matcher(newName).find()) {
			app.showToastMessage(R.string.file_name_containes_illegal_char, dirAllowed ? ILLEGAL_PATH_NAME_CHARS : ILLEGAL_FILE_NAME_CHARS);
			return null;
		}
		File dest = new File(source.getParentFile(), newName);
		if (dest.exists()) {
			app.showToastMessage(R.string.file_with_name_already_exists);
			return null;
		}
		return dest;
	}

	public static void updateRenamedPaletteDependencies(@NonNull OsmandApplication app,
	                                                    @NonNull PaletteItem.Gradient oldItem,
	                                                    @NonNull PaletteItem.Gradient newItem) {
		GpxDbHelper gpxDbHelper = app.getGpxDbHelper();
		List<GpxDataItem> items = gpxDbHelper.getItems();

		String oldColoringType = oldItem.getPaletteCategory().getId();
		String newColoringType = newItem.getPaletteCategory().getId();

		String oldPaletteId = oldItem.getId();
		String newPaletteId = newItem.getId();

		// Update related GPX tracks
		for (GpxDataItem item : items) {
			String itemColoringType = item.getParameter(GpxParameter.COLORING_TYPE);
			String itemPaletteId = item.getParameter(GpxParameter.COLOR_PALETTE);

			if (Algorithms.stringsEqual(oldColoringType, itemColoringType)
					&& Algorithms.stringsEqual(oldPaletteId, itemPaletteId)) {

				if (!Algorithms.stringsEqual(newColoringType, itemColoringType)) {
					gpxDbHelper.updateDataItemParameter(item, GpxParameter.COLORING_TYPE, newColoringType);
				}

				gpxDbHelper.updateDataItemParameter(item, GpxParameter.COLOR_PALETTE, newPaletteId);
			}
		}

		// Update related preferences
		OsmandSettings settings = app.getSettings();

		// Convert String Category ID to Enum ColoringType
		ColoringType oldType = ColoringType.Companion.valueOfId(oldColoringType);
		ColoringType newType = ColoringType.Companion.valueOfId(newColoringType);

		if (oldType == null || newType == null) {
			return;
		}

		// Update Current Track Settings
		if (settings.CURRENT_TRACK_COLORING_TYPE.get() == oldType &&
				Algorithms.stringsEqual(settings.CURRENT_GRADIENT_PALETTE.get(), oldPaletteId)) {

			settings.CURRENT_TRACK_COLORING_TYPE.set(newType);
			settings.CURRENT_GRADIENT_PALETTE.set(newPaletteId);
		}

		// Update Route Line Settings (Profile Dependent)
		for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
			ColoringType itemType = settings.ROUTE_COLORING_TYPE.getModeValue(mode);
			String itemPaletteId = settings.ROUTE_GRADIENT_PALETTE.getModeValue(mode);

			if (itemType == oldType && Algorithms.stringsEqual(itemPaletteId, oldPaletteId)) {
				settings.ROUTE_COLORING_TYPE.setModeValue(mode, newType);
				settings.ROUTE_GRADIENT_PALETTE.setModeValue(mode, newPaletteId);
			}
		}
	}

	public static boolean isValidFileName(@Nullable String name) {
		return name != null && !ILLEGAL_FILE_NAME_CHARACTERS.matcher(name).find();
	}

	public static boolean isNonEmptyFile(@Nullable File file) {
		return file != null && file.exists() && file.length() > 0;
	}

	public static boolean isValidDirName(@NonNull String name) {
		return !ILLEGAL_PATH_NAME_CHARACTERS.matcher(name).find();
	}

	public static String createUniqueFileName(@NonNull OsmandApplication app, String name,
			String dirName, String extension) {
		String uniqueFileName = name;
		File dir = app.getAppPath(dirName);
		File fout = new File(dir, name + extension);
		int ind = 0;
		while (fout.exists()) {
			uniqueFileName = name + "_" + (++ind);
			fout = new File(dir, uniqueFileName + extension);
		}
		return uniqueFileName;
	}

	public static File backupFile(@NonNull OsmandApplication app, @NonNull File src) {
		if (!src.exists()) {
			return null;
		}
		File tempDir = getTempDir(app);
		File dest = new File(tempDir, src.getName());
		try {
			Algorithms.fileCopy(src, dest);
		} catch (IOException e) {
			return null;
		}
		return dest;
	}

	@NonNull
	public static File getTempDir(@NonNull OsmandApplication app) {
		return getExistingDir(app, TEMP_DIR);
	}

	@NonNull
	public static File getExistingDir(@NonNull OsmandApplication app, @NonNull String path) {
		File tempDir = app.getAppPath(path);
		if (!tempDir.exists()) {
			tempDir.mkdirs();
		}
		return tempDir;
	}

	public static boolean isWritable(@NonNull File dirToTest) {
		return isWritable(dirToTest, false);
	}

	public static boolean isWritable(@NonNull File dirToTest, boolean testWrite) {
		return getWriteError(dirToTest, testWrite) == null;
	}

	/**
	 * @return null when the directory is writable, otherwise the reason why it is not
	 */
	@Nullable
	public static String getWriteError(@NonNull File dirToTest, boolean testWrite) {
		InputStream in = null;
		OutputStream out = null;
		String error = null;
		try {
			dirToTest.mkdirs();
			if (!dirToTest.isDirectory()) {
				// File.mkdirs() does not tell why it failed, Os.mkdir() throws the reason, e.g. EACCES
				Os.mkdir(getFirstMissingDir(dirToTest).getAbsolutePath(), S_IRWXU | S_IRWXG | S_IRWXO);
			}
			File writeTestFile = File.createTempFile("osmand_", ".tmp", dirToTest);
			boolean isWriteable = writeTestFile.exists();

			if (isWriteable && testWrite) {
				out = new FileOutputStream(writeTestFile);
				Algorithms.writeInt(out, Integer.reverseBytes(XML_FILE_SIGNATURE));

				in = new FileInputStream(writeTestFile);
				int fileSignature = Algorithms.readInt(in);
				isWriteable = XML_FILE_SIGNATURE == fileSignature;
			}
			writeTestFile.delete();
			if (!isWriteable) {
				error = "test file could not be written";
			}
		} catch (IOException | ErrnoException e) {
			error = Algorithms.isEmpty(e.getMessage()) ? e.toString() : e.getMessage();
		} finally {
			Algorithms.closeStream(in);
			Algorithms.closeStream(out);
		}
		if (error != null) {
			LOG.warn("Directory is not writable: " + dirToTest + " (" + error + ")");
		}
		return error;
	}

	@NonNull
	private static File getFirstMissingDir(@NonNull File dir) {
		File missingDir = dir.getAbsoluteFile();
		while (missingDir.getParentFile() != null && !missingDir.getParentFile().exists()) {
			missingDir = missingDir.getParentFile();
		}
		return missingDir;
	}

	public static boolean isTempFile(@NonNull OsmandApplication app, @Nullable String path) {
		return path != null && path.startsWith(getTempDir(app).getAbsolutePath());
	}

	@NonNull
	public static List<File> collectFiles(@NonNull File dir, boolean includeDirs) {
		List<File> list = new ArrayList<>();
		if (dir.isDirectory()) {
			File[] files = dir.listFiles();
			if (files != null) {
				for (File file : files) {
					collectFiles(file, list, includeDirs);
				}
			}
		} else {
			list.add(dir);
		}
		return list;
	}

	public static void collectFiles(@NonNull File file, @NonNull List<File> list,
			boolean includeDirs) {
		if (file.isDirectory()) {
			if (includeDirs) {
				list.add(file);
			}
			File[] files = file.listFiles();
			if (files != null) {
				for (File subfolderFile : files) {
					collectFiles(subfolderFile, list, includeDirs);
				}
			}
		} else {
			list.add(file);
		}
	}

	public static List<File> collectFiles(@NonNull File dir, @NonNull String ext, @NonNull List<File> list) {
		if (dir.exists() && dir.canRead()) {
			File[] files = dir.listFiles();
			if (Algorithms.isEmpty(files)) {
				return list;
			}
			for (File file : files) {
				if (file.getName().endsWith(ext)) {
					list.add(file);
				}
			}
		}
		return list;
	}

	@NonNull
	public static File getFileWithDownloadExtension(@NonNull File original) {
		File folder = original.getParentFile();
		String fileName = original.getName() + DOWNLOAD_EXT;
		return new File(folder, fileName);
	}

	public static void removeFilesWithExtensions(@NonNull File dir, boolean withSubdirs,
			@NonNull String... extensions) {
		File[] files = dir.listFiles(pathname -> pathname.isDirectory()
				? withSubdirs : CollectionUtils.endsWithAny(pathname.getName(), extensions));
		if (files == null) {
			return;
		}
		for (File file : files) {
			if (file.isDirectory()) {
				if (withSubdirs) {
					removeFilesWithExtensions(file, true, extensions);
				}
			} else {
				file.delete();
			}
		}
	}

	public static boolean replaceTargetFile(@NonNull File sourceFile, @NonNull File targetFile) {
		return replaceTargetFile(null, sourceFile, targetFile);
	}

	public static boolean replaceTargetFile(@Nullable ResourceManager manager,
			@NonNull File sourceFile, @NonNull File targetFile) {
		boolean removed = Algorithms.removeAllFiles(targetFile);
		if (manager != null && removed) {
			manager.closeFile(targetFile.getName());
		}
		return sourceFile.renameTo(targetFile);
	}

	/**
	 * A partially downloaded build is kept to be resumed, also after a restart - but not forever:
	 * nightly builds are replaced every day, so an old part cannot be resumed anyway.
	 */
	private static void removeStaleBuildPart(@NonNull OsmandApplication app) {
		File part = app.getAppPath(DOWNLOAD_BUILD_PART_NAME);
		if (part.exists() && System.currentTimeMillis() - part.lastModified() > STALE_BUILD_PART_MS) {
			Algorithms.removeAllFiles(part);
			Algorithms.removeAllFiles(app.getAppPath(DOWNLOAD_BUILD_META_NAME));
		}
	}

	public static void removeUnnecessaryFiles(@NonNull OsmandApplication app) {
		Algorithms.removeAllFiles(app.getAppPath(TEMP_DIR));
		Algorithms.removeAllFiles(app.getAppPath(DOWNLOAD_BUILD_NAME));
		removeStaleBuildPart(app);
	}

	/**
	 * Lists every map folder, so it runs on the app init thread: before the indexes are read and before the
	 * download list, which waits for the init, lets a new download start.
	 */
	public static void removeUnfinishedDownloads(@NonNull OsmandApplication app) {
		FileUtils.removeFilesWithExtensions(app.getAppPath(MAPS_PATH), false, DOWNLOAD_EXT);
		FileUtils.removeFilesWithExtensions(app.getAppPath(ROADS_INDEX_DIR), false, DOWNLOAD_EXT);
		FileUtils.removeFilesWithExtensions(app.getAppPath(LIVE_INDEX_DIR), false, DOWNLOAD_EXT);
		FileUtils.removeFilesWithExtensions(app.getAppPath(SRTM_INDEX_DIR), false, DOWNLOAD_EXT);
		FileUtils.removeFilesWithExtensions(app.getAppPath(NAUTICAL_INDEX_DIR), false, DOWNLOAD_EXT);
		FileUtils.removeFilesWithExtensions(app.getAppPath(WIKI_INDEX_DIR), false, DOWNLOAD_EXT);
		FileUtils.removeFilesWithExtensions(app.getAppPath(WIKIVOYAGE_INDEX_DIR), false, DOWNLOAD_EXT);
		FileUtils.removeFilesWithExtensions(app.getAppPath(GEOTIFF_DIR), false, DOWNLOAD_EXT);
	}

	public static boolean move(@NonNull File from, @NonNull File to) {
		File parent = to.getParentFile();
		if (parent != null && !parent.exists()) {
			parent.mkdirs();
		}
		return from.renameTo(to);
	}

	@NonNull
	public static File getBackupFileForCustomAppMode(@NonNull OsmandApplication app,
			@NonNull String appModeKey) {
		String fileName = appModeKey + OSMAND_SETTINGS_FILE_EXT;
		File backupDir = FileUtils.getExistingDir(app, BACKUP_INDEX_DIR);
		return new File(backupDir, fileName);
	}

	@NonNull
	public static String getRelativeAppPath(@NonNull OsmandApplication app, @NonNull String path) {
		return path.replace(app.getAppPath().getPath(), "");
	}

	public static boolean isProbablyDir(@NonNull File file) {
		return file.exists() ? file.isDirectory() : file.getPath().endsWith("/") || !file.getName().contains(".");
	}

	public static boolean isProbablyDir(@NonNull String path) {
		return isProbablyDir(new File(path));
	}

	public interface RenameCallback {
		void fileRenamed(@NonNull File src, @NonNull File dest);
	}
}
