package net.osmand.plus.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.plus.OsmandApplication
import net.osmand.plus.settings.backend.backup.items.GpxSettingsItem
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudNameFormsTest {

	private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication

	@Test
	fun itemReadFromInfoMatchesFileNameInOtherForm() {
		val item = GpxSettingsItem(app, JSONObject().put("type", "GPX").put("file", "tracks/$NFD_FOLDER/$NFD_TRACK"))

		assertTrue(item.applyFileName("tracks/$NFC_FOLDER/$NFC_TRACK"))
		assertTrue(item.applyFileName("/tracks/$NFD_FOLDER/$NFC_TRACK"))
		assertFalse(item.applyFileName("tracks/$NFC_FOLDER/Other.gpx"))
	}

	@Test
	fun itemTakesEveryNameFormOfItsFile() {
		val trackForms = listOf("$TYPE/$NFC_FOLDER/$NFC_TRACK", "$TYPE/$NFD_FOLDER/$NFD_TRACK", "$TYPE/$NFD_FOLDER/$NFC_TRACK")
		val otherTrack = "$TYPE/$NFC_FOLDER/Other.gpx"

		val (itemFiles, otherFiles) = removeItemFiles(trackForms + otherTrack, "$TYPE/$NFC_FOLDER/$NFC_TRACK")

		assertEquals(trackForms, itemFiles)
		assertEquals(listOf(otherTrack), otherFiles)
	}

	@Test
	fun itemTakesItsOwnNameFormFirst() {
		val normalizer = CloudFileNameNormalizer()
		val nfcTrack = "$TYPE/$NFC_FOLDER/$NFC_TRACK"
		val nfdTrack = "$TYPE/$NFD_FOLDER/$NFD_TRACK"
		val files = listOf(nfcTrack, nfdTrack).associateWith { it }.toMutableMap()
		val normalizedNames = normalizer.normalizeNames(files.keys)

		assertEquals(listOf(nfdTrack), normalizer.removeItemFiles(files, null, nfdTrack))
		assertEquals(listOf(nfcTrack), normalizer.removeItemFiles(files, normalizedNames, normalizer.normalize(nfdTrack)))
	}

	@Test
	fun folderItemTakesFilesOfEveryFolderForm() {
		val folderFiles = listOf("$TYPE/$NFC_FOLDER/a.gpx", "$TYPE/$NFD_FOLDER/b.gpx")
		val otherFolderFile = "$TYPE/${NFC_FOLDER}2/a.gpx"

		val (itemFiles, otherFiles) = removeItemFiles(folderFiles + otherFolderFile, "$TYPE/$NFD_FOLDER")

		assertEquals(folderFiles, itemFiles)
		assertEquals(listOf(otherFolderFile), otherFiles)
	}

	@Test
	fun removeUploadedFileInfoRemovesEverySpelling() {
		val dbHelper = BackupDbHelper(app, CloudFileNameNormalizer())
		val nfcName = "$NFC_FOLDER/$NFC_TRACK"
		val names = listOf(nfcName, "$NFD_FOLDER/$NFD_TRACK", "$NFD_FOLDER/$NFC_TRACK")
		val otherName = "$NFC_FOLDER/Other.gpx"
		(names + otherName).forEach { dbHelper.updateFileUploadTime(TYPE, it, 1) }

		dbHelper.removeUploadedFileInfo(UploadedFileInfo(TYPE, nfcName))

		names.forEach { assertNull(it, dbHelper.getUploadedFileInfo(TYPE, it)) }
		assertNotNull(dbHelper.getUploadedFileInfo(TYPE, otherName))
		dbHelper.removeUploadedFileInfo(UploadedFileInfo(TYPE, otherName))
	}

	private fun removeItemFiles(names: List<String>, itemName: String): Pair<List<String>, List<String>> {
		val normalizer = CloudFileNameNormalizer()
		val files = names.associateWith { it }.toMutableMap()
		val itemFiles = normalizer.removeItemFiles(files, normalizer.normalizeNames(names), normalizer.normalize(itemName))
		return itemFiles to files.keys.toList()
	}

	companion object {
		private const val TYPE = "GPX"
		private const val NFC_FOLDER = "0-T25989-test-Köln"
		private const val NFD_FOLDER = "0-T25989-test-Köln"
		private const val NFC_TRACK = "München.gpx"
		private const val NFD_TRACK = "München.gpx"
	}
}
