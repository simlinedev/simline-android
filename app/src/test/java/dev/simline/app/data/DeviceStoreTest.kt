package dev.simline.app.data

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceStoreTest {

    /** Stand-in for the Keystore cipher: reversible and visibly not the plaintext. */
    private class FakeCipher : SecretCipher {
        override fun encrypt(plaintext: String) = "enc:" + plaintext.reversed()
        override fun decrypt(ciphertext: String) =
            ciphertext.takeIf { it.startsWith("enc:") }?.removePrefix("enc:")?.reversed()
    }

    private val prefs = FakePrefs()
    private val pairing = Pairing("dev_1", "sdt_secret", "Acme", "Pixel 8")

    @Test
    fun `token is never written to disk in plain text`() {
        DeviceStore(prefs, FakeCipher()).savePairing(pairing)

        assertFalse(prefs.values.values.any { it == "sdt_secret" })
        assertEquals(pairing, DeviceStore(prefs, FakeCipher()).pairing) // survives a restart
    }

    @Test
    fun `scaffold plain-text token is migrated to encrypted storage`() {
        prefs.values += mapOf(
            "device_id" to "dev_1", "device_token" to "sdt_secret",
            "workspace_name" to "Acme", "device_name" to "Pixel 8",
        )

        val store = DeviceStore(prefs, FakeCipher())

        assertEquals(pairing, store.pairing)
        assertFalse(prefs.values.containsKey("device_token"))
        assertFalse(prefs.values.values.any { it == "sdt_secret" })
    }

    @Test
    fun `undecryptable token means unpaired`() {
        prefs.values += mapOf("device_id" to "dev_1", "device_token_enc_v1" to "garbage")

        val store = DeviceStore(prefs, FakeCipher())

        assertNull(store.pairing)
        assertFalse(store.isPaired)
    }

    @Test
    fun `clearPairing emits null and forgets the synced FCM token`() {
        val store = DeviceStore(prefs, FakeCipher())
        store.savePairing(pairing)
        store.fcmToken = "fcm_1"
        store.fcmTokenSynced = "fcm_1"
        assertTrue(store.isPaired)

        store.clearPairing()

        assertNull(store.pairingFlow.value)
        assertNull(store.fcmTokenSynced)
        assertEquals("fcm_1", store.fcmToken) // the device's FCM token is still valid for the next pairing
    }

    @Test
    fun `the server address is stored with the pairing and survives a restart`() {
        val community = pairing.copy(server = "https://sms.example.com")
        DeviceStore(prefs, FakeCipher()).savePairing(community)

        assertEquals(community, DeviceStore(prefs, FakeCipher()).pairing)
        assertEquals("https://sms.example.com", prefs.values["server_origin"])
    }

    @Test
    fun `unpairing forgets the server, and a pairing without one stores none`() {
        val store = DeviceStore(prefs, FakeCipher())
        store.savePairing(pairing.copy(server = "https://sms.example.com"))
        store.clearPairing()
        assertFalse(prefs.values.containsKey("server_origin"))

        store.savePairing(pairing.copy(server = "https://old.example.com"))
        store.savePairing(pairing) // a pairing from before servers were stored
        assertNull(DeviceStore(prefs, FakeCipher()).pairing?.server)
    }

    @Test
    fun `a new pairing must re-upload the FCM token`() {
        val store = DeviceStore(prefs, FakeCipher())
        store.fcmTokenSynced = "fcm_1"
        store.savePairing(pairing)
        assertNull(store.fcmTokenSynced)
    }
}

/** Minimal in-memory SharedPreferences. */
private class FakePrefs : SharedPreferences {
    val values = mutableMapOf<String, Any?>()

    override fun getAll(): MutableMap<String, *> = values.toMutableMap()
    override fun getString(key: String, defValue: String?) = values[key] as String? ?: defValue
    override fun getStringSet(key: String, defValues: MutableSet<String>?) = defValues
    override fun getInt(key: String, defValue: Int) = values[key] as Int? ?: defValue
    override fun getLong(key: String, defValue: Long) = values[key] as Long? ?: defValue
    override fun getFloat(key: String, defValue: Float) = values[key] as Float? ?: defValue
    override fun getBoolean(key: String, defValue: Boolean) = values[key] as Boolean? ?: defValue
    override fun contains(key: String) = values.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        val pending = mutableMapOf<String, Any?>()
        val removed = mutableSetOf<String>()
        override fun putString(key: String, value: String?) = apply { pending[key] = value }
        override fun putStringSet(key: String, values: MutableSet<String>?) = apply { pending[key] = values }
        override fun putInt(key: String, value: Int) = apply { pending[key] = value }
        override fun putLong(key: String, value: Long) = apply { pending[key] = value }
        override fun putFloat(key: String, value: Float) = apply { pending[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { pending[key] = value }
        override fun remove(key: String) = apply { removed += key }
        override fun clear() = apply { removed += values.keys }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() {
            removed.forEach { values.remove(it) }
            pending.forEach { (k, v) -> if (v == null) values.remove(k) else values[k] = v }
        }
    }
}
