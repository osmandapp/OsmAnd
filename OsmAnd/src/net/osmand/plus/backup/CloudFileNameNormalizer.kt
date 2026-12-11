package net.osmand.plus.backup

import net.osmand.shared.util.KUnicode
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class CloudFileNameNormalizer {

	// NFC is the form the server stores, iOS and macOS write names in NFD
	fun normalize(name: String): String = KUnicode.normalizeNFC(name)

	fun getNameForms(name: String): List<String> = listOf(normalize(name), KUnicode.normalizeNFD(name)).distinct()

	fun isSameName(name: String?, other: String?): Boolean =
		name != null && other != null && normalize(name) == normalize(other)

	fun getNormalizedPath(remoteFile: RemoteFile): String = normalize(remoteFile.typeNamePath)

	fun getNormalizedPath(localFile: LocalFile): String = normalize(localFile.typeFileName)

	fun normalizeNames(names: Collection<String>): Map<String, String> = names.associateWith { normalize(it) }

	fun <T> getByName(values: Map<String, T>, name: String): T? {
		values[name]?.let { return it }
		val normalizedName = normalize(name)
		return values.entries.firstOrNull { normalize(it.key) == normalizedName }?.value
	}

	// the item file and the files in its folder: by the exact name, or with normalizedNames in every name form
	fun <T> removeItemFiles(values: MutableMap<String, T>, normalizedNames: Map<String, String>?,
	                        itemName: String): List<T> {
		val result = ArrayList<T>()
		val iterator = values.entries.iterator()
		while (iterator.hasNext()) {
			val entry = iterator.next()
			val name = normalizedNames?.getValue(entry.key) ?: entry.key
			if (name == itemName || name.startsWith("$itemName/")) {
				result.add(entry.value)
				iterator.remove()
			}
		}
		return result
	}

	fun normalizeRemoteFiles(files: Collection<RemoteFile>): Map<String, RemoteFile> {
		val result = HashMap<String, RemoteFile>(files.size)
		for (file in files) {
			val key = getNormalizedPath(file)
			if (isPreferred(file, result[key])) {
				result[key] = file
			}
		}
		return result
	}

	fun normalizeLocalFiles(files: Collection<LocalFile>): Map<String, LocalFile> {
		val result = HashMap<String, LocalFile>(files.size)
		for (file in files) {
			val key = getNormalizedPath(file)
			if (isPreferred(file, result[key])) {
				result[key] = file
			}
		}
		return result
	}

	fun isPreferred(file: RemoteFile, other: RemoteFile?): Boolean {
		if (other == null) {
			return true
		}
		if (file.isDeleted != other.isDeleted) {
			return other.isDeleted
		}
		return file.updatetimems > other.updatetimems
	}

	fun isPreferred(file: LocalFile, other: LocalFile?): Boolean =
		other == null || file.localModifiedTime > other.localModifiedTime

	fun isPreferred(info: UploadedFileInfo, other: UploadedFileInfo?): Boolean =
		other == null || info.uploadTime > other.uploadTime

	private fun isPreferred(file: File, other: File?): Boolean =
		other == null || file.lastModified() > other.lastModified()

	fun createExistingLocalNames(): ExistingLocalNames = ExistingLocalNames()

	// names already on disk, so a download goes into the existing file or folder instead of a second one
	inner class ExistingLocalNames {

		private val dirNames = ConcurrentHashMap<File, MutableMap<String, String>>()

		fun fileToWrite(file: File): File {
			val parent = file.parentFile
			if (parent == null || KUnicode.isAscii(file.path)) {
				return file
			}
			val dir = fileToWrite(parent)
			val name = file.name
			if (KUnicode.isAscii(name)) {
				return File(dir, name)
			}
			val names = dirNames.computeIfAbsent(dir) { readNames(it) }
			val existingName = names.putIfAbsent(normalize(name), name)
			return File(dir, existingName ?: name)
		}

		private fun readNames(dir: File): MutableMap<String, String> {
			val result = ConcurrentHashMap<String, String>()
			dir.list()?.forEach { name ->
				val normalizedName = normalize(name)
				val existing = result[normalizedName]
				if (isPreferred(File(dir, name), existing?.let { File(dir, it) })) {
					result[normalizedName] = name
				}
			}
			return result
		}
	}
}
