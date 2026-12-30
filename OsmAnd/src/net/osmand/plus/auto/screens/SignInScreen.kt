package net.osmand.plus.auto.screens

import androidx.car.app.CarContext
import androidx.car.app.model.Action
import androidx.car.app.model.InputCallback
import androidx.car.app.model.Template
import androidx.car.app.model.signin.InputSignInMethod
import androidx.car.app.model.signin.SignInTemplate
import androidx.lifecycle.LifecycleOwner
import net.osmand.plus.R
import net.osmand.plus.backup.BackupError
import net.osmand.plus.backup.BackupHelper
import net.osmand.plus.backup.BackupListeners.OnRegisterDeviceListener
import net.osmand.plus.backup.BackupListeners.OnRegisterUserListener
import net.osmand.plus.utils.AndroidUtils

/** The first step of the sign in on the car screen: the email of the account, the server sends a code to it. */
class SignInScreen(carContext: CarContext) : BaseAndroidAutoScreen(carContext),
	OnRegisterDeviceListener, OnRegisterUserListener {

	private val backupHelper: BackupHelper = app.backupHelper
	private var loading = false
	private var error: String? = null

	init {
		lifecycle.addObserver(this)
	}

	override fun onStart(owner: LifecycleOwner) {
		backupHelper.backupListeners.addRegisterDeviceListener(this)
		backupHelper.backupListeners.addRegisterUserListener(this)
	}

	override fun onStop(owner: LifecycleOwner) {
		backupHelper.backupListeners.removeRegisterDeviceListener(this)
		backupHelper.backupListeners.removeRegisterUserListener(this)
	}

	override fun getTemplate(): Template {
		val input = InputSignInMethod.Builder(object : InputCallback {
			override fun onInputSubmitted(text: String) {
				submitEmail(text.trim())
			}
		})
			.setHint(app.getString(R.string.shared_string_email_address))
			.setKeyboardType(InputSignInMethod.KEYBOARD_EMAIL)
		app.settings.BACKUP_USER_EMAIL.get()?.takeIf { it.isNotEmpty() }?.let { input.setDefaultValue(it) }
		error?.let { input.setErrorMessage(it) }
		return SignInTemplate.Builder(input.build())
			.setTitle(app.getString(R.string.osmand_cloud))
			.setHeaderAction(Action.BACK)
			.setInstructions(app.getString(R.string.osmand_cloud_login_descr))
			.setLoading(loading)
			.build()
	}

	private fun submitEmail(email: String) {
		app.settings.BACKUP_USER_EMAIL.set(email)
		showLoading()
		if (AndroidUtils.isValidEmail(email)) {
			backupHelper.registerDevice("")
		} else {
			app.runInUIThread({ showError(app.getString(R.string.osm_live_enter_email)) }, ListPages.LOADING_TIME_MS)
		}
	}

	/** Without a code the server only tells whether the account exists. */
	override fun onRegisterDevice(status: Int, message: String?, error: BackupError?) {
		when {
			status == BackupHelper.STATUS_SUCCESS -> openAccount()
			error?.code == BackupHelper.SERVER_ERROR_CODE_TOKEN_IS_NOT_VALID_OR_EXPIRED ->
				backupHelper.registerUser(backupHelper.email, null, true)
			error?.code == BackupHelper.SERVER_ERROR_CODE_USER_IS_NOT_REGISTERED ->
				showError(app.getString(R.string.cloud_email_not_registered))
			else -> showError(getErrorText(message, error))
		}
	}

	override fun onRegisterUser(status: Int, message: String?, error: BackupError?) {
		if (status == BackupHelper.STATUS_SUCCESS) {
			loading = false
			this.error = null
			screenManager.pushForResult(SignInCodeScreen(carContext)) { signedIn ->
				if (signedIn == true) {
					openAccount()
				}
			}
		} else {
			showError(getErrorText(message, error))
		}
	}

	private fun openAccount() {
		app.autoBackupHelper.enableAutoBackup(AccountScreen.SYNC_TYPES)
		finish()
		screenManager.push(AccountScreen(carContext))
	}

	private fun getErrorText(message: String?, error: BackupError?): String =
		error?.getLocalizedError(app)
			?: if (app.settings.isInternetConnectionAvailable) message.orEmpty() else app.getString(R.string.no_internet_connection)

	private fun showLoading() {
		loading = true
		error = null
		invalidate()
	}

	private fun showError(text: String) {
		loading = false
		error = text
		invalidate()
	}
}
