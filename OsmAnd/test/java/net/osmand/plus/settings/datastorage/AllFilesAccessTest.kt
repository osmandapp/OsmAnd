package net.osmand.plus.settings.datastorage

import android.os.Build
import android.os.Environment
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class AllFilesAccessTest {

	private val context = InstrumentationRegistry.getInstrumentation().targetContext
	private val access = AllFilesAccess(context)
	private val storage = Environment.getExternalStorageDirectory()

	@Test
	fun accessIsMissingOnlyForFoldersItOpens() {
		assumeFalse(Environment.isExternalStorageManager())
		assumeTrue("Google Play builds do not declare the access", access.isMissingFor(File(storage, "OsmAnd")))

		assertTrue(access.isMissingFor(File(storage, "Documents/OsmAnd")))
		assertTrue(access.isMissingFor(File(storage, "Android/media/other.app/files")))
		assertTrue(access.isMissingFor(File("/sdcard/OsmAnd")))
	}

	@Test
	fun ownAndClosedFoldersNeedNoAccess() {
		assertFalse(access.isMissingFor(context.noBackupFilesDir))
		assertFalse(access.isMissingFor(context.getExternalFilesDir(null)!!))
		@Suppress("DEPRECATION")
		assertFalse(access.isMissingFor(context.externalMediaDirs.first()))
		assertFalse(access.isMissingFor(context.obbDir))
		assertFalse(access.isMissingFor(File(storage, "Android/data/other.app/files")))
		assertFalse(access.isMissingFor(File("/system")))
	}
}
