package net.osmand.plus.backup

import android.os.Build
import android.util.Base64
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CreateRestoreCredentialRequest
import androidx.credentials.CreateRestoreCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetRestoreCredentialOption
import androidx.credentials.RestoreCredential
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialProviderConfigurationException
import androidx.credentials.exceptions.CreateCredentialUnsupportedException
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.restorecredential.E2eeUnavailableException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.backup.BackupHelper.SERVER_ERROR_CODE_PROVIDED_TOKEN_IS_NOT_VALID
import net.osmand.plus.backup.BackupHelper.SERVER_URL
import net.osmand.plus.utils.AndroidNetworkUtils
import net.osmand.util.Algorithms
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/** Zero-tap OsmAnd Cloud sign-in on a new phone: https://developer.android.com/identity/sign-in/restore-credentials-implementation */
class CloudRestoreKey(
	private val app: OsmandApplication,
	private val backupHelper: BackupHelper
) {

	companion object {
		private val LOG = PlatformUtil.getLog(CloudRestoreKey::class.java)

		private const val REGISTER_URL = "$SERVER_URL/userdata/restore-key/register"
		private const val LOGIN_URL = "$SERVER_URL/userdata/restore-key/login"
		private const val LOGOUT_URL = "$SERVER_URL/userdata/restore-key/logout"

		private const val RP_ID = "osmand.net"
		private const val RP_NAME = "OsmAnd"
		private const val COSE_ALG_ES256 = -7
		private const val BASE64_URL = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
		private const val CHALLENGE_TIME_BYTES = 8
		private const val CHALLENGE_RANDOM_BYTES = 16
		// Android stops onRestoreFinished after 30 s
		private const val RESTORE_SIGN_IN_TIMEOUT_MS = 15_000L

		// not in backup, or a restored flag stops the new phone from making its own key: https://developer.android.com/identity/sign-in/restore-credentials-implementation#create-restore-key
		private const val KEY_CREATED_MARKER = "cloud_restore_key_created"
		private const val RESTORE_CHECKED_MARKER = "cloud_restore_key_checked"
		private const val LOGOUT_PENDING_PREFIX = "cloud_restore_key_logout_"
		private const val KEY_FINAL = ""
		private const val KEY_DEVICE_TO_DEVICE_ONLY = "device_to_device_only"
		private const val KEY_NOT_SUPPORTED = "not_supported"
		private val KEY_RECHECK_INTERVAL_MS = TimeUnit.DAYS.toMillis(7)
	}

	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
	private val keyLock = Mutex()
	private val restoreAttempted = AtomicBoolean()
	private var revokedToken: String? = null
	private val random = SecureRandom()
	private val credentialManager by lazy { CredentialManager.create(app) }

	init {
		app.appInitializer.addOnFinishListener { onAppStarted() }
	}

	private fun onAppStarted() {
		scope.launch { keyLock.withLock { sendPendingLogouts() } }
		if (backupHelper.isRegistered) {
			createIfMissing()
		}
	}

	/** Not on app start: a backup restore starts the app too, before the data and the key are in place. */
	fun onAppOpened() {
		// https://developer.android.com/identity/sign-in/restore-credentials-implementation#tier-2-foreground-fallback
		// once per cold start: onCreate runs again on every screen rotation
		if (!restoreAttempted.compareAndSet(false, true)) {
			return
		}
		app.appInitializer.addOnFinishListener {
			if (!backupHelper.isRegistered) {
				scope.launch { signInWithRestoredKey() }
			}
		}
	}

	/** Tier 1, before the app is opened: https://developer.android.com/identity/sign-in/restore-credentials-implementation#tier-1-background-restoration */
	fun onRestoreFinished() {
		val signIn = scope.async { signInWithRestoredKey(onRestore = true) }
		try {
			// the restore process can be killed as soon as onRestoreFinished returns
			runBlocking { withTimeoutOrNull(RESTORE_SIGN_IN_TIMEOUT_MS) { signIn.await() } }
		} catch (e: Exception) {
			LOG.error("Restore key sign-in during restore failed", e)
		}
	}

	private fun createIfMissing() {
		val created = marker(KEY_CREATED_MARKER)
		if (!created.exists()) {
			create()
			return
		}
		val state = created.readText()
		if (state != KEY_FINAL && abs(System.currentTimeMillis() - created.lastModified()) > KEY_RECHECK_INTERVAL_MS) {
			create(keepDeviceToDeviceKey = state == KEY_DEVICE_TO_DEVICE_ONLY)
		}
	}

	/** After every sign-in: one key per app on a device, a new one replaces the old one. */
	@JvmOverloads
	fun create(keepDeviceToDeviceKey: Boolean = false) {
		if (!isSupported()) {
			return
		}
		// an install that has been signed in restores no more: a key left after logout must not sign in again
		marker(RESTORE_CHECKED_MARKER).createNewFile()
		val deviceId = backupHelper.deviceId
		val accessToken = backupHelper.accessToken
		val userId = app.settings.BACKUP_USER_ID.get()
		if (Algorithms.isEmpty(userId)) {
			LOG.warn("Restore key is not created: no Cloud user id")
			return
		}
		val options = createOptions(userId, backupHelper.email ?: "")
		scope.launch {
			keyLock.withLock { createAndRegister(options, deviceId, accessToken, keepDeviceToDeviceKey) }
		}
	}

	private suspend fun createAndRegister(options: String, deviceId: String, accessToken: String,
	                                      keepDeviceToDeviceKey: Boolean) {
		val created = marker(KEY_CREATED_MARKER)
		var state = KEY_FINAL
		try {
			val auth = mapOf("deviceid" to deviceId, "accessToken" to accessToken)
			val response = try {
				credentialManager.createCredential(app, CreateRestoreCredentialRequest(options))
			} catch (e: E2eeUnavailableException) {
				// no screen lock or no encrypted backup: the key still moves device to device
				state = KEY_DEVICE_TO_DEVICE_ONLY
				if (keepDeviceToDeviceKey) {
					created.writeText(state)
					return
				}
				credentialManager.createCredential(app, CreateRestoreCredentialRequest(options, false))
			} as CreateRestoreCredentialResponse
			val registered = request(REGISTER_URL, auth + ("response" to response.responseJson))
			// a rejected key would be rejected again: do not make a new one on every start
			if (registered.result != null) {
				created.writeText(state)
			} else if (registered.rejected) {
				created.writeText(KEY_FINAL)
			}
		} catch (e: CreateCredentialProviderConfigurationException) {
			// no Google Play services or an old one: do not try again on every start
			LOG.warn("Restore key is not supported: ${e.message}")
			created.writeText(KEY_NOT_SUPPORTED)
		} catch (e: CreateCredentialUnsupportedException) {
			LOG.warn("Restore key is not supported: ${e.message}")
			created.writeText(KEY_NOT_SUPPORTED)
		} catch (e: CreateCredentialException) {
			LOG.warn("Restore key is not created: ${e.type} ${e.message}")
		} catch (e: Exception) {
			LOG.error("Restore key is not created", e)
		}
	}

	/** On logout, here and on the server: https://developer.android.com/identity/sign-in/restore-credentials-implementation#delete-restore */
	fun delete() {
		if (!isSupported()) {
			return
		}
		if (backupHelper.isRegistered) {
			try {
				marker(LOGOUT_PENDING_PREFIX + backupHelper.deviceId).writeText(backupHelper.accessToken)
			} catch (e: IOException) {
				LOG.error("Restore key logout is not saved", e)
			}
		}
		scope.launch {
			keyLock.withLock {
				marker(KEY_CREATED_MARKER).delete()
				clearKey()
				sendPendingLogouts()
			}
		}
	}

	/** The server no longer accepts this device: https://developer.android.com/identity/sign-in/restore-credentials-implementation#delete-restore */
	fun onSessionRevoked(accessToken: String) {
		if (!isSupported()) {
			return
		}
		scope.launch {
			keyLock.withLock {
				// a late answer for a replaced token, or this token is already handled
				if (accessToken != backupHelper.accessToken || accessToken == revokedToken) {
					return@withLock
				}
				// no new key with the revoked token: the next sign-in makes one
				marker(KEY_CREATED_MARKER).writeText(KEY_FINAL)
				if (clearKey()) {
					revokedToken = accessToken
					LOG.info("Restore key deleted: the server no longer accepts this device")
				}
			}
		}
	}

	private suspend fun clearKey(): Boolean {
		try {
			// dual clear: the default request leaves the restore key
			credentialManager.clearCredentialState(
				ClearCredentialStateRequest(ClearCredentialStateRequest.TYPE_CLEAR_RESTORE_CREDENTIAL))
			credentialManager.clearCredentialState(ClearCredentialStateRequest())
			return true
		} catch (e: ClearCredentialException) {
			LOG.warn("Restore key is not deleted: ${e.type} ${e.message}")
		} catch (e: Exception) {
			LOG.error("Restore key is not deleted", e)
		}
		return false
	}

	// kept until the server answers, a logout without network included
	private fun sendPendingLogouts() {
		val pending = app.noBackupFilesDir.listFiles { file -> file.name.startsWith(LOGOUT_PENDING_PREFIX) } ?: return
		for (file in pending) {
			val auth = mapOf("deviceid" to file.name.removePrefix(LOGOUT_PENDING_PREFIX), "accessToken" to file.readText())
			val sent = request(LOGOUT_URL, auth)
			if (sent.result != null || sent.rejected) {
				file.delete()
			}
		}
	}

	private suspend fun signInWithRestoredKey(onRestore: Boolean = false) {
		val checked = marker(RESTORE_CHECKED_MARKER)
		if (!isSupported()) {
			return
		}
		keyLock.withLock {
			// Tier 1 and Tier 2 in one process: the second finds the device signed in
			if (checked.exists() || backupHelper.isRegistered) {
				return
			}
			try {
				val options = JSONObject()
					.put("challenge", newChallenge())
					.put("allowCredentials", JSONArray())
					.put("rpId", RP_ID)
					.put("userVerification", "discouraged")
					.toString()
				val credential = try {
					credentialManager.getCredential(app,
						GetCredentialRequest(listOf(GetRestoreCredentialOption(options)))).credential
				} catch (e: NoCredentialException) {
					// not final on restore: the first app open tries again
					if (!onRestore) {
						checked.createNewFile()
					}
					return
				}
				if (credential !is RestoreCredential) {
					checked.createNewFile()
					return
				}
				val params = mapOf(
					"response" to credential.authenticationResponseJson,
					"deviceid" to backupHelper.androidId,
					"brand" to Build.BRAND,
					"model" to Build.MODEL,
					"lang" to app.localeHelper.language)
				val login = request(LOGIN_URL, params)
				if (login.result == null) {
					// a rejection is final, no network or a server error is tried again on the next start
					if (login.rejected) {
						checked.createNewFile()
					}
					return
				}
				checked.createNewFile()
				if (!backupHelper.isRegistered) {
					backupHelper.saveDeviceRegistration(JSONObject(login.result))
					LOG.info("Signed in to OsmAnd Cloud with the restore key")
					app.runInUIThread {
						app.inAppPurchaseHelper.requestInventory(false)
						create()
					}
				}
			} catch (e: GetCredentialProviderConfigurationException) {
				// no Google Play services or an old one: do not try again on every start
				LOG.warn("Restore key is not supported: ${e.message}")
				checked.createNewFile()
			} catch (e: GetCredentialUnsupportedException) {
				LOG.warn("Restore key is not supported: ${e.message}")
				checked.createNewFile()
			} catch (e: GetCredentialException) {
				LOG.warn("Restore key is not available: ${e.type} ${e.message}")
			} catch (e: JSONException) {
				LOG.error("Restore key sign-in: bad server response", e)
			} catch (e: Exception) {
				LOG.error("Restore key sign-in failed", e)
			}
		}
	}

	private fun request(url: String, params: Map<String, String?>): Response {
		var response = Response(null, false)
		AndroidNetworkUtils.sendRequest(app, url, params, "Restore key", false, true) { result, error, code ->
			val failed = !Algorithms.isEmpty(error)
			val rejected = failed && BackupError(error!!).code == SERVER_ERROR_CODE_PROVIDED_TOKEN_IS_NOT_VALID
			response = Response(if (failed) null else result, rejected)
			if (failed) {
				LOG.warn("Restore key request $url failed: $code $error")
			}
		}
		return response
	}

	// user.id is what the server checks the key against: base64url of the decimal Cloud user id
	private fun createOptions(userId: String, email: String): String {
		val user = JSONObject()
			.put("id", Base64.encodeToString(userId.toByteArray(), BASE64_URL))
			.put("name", email)
			.put("displayName", email)
		val authenticator = JSONObject()
			.put("requireResidentKey", true)
			.put("residentKey", "required")
			.put("userVerification", "discouraged")
		return JSONObject()
			.put("challenge", newChallenge())
			.put("rp", JSONObject().put("id", RP_ID).put("name", RP_NAME))
			.put("user", user)
			.put("pubKeyCredParams", JSONArray().put(JSONObject().put("type", "public-key").put("alg", COSE_ALG_ES256)))
			.put("attestation", "none")
			.put("authenticatorSelection", authenticator)
			.toString()
	}

	private fun newChallenge(): String {
		val bytes = ByteArray(CHALLENGE_RANDOM_BYTES)
		random.nextBytes(bytes)
		val challenge = ByteBuffer.allocate(CHALLENGE_TIME_BYTES + bytes.size)
			.putLong(System.currentTimeMillis()).put(bytes).array()
		return Base64.encodeToString(challenge, BASE64_URL)
	}

	private fun marker(name: String) = File(app.noBackupFilesDir, name)

	private fun isSupported() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

	private class Response(val result: String?, val rejected: Boolean)
}
