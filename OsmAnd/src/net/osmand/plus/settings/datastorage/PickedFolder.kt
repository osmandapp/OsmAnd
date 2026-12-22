package net.osmand.plus.settings.datastorage

import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import net.osmand.plus.OsmandApplication
import java.io.File

/**
 * Folder chosen in the system picker. Maps need random access through [File], so the tree uri
 * is turned into a file path. [directory] is null when the folder has no path, e.g. a cloud provider.
 */
class PickedFolder(private val app: OsmandApplication, private val treeUri: Uri) {

	val directory: File? by lazy { resolveDirectory() }

	private fun resolveDirectory(): File? {
		if (!DocumentsContract.isTreeUri(treeUri)) {
			return null
		}
		val documentId = DocumentsContract.getTreeDocumentId(treeUri)
		return when (treeUri.authority) {
			EXTERNAL_STORAGE_AUTHORITY -> {
				val volumeDir = getVolumeDirectory(documentId.substringBefore(':'))
				volumeDir?.let { appendPath(it, documentId.substringAfter(':', "")) }
			}
			DOWNLOADS_AUTHORITY -> when {
				documentId == DOWNLOADS_ROOT_ID ->
					Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
				documentId.startsWith(RAW_PATH_PREFIX) -> File(documentId.removePrefix(RAW_PATH_PREFIX))
				else -> null
			}
			else -> null
		}
	}

	private fun getVolumeDirectory(volumeId: String): File? {
		if (volumeId == PRIMARY_VOLUME_ID) {
			return Environment.getExternalStorageDirectory()
		}
		if (volumeId == HOME_VOLUME_ID) {
			return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
		}
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			val storageManager = app.getSystemService(StorageManager::class.java)
			return storageManager.storageVolumes.firstOrNull { it.uuid == volumeId }?.directory
		}
		return File("/storage", volumeId).takeIf { it.isDirectory }
	}

	private fun appendPath(dir: File, path: String) = if (path.isEmpty()) dir else File(dir, path)

	companion object {
		private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
		private const val DOWNLOADS_AUTHORITY = "com.android.providers.downloads.documents"
		private const val PRIMARY_VOLUME_ID = "primary"
		private const val HOME_VOLUME_ID = "home"
		private const val DOWNLOADS_ROOT_ID = "downloads"
		private const val RAW_PATH_PREFIX = "raw:"

		@JvmStatic
		fun getDocumentsUri(): Uri = DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY,
			"$PRIMARY_VOLUME_ID:${Environment.DIRECTORY_DOCUMENTS}")
	}
}
