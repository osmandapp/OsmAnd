package net.osmand.plus.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.plus.OsmandApplication
import net.osmand.plus.settings.backend.backup.items.GpxSettingsItem
import org.json.JSONObject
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

	companion object {
		private const val TYPE = "GPX"
		private const val NFC_FOLDER = "0-T25989-test-Köln"
		private const val NFD_FOLDER = "0-T25989-test-Köln"
		private const val NFC_TRACK = "München.gpx"
		private const val NFD_TRACK = "München.gpx"
	}
}
