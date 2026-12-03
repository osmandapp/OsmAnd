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
import androidx.credentials.exceptions.NoCredentialException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.backup.BackupHelper.SERVER_URL
import net.osmand.plus.utils.AndroidNetworkUtils
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.security.SecureRandom

/**
 * Zero-tap OsmAnd Cloud sign-in on a new phone (Android Restore Credentials, required by Google Play).
 *
 * A signed-in device keeps a restore key in Google Play services and registers its public key on the server.
 * The key moves with the user's data to a new phone; there, on the first start, the app signs a challenge
 * with it and gets a device and access token of its own. The old phone keeps its device and token.
 *
 * The challenge is made here: the current time (8 bytes, ms) and 16 random bytes. The server accepts it
 * within 5 minutes of its own clock, so it keeps no state between requests.
 */
class CloudRestoreKey(
	private val app: OsmandApplication,
	private val backupHelper: BackupHelper
) {

	companion object {
		private val LOG = PlatformUtil.getLog(CloudRestoreKey::class.java)

		private const val REGISTER_URL = "$SERVER_URL/userdata/restore-key/register"
		private const val LOGIN_URL = "$SERVER_URL/userdata/restore-key/login"

		private const val RP_ID = "osmand.net"
		private const val RP_NAME = "OsmAnd"
		private const val COSE_ALG_ES256 = -7
		private const val BASE64_URL = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP

		// in noBackupFilesDir: a marker that came with restored data would stop the new phone from making its own key
		private const val KEY_CREATED_MARKER = "cloud_restore_key_created"
		private const val RESTORE_CHECKED_MARKER = "cloud_restore_key_checked"
	}

	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
	private val random = SecureRandom()
	private val credentialManager by lazy { CredentialManager.create(app) }

	init {
		app.appInitializer.addOnFinishListener { onAppStarted() }
	}

	private fun onAppStarted() {
		if (backupHelper.isRegistered) {
			createIfMissing()
		} else {
			signInWithRestoredKey()
		}
	}

	private fun createIfMissing() {
		if (!marker(KEY_CREATED_MARKER).exists()) {
			create()
		}
	}

	/** After every sign-in: one key per app on a device, a new one replaces the old one. */
	fun create() {
		if (!isSupported()) {
			return
		}
		val deviceId = backupHelper.deviceId
		val accessToken = backupHelper.accessToken
		val userId = app.settings.BACKUP_USER_ID.get()
		if (userId.isNullOrEmpty()) {
			LOG.warn("Restore key is not created: no Cloud user id")
			return
		}
		val options = createOptions(userId, backupHelper.email ?: "")
		scope.launch {
			try {
				val auth = mapOf("deviceid" to deviceId, "accessToken" to accessToken)
				val response = try {
					credentialManager.createCredential(app, CreateRestoreCredentialRequest(options))
				} catch (e: E2eeUnavailableException) {
					// no screen lock or no encrypted backup: the key still moves device to device
					credentialManager.createCredential(app, CreateRestoreCredentialRequest(options, false))
				} as CreateRestoreCredentialResponse
				val registered = request(REGISTER_URL, auth + ("response" to response.responseJson), true)
				if (registered.result != null) {
					marker(KEY_CREATED_MARKER).createNewFile()
				}
			} catch (e: CreateCredentialProviderConfigurationException) {
				// no Google Play services or an old one: do not ask the server again on every start
				LOG.warn("Restore key is not supported: ${e.message}")
				marker(KEY_CREATED_MARKER).createNewFile()
			} catch (e: CreateCredentialUnsupportedException) {
				LOG.warn("Restore key is not supported: ${e.message}")
				marker(KEY_CREATED_MARKER).createNewFile()
			} catch (e: CreateCredentialException) {
				LOG.warn("Restore key is not created: ${e.type} ${e.message}")
			} catch (e: Exception) {
				LOG.error("Restore key is not created", e)
			}
		}
	}

	/** On logout: Credential Manager keeps the key until the app deletes it. */
	fun delete() {
		marker(KEY_CREATED_MARKER).delete()
		if (!isSupported()) {
			return
		}
		scope.launch {
			try {
				credentialManager.clearCredentialState(
					ClearCredentialStateRequest(ClearCredentialStateRequest.TYPE_CLEAR_RESTORE_CREDENTIAL))
			} catch (e: ClearCredentialException) {
				LOG.warn("Restore key is not deleted: ${e.type} ${e.message}")
			} catch (e: Exception) {
				LOG.error("Restore key is not deleted", e)
			}
		}
	}

	private fun signInWithRestoredKey() {
		val checked = marker(RESTORE_CHECKED_MARKER)
		if (!isSupported() || checked.exists()) {
			return
		}
		scope.launch {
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
					checked.createNewFile()
					return@launch
				}
				if (credential !is RestoreCredential) {
					checked.createNewFile()
					return@launch
				}
				val params = mapOf(
					"response" to credential.authenticationResponseJson,
					"deviceid" to backupHelper.androidId,
					"brand" to Build.BRAND,
					"model" to Build.MODEL,
					"lang" to app.localeHelper.language)
				val login = request(LOGIN_URL, params, true)
				if (login.result == null) {
					// no network: try again on the next start
					if (login.serverAnswered) {
						checked.createNewFile()
					}
					return@launch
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
			} catch (e: GetCredentialException) {
				// no Google Play services, an old one, or no key for this app
				LOG.warn("Restore key is not available: ${e.type} ${e.message}")
				checked.createNewFile()
			} catch (e: JSONException) {
				LOG.error("Restore key sign-in: bad server response", e)
			} catch (e: Exception) {
				LOG.error("Restore key sign-in failed", e)
			}
		}
	}

	private fun request(url: String, params: Map<String, String?>, post: Boolean): Response {
		var response = Response(null, false)
		AndroidNetworkUtils.sendRequest(app, url, params, "Restore key", false, post) { result, error, code ->
			val answered = code != null && code in 400..499
			response = Response(if (error.isNullOrEmpty()) result else null, answered)
			if (!error.isNullOrEmpty()) {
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
			.put("userVerification", "required")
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
		val bytes = ByteArray(16)
		random.nextBytes(bytes)
		val challenge = ByteBuffer.allocate(8 + bytes.size).putLong(System.currentTimeMillis()).put(bytes).array()
		return Base64.encodeToString(challenge, BASE64_URL)
	}

	private fun marker(name: String) = File(app.noBackupFilesDir, name)

	private fun isSupported() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

	private class Response(val result: String?, val serverAnswered: Boolean)
}
