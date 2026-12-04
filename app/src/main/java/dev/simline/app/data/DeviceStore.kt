package dev.simline.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class Pairing(
    val deviceId: String,
    val deviceToken: String,
    val workspaceName: String,
    val deviceName: String,
    /**
     * The server this phone paired with (an origin, e.g. `https://sms.example.com`). It changes
     * only by unpairing and pairing again.
     */
    val server: String? = null,
)

/**
 * Local app state: whether the user accepted the SMS disclosure, the pairing (with its server in
 * Simline Community), and the FCM registration token.
 *
 * The device token is encrypted with a non-exportable Android Keystore key
 * ([KeystoreSecretCipher]) before it touches disk; the other fields are not secret.
 * `allowBackup="false"` keeps the ciphertext from being restored onto a phone without the key.
 */
class DeviceStore(
    private val prefs: SharedPreferences,
    private val cipher: SecretCipher,
) {
    constructor(context: Context) : this(
        context.getSharedPreferences("simline", Context.MODE_PRIVATE),
        KeystoreSecretCipher(),
    )

    private val _pairing = MutableStateFlow(load())

    /** Emits null when the phone is unpaired (by the user, or by the server via `401`). */
    val pairingFlow: StateFlow<Pairing?> = _pairing

    val pairing: Pairing? get() = _pairing.value

    val isPaired: Boolean get() = _pairing.value != null

    var disclosureAccepted: Boolean
        get() = prefs.getBoolean(KEY_DISCLOSURE, false)
        set(value) = prefs.edit { putBoolean(KEY_DISCLOSURE, value) }

    /** Latest FCM registration token from Firebase, or null when FCM is not configured. */
    var fcmToken: String?
        get() = prefs.getString(KEY_FCM_TOKEN, null)
        set(value) = prefs.edit { putString(KEY_FCM_TOKEN, value) }

    /** The FCM token the server last confirmed for the current pairing. */
    var fcmTokenSynced: String?
        get() = prefs.getString(KEY_FCM_SYNCED, null)
        set(value) = prefs.edit { putString(KEY_FCM_SYNCED, value) }

    @Synchronized
    fun savePairing(p: Pairing) {
        prefs.edit(commit = true) {
            putString(KEY_DEVICE_ID, p.deviceId)
            putString(KEY_TOKEN_ENC, cipher.encrypt(p.deviceToken))
            remove(KEY_TOKEN_PLAIN)
            putString(KEY_WORKSPACE, p.workspaceName)
            putString(KEY_DEVICE_NAME, p.deviceName)
            if (p.server != null) putString(KEY_SERVER, p.server) else remove(KEY_SERVER)
            remove(KEY_FCM_SYNCED)
        }
        _pairing.value = p
    }

    @Synchronized
    fun clearPairing() {
        prefs.edit(commit = true) {
            remove(KEY_DEVICE_ID); remove(KEY_TOKEN_ENC); remove(KEY_TOKEN_PLAIN)
            remove(KEY_WORKSPACE); remove(KEY_DEVICE_NAME); remove(KEY_FCM_SYNCED); remove(KEY_SERVER)
        }
        _pairing.value = null
    }

    private fun load(): Pairing? {
        val id = prefs.getString(KEY_DEVICE_ID, null) ?: return null
        val token = prefs.getString(KEY_TOKEN_ENC, null)?.let { enc ->
            cipher.decrypt(enc) ?: return null.also { clearCorrupt() }
        } ?: migratePlaintextToken() ?: return null
        return Pairing(
            deviceId = id,
            deviceToken = token,
            workspaceName = prefs.getString(KEY_WORKSPACE, "") ?: "",
            deviceName = prefs.getString(KEY_DEVICE_NAME, "") ?: "",
            server = prefs.getString(KEY_SERVER, null),
        )
    }

    /** Scaffold builds stored the token in plain text; encrypt it once and drop the old key. */
    private fun migratePlaintextToken(): String? {
        val plain = prefs.getString(KEY_TOKEN_PLAIN, null) ?: return null
        prefs.edit(commit = true) {
            putString(KEY_TOKEN_ENC, cipher.encrypt(plain))
            remove(KEY_TOKEN_PLAIN)
        }
        return plain
    }

    /** Keystore key gone (e.g. lock-screen reset on some OEMs): the token is unusable, re-pair. */
    private fun clearCorrupt() = prefs.edit(commit = true) {
        remove(KEY_DEVICE_ID); remove(KEY_TOKEN_ENC); remove(KEY_FCM_SYNCED)
    }

    private companion object {
        const val KEY_DISCLOSURE = "disclosure_accepted_v1"
        const val KEY_DEVICE_ID = "device_id"
        const val KEY_TOKEN_PLAIN = "device_token" // legacy, plain text
        const val KEY_TOKEN_ENC = "device_token_enc_v1"
        const val KEY_WORKSPACE = "workspace_name"
        const val KEY_DEVICE_NAME = "device_name"
        const val KEY_FCM_TOKEN = "fcm_token"
        const val KEY_FCM_SYNCED = "fcm_token_synced"
        const val KEY_SERVER = "server_origin"
    }
}
