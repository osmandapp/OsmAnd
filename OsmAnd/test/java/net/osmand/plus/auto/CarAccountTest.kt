package net.osmand.plus.auto

import android.annotation.SuppressLint
import androidx.car.app.HandshakeInfo
import androidx.car.app.OnDoneCallback
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.signin.InputSignInMethod
import androidx.car.app.model.signin.SignInTemplate
import androidx.car.app.testing.TestCarContext
import androidx.car.app.versioning.CarAppApiLevels
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.auto.screens.AccountScreen
import net.osmand.plus.auto.screens.ConfirmScreen
import net.osmand.plus.auto.screens.ListPages
import net.osmand.plus.auto.screens.SignInCodeScreen
import net.osmand.plus.auto.screens.SignInScreen
import net.osmand.plus.backup.BackupError
import net.osmand.plus.backup.BackupHelper
import net.osmand.plus.inapp.InAppPurchaseUtils
import net.osmand.plus.settings.backend.backup.exporttype.ExportType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The answers of the server are given by the test, no request is sent. */
@RunWith(AndroidJUnit4::class)
@SuppressLint("RestrictedApi")
class CarAccountTest {

	private lateinit var app: OsmandApplication
	private lateinit var carContext: TestCarContext
	private lateinit var backupHelper: BackupHelper
	private var emailBackup: String? = null
	private var started = false

	@Before
	fun setup() {
		app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication
		CarTestUtils.waitForAppInitialization(app)
		backupHelper = app.backupHelper
		assumeFalse("The device is signed in to a real account", backupHelper.isRegistered)
		assumeFalse(InAppPurchaseUtils.isAutoBackupAvailable(app))
		started = true
		emailBackup = app.settings.BACKUP_USER_EMAIL.get()
		app.settings.BACKUP_USER_EMAIL.set(EMAIL)
		carContext = CarTestUtils.onMain {
			TestCarContext.createCarContext(app).apply {
				updateHandshakeInfo(HandshakeInfo(CarTestUtils.TEST_HOST_PACKAGE, CarAppApiLevels.LEVEL_5))
				lifecycleOwner.mRegistry.currentState = Lifecycle.State.RESUMED
			}
		}
	}

	@After
	fun tearDown() {
		if (started) {
			CarTestUtils.onMain { carContext.lifecycleOwner.mRegistry.currentState = Lifecycle.State.DESTROYED }
			app.settings.BACKUP_USER_EMAIL.set(emailBackup)
			app.settings.BACKUP_DEVICE_ID.resetToDefault()
			app.settings.BACKUP_ACCESS_TOKEN.resetToDefault()
			AccountScreen.SYNC_TYPES.forEach { backupHelper.getBackupTypePref(it, true).resetToDefault() }
		}
	}

	@Test
	fun invalidEmailShowsError() {
		val screen = push { SignInScreen(carContext) }
		assertEquals(EMAIL, input(screen).defaultValue.toString())
		val callback = input(screen).inputCallbackDelegate
		CarTestUtils.onMain { callback.sendInputSubmitted("not an email", object : OnDoneCallback {}) }
		Thread.sleep(ListPages.LOADING_TIME_MS * 4)
		assertFalse(signIn(screen).isLoading)
		assertEquals(app.getString(R.string.osm_live_enter_email), input(screen).errorMessage.toString())
	}

	@Test
	fun unknownEmailShowsError() {
		val screen = push { SignInScreen(carContext) }
		val error = serverError(BackupHelper.SERVER_ERROR_CODE_USER_IS_NOT_REGISTERED)
		CarTestUtils.onMain { screen.onRegisterDevice(BackupHelper.STATUS_SERVER_ERROR, null, error) }
		assertEquals(app.getString(R.string.cloud_email_not_registered), input(screen).errorMessage.toString())
		assertTrue(top() === screen)
	}

	@Test
	fun codeSignsInAndTurnsSyncOn() {
		val screen = push { SignInScreen(carContext) }
		CarTestUtils.onMain { screen.onRegisterUser(BackupHelper.STATUS_SUCCESS, null, null) }
		val codeScreen = top() as SignInCodeScreen
		assertTrue(CarTestUtils.onMain { codeScreen.onGetTemplate() } is MessageTemplate)
		Thread.sleep(1000)
		assertTrue(signIn(codeScreen).instructions.toString().contains(EMAIL))
		assertNull(input(codeScreen).errorMessage)

		val error = serverError(BackupHelper.SERVER_ERROR_CODE_TOKEN_IS_NOT_VALID_OR_EXPIRED)
		CarTestUtils.onMain { codeScreen.onRegisterDevice(BackupHelper.STATUS_SERVER_ERROR, null, error) }
		assertEquals(app.getString(R.string.backup_error_token_is_not_valid_or_expired), input(codeScreen).errorMessage.toString())

		AccountScreen.SYNC_TYPES.forEach { assertFalse(backupHelper.getBackupTypePref(it, true).get()) }
		CarTestUtils.onMain { codeScreen.onRegisterDevice(BackupHelper.STATUS_SUCCESS, null, null) }
		assertTrue(top() is AccountScreen)
		AccountScreen.SYNC_TYPES.forEach { assertTrue(it.name, backupHelper.getBackupTypePref(it, true).get()) }
	}

	@Test
	fun freeAccountSyncsFavoritesAndLogsOut() {
		app.settings.BACKUP_DEVICE_ID.set("test")
		app.settings.BACKUP_ACCESS_TOKEN.set("test")
		backupHelper.getBackupTypePref(ExportType.FAVORITES, true).set(true)
		val screen = CarTestUtils.onMain { AccountScreen(carContext) }
		val rows = rows(screen)
		assertTrue("${rows.size} rows", rows.size <= 6)
		assertEquals(EMAIL, rows.first().title.toString())
		assertTrue(rows.row(ExportType.FAVORITES.getTitle(app)).toggle!!.isChecked)
		assertFalse(rows.row(ExportType.ACTIVE_MARKERS.getTitle(app)).toggle!!.isChecked)
		val tracks = rows.row(ExportType.TRACKS.getTitle(app))
		assertNull(tracks.toggle)
		assertEquals(app.getString(R.string.option_available_only_in_osmand_pro), tracks.texts.first().toString())

		CarTestUtils.onMain {
			rows.row(app.getString(R.string.shared_string_logout)).onClickDelegate!!.sendClick(object : OnDoneCallback {})
		}
		val confirm = top() as ConfirmScreen
		val pane = CarTestUtils.onMain { confirm.onGetTemplate() } as PaneTemplate
		assertTrue(backupHelper.isRegistered)
		CarTestUtils.onMain { pane.pane.actions.first().onClickDelegate!!.sendClick(object : OnDoneCallback {}) }
		assertFalse(backupHelper.isRegistered)
	}

	private fun serverError(code: Int) = BackupError("{\"error\":{\"errorCode\":$code,\"message\":\"test\"}}")

	private fun <T : Screen> push(create: () -> T): T = CarTestUtils.onMain {
		create().also { carContext.getCarService(ScreenManager::class.java).push(it) }
	}

	private fun top(): Screen = CarTestUtils.onMain { carContext.getCarService(ScreenManager::class.java).top }

	private fun signIn(screen: Screen) = CarTestUtils.onMain { screen.onGetTemplate() } as SignInTemplate

	private fun input(screen: Screen) = signIn(screen).signInMethod as InputSignInMethod

	private fun rows(screen: Screen): List<Row> {
		val template = CarTestUtils.onMain { screen.onGetTemplate() } as ListTemplate
		assertNotNull(template.sectionedLists)
		return template.sectionedLists.flatMap { it.itemList.items }.map { it as Row }
	}

	private fun List<Row>.row(title: String) = first { it.title.toString() == title }

	companion object {
		private const val EMAIL = "driver@example.com"
	}
}
