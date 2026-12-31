package net.osmand.plus.auto.screens

import androidx.car.app.CarContext
import androidx.car.app.model.Action
import androidx.car.app.model.Header
import androidx.car.app.model.InputCallback
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.ParkedOnlyOnClickListener
import androidx.car.app.model.Template
import androidx.car.app.model.signin.InputSignInMethod
import androidx.car.app.model.signin.SignInTemplate
import androidx.lifecycle.LifecycleOwner
import net.osmand.plus.R
import net.osmand.plus.backup.BackupError
import net.osmand.plus.backup.BackupHelper
import net.osmand.plus.backup.BackupListeners.OnRegisterDeviceListener
import net.osmand.plus.backup.BackupListeners.OnRegisterUserListener

/** The second step of the sign in on the car screen: the code from the email, the result is true when it is accepted. */
class SignInCodeScreen(carContext: CarContext) : BaseAndroidAutoScreen(carContext),
	OnRegisterDeviceListener, OnRegisterUserListener {

	private val backupHelper: BackupHelper = app.backupHelper
	private var loading = false

	/** The host keeps the email of the previous screen in the field unless another kind of template is shown between them. */
	private var opening = true
	private var error: String? = null

	init {
		lifecycle.addObserver(this)
		app.runInUIThread({
			opening = false
			invalidate()
		}, OPENING_TIME_MS)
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
		if (opening) {
			return MessageTemplate.Builder(app.getString(R.string.shared_string_loading))
				.setHeader(Header.Builder()
					.setTitle(app.getString(R.string.verify_email_address))
					.setStartHeaderAction(Action.BACK)
					.build())
				.setLoading(true)
				.build()
		}
		val input = InputSignInMethod.Builder(object : InputCallback {
			override fun onInputSubmitted(text: String) {
				if (text.isNotBlank()) {
					showLoading()
					backupHelper.registerDevice(text.trim())
				}
			}
		})
			.setHint(app.getString(R.string.car_verification_code))
			.setKeyboardType(InputSignInMethod.KEYBOARD_NUMBER)
		error?.let { input.setErrorMessage(it) }
		val resend = Action.Builder()
			.setTitle(app.getString(R.string.resend_verification_code))
			.setOnClickListener(ParkedOnlyOnClickListener.create {
				showLoading()
				backupHelper.registerUser(backupHelper.email, null, true)
			})
			.build()
		return SignInTemplate.Builder(input.build())
			.setTitle(app.getString(R.string.verify_email_address))
			.setHeaderAction(Action.BACK)
			.setInstructions(app.getString(R.string.verify_email_address_descr, backupHelper.email))
			.addAction(resend)
			.setLoading(loading)
			.build()
	}

	override fun onRegisterDevice(status: Int, message: String?, error: BackupError?) {
		if (status == BackupHelper.STATUS_SUCCESS) {
			setResult(true)
			finish()
		} else {
			showResult(getErrorText(message, error))
		}
	}

	override fun onRegisterUser(status: Int, message: String?, error: BackupError?) {
		showResult(if (status == BackupHelper.STATUS_SUCCESS) null else getErrorText(message, error))
	}

	private fun getErrorText(message: String?, error: BackupError?): String =
		error?.getLocalizedError(app)
			?: if (app.settings.isInternetConnectionAvailable) message.orEmpty() else app.getString(R.string.no_internet_connection)

	private fun showLoading() {
		loading = true
		error = null
		invalidate()
	}

	private fun showResult(errorText: String?) {
		loading = false
		error = errorText
		invalidate()
	}

	companion object {
		private const val OPENING_TIME_MS = 500L
	}
}
