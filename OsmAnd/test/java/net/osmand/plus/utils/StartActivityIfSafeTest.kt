package net.osmand.plus.utils

import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.helpers.ToastHelper.ToastDisplayHandler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Regression test for the crash `SecurityException: UID ... does not have permission to
 * content://media/picker/0/com.android.providers.media...` on the main thread (5.5.2 crash reports).
 *
 * A favourite or a track point keeps the photo picker URI of attached media. When the app no
 * longer holds the read grant for it (data restored from a backup, the app reinstalled or its data
 * cleared), Share and "Open in" ask the system to pass that grant on to the chooser, and
 * `startActivity` threw instead of starting it.
 */
@RunWith(AndroidJUnit4::class)
class StartActivityIfSafeTest {

	companion object {
		private const val PICKER_URI = "content://media/picker/0/com.android.providers.media.photopicker/media/1000000018"
	}

	private lateinit var app: OsmandApplication
	private val shownToasts = CopyOnWriteArrayList<Int>()

	@Before
	fun setup() {
		app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication
		app.toastHelper.setDisplayHandler(object : ToastDisplayHandler {
			override fun showSimpleToast(text: String, isLong: Boolean) {}
			override fun showCarToast(text: String, isLong: Boolean) {}
			override fun showSimpleToast(textId: Int, isLong: Boolean, vararg args: Any?) {
				shownToasts.add(textId)
			}
			override fun showCarToast(textId: Int, isLong: Boolean, vararg args: Any?) {}
		})
	}

	@After
	fun cleanup() {
		app.toastHelper.setDisplayHandler(null)
	}

	@Test
	fun sharingUriWithoutReadGrantDoesNotCrash() {
		val uri = Uri.parse(PICKER_URI)
		assertEquals("The app must not hold a read grant for $uri", PackageManager.PERMISSION_DENIED,
			app.checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION))
		// The intent MediaShareHelper.share() builds for one photo
		val send = Intent(Intent.ACTION_SEND)
			.setType("image/*")
			.putExtra(Intent.EXTRA_STREAM, uri)
			.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
		send.clipData = ClipData.newRawUri("photo.jpg", uri)
		val chooser = Intent.createChooser(send, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

		val started = try {
			AndroidUtils.startActivityIfSafe(app, chooser)
		} catch (e: SecurityException) {
			throw AssertionError("Starting the chooser for a URI without a read grant crashed", e)
		}
		InstrumentationRegistry.getInstrumentation().waitForIdleSync()

		assertFalse(started)
		assertEquals(listOf(R.string.shared_string_unexpected_error), shownToasts)
	}
}
