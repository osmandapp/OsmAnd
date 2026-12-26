package net.osmand.plus.settings.datastorage

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import net.osmand.plus.utils.AndroidUtils
import java.io.File

/**
 * The access Android 11+ requires for folders outside the app's own ones, such as a data folder
 * shared by several OsmAnd apps. Google Play restricts it, so only the other builds declare it.
 */
class AllFilesAccess(private val context: Context) {

	fun isMissingFor(directory: File): Boolean {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !isDeclared() || Environment.isExternalStorageManager()) {
			return false
		}
		val folder = directory.canonicalFile
		val volume = context.getSystemService(StorageManager::class.java).getStorageVolume(folder)?.directory
			?: return false
		// Android/data and Android/obb of other apps stay closed even with the access
		val appFolders = listOf("data", "obb").map { File(volume.canonicalFile, "Android/$it") }
		@Suppress("DEPRECATION")
		val ownFolders = context.externalMediaDirs.filterNotNull().map { it.canonicalFile }
		return (appFolders + ownFolders).none { folder.startsWith(it) }
	}

	fun request(activity: Activity) {
		val appSettings = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
			Uri.fromParts("package", context.packageName, null))
		if (!AndroidUtils.startActivityIfSafe(activity, appSettings)) {
			AndroidUtils.startActivityIfSafe(activity, Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
		}
	}

	private fun isDeclared(): Boolean {
		val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
		return info.requestedPermissions?.contains(Manifest.permission.MANAGE_EXTERNAL_STORAGE) == true
	}
}
