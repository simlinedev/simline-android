package dev.simline.app.update

import dev.simline.app.link.ServerFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppUpdatesTest {

    private class MemoryStore : UpdateStore {
        var value: String? = null
        var dismissed = 0
        override fun load(): String? = value
        override fun save(value: String?) { this.value = value }
        override fun dismissedOffer(): Int = dismissed
        override fun setDismissedOffer(versionCode: Int) { dismissed = versionCode }
    }

    private val frame = ServerFrame.UpdateRequired(
        minVersionCode = 202,
        latestVersionCode = 203,
        updateUrl = DEFAULT_UPDATE_URL,
        fallbackUrl = APK_PAGE_URL,
        message = "Please update.",
    )

    @Test
    fun `updateRequired is kept across restarts of the same version`() {
        val store = MemoryStore()
        AppUpdates(store, currentVersionCode = 201).onUpdateRequired(frame)

        val restarted = AppUpdates(store, currentVersionCode = 201)
        assertEquals(
            UpdateRequirement(202, 203, DEFAULT_UPDATE_URL, APK_PAGE_URL, "Please update.", refusedVersionCode = 201),
            restarted.required.value,
        )
    }

    @Test
    fun `an updated app forgets the refusal`() {
        val store = MemoryStore()
        AppUpdates(store, currentVersionCode = 201).onUpdateRequired(frame)

        val updated = AppUpdates(store, currentVersionCode = 203)
        assertNull(updated.required.value)
        assertNull(store.value)
    }

    @Test
    fun `close 4003 or HTTP 426 without a frame keeps what is known, or assumes the next version`() {
        val store = MemoryStore()
        val updates = AppUpdates(store, currentVersionCode = 201)
        updates.onUpdateRequired(null)
        assertEquals(202, updates.required.value?.minVersionCode)
        assertEquals(DEFAULT_UPDATE_URL, updates.required.value?.updateUrl)

        updates.onUpdateRequired(frame.copy(minVersionCode = 210))
        updates.onUpdateRequired(null)
        assertEquals(210, updates.required.value?.minVersionCode)
    }

    @Test
    fun `check again clears the requirement`() {
        val store = MemoryStore()
        val updates = AppUpdates(store, currentVersionCode = 201)
        updates.onUpdateRequired(frame)
        updates.clearRequirement()
        assertNull(updates.required.value)
        assertNull(AppUpdates(store, 201).required.value)
    }

    @Test
    fun `config offers a newer version until dismissed, and again for an even newer one`() {
        val store = MemoryStore()
        val updates = AppUpdates(store, currentVersionCode = 202)
        updates.onConfig(ServerFrame.Config(20, 60, latestVersionCode = 203, updateUrl = DEFAULT_UPDATE_URL))
        assertEquals(UpdateOffer(203, DEFAULT_UPDATE_URL), updates.offer.value)

        updates.dismissOffer()
        assertNull(updates.offer.value)
        updates.onConfig(ServerFrame.Config(20, 60, latestVersionCode = 203, updateUrl = DEFAULT_UPDATE_URL))
        assertNull(AppUpdates(store, 202).offer.value)
        assertNull(updates.offer.value)

        updates.onConfig(ServerFrame.Config(20, 60, latestVersionCode = 204))
        assertEquals(UpdateOffer(204, DEFAULT_UPDATE_URL), updates.offer.value)
    }

    @Test
    fun `no offer without the field or for a version that is not newer`() {
        val updates = AppUpdates(MemoryStore(), currentVersionCode = 203)
        updates.onConfig(ServerFrame.Config(20, 60, latestVersionCode = 203))
        assertNull(updates.offer.value)
        updates.onConfig(ServerFrame.Config(20, 60))
        assertNull(updates.offer.value)
    }

    @Test
    fun `version names`() {
        assertEquals("0.2.3", versionNameOf(203))
        assertEquals("1.2.3", versionNameOf(10203))
    }
}
