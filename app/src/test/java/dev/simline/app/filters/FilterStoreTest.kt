package dev.simline.app.filters

import android.content.Context
import dev.simline.app.link.DeviceFrame
import dev.simline.app.link.InboundFilterRule
import dev.simline.app.link.InboundFilters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset

/** Cached filters, local edits vs the server copy, the "not forwarded today" counter. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FilterStoreTest {

    private lateinit var context: Context
    private var now = Instant.parse("2026-11-28T10:00:00Z").toEpochMilli()
    private val blockBank = InboundFilters(rules = listOf(InboundFilterRule("r1", "block", "sender", "MyBank")), updatedAt = 1)

    private fun store() = FilterStore(context.getSharedPreferences("simline_filters", Context.MODE_PRIVATE), { ZoneOffset.UTC }, { now })

    private fun text(from: String, body: String = "hello", slot: Int? = 0) =
        DeviceFrame.Inbound(localId = "in_${from.hashCode()}", from = from, body = body, simSlot = slot, receivedAt = "2026-11-28T10:00:00Z")

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("simline_filters", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun `server filters apply and survive a restart`() {
        store().applyFromServer(blockBank)
        val restarted = store()
        assertEquals(blockBank, restarted.filters)
        assertFalse(restarted.admit(text("MyBank")))
        assertTrue(restarted.admit(text("+447700900123")))
    }

    @Test fun `a local edit wins until it is uploaded, then the server copy takes over`() {
        val s = store()
        s.applyFromServer(blockBank)
        val local = InboundFilters(blockOneTimeCodes = true)
        s.edit(local)
        assertTrue(s.state.value.pendingUpload)
        // A config that crossed the edit in flight does not undo it.
        s.applyFromServer(blockBank)
        assertEquals(local, s.filters)
        // Uploaded: the server's answer (with its updatedAt) replaces the local copy.
        s.uploaded(sent = local, stored = local.copy(updatedAt = 99))
        assertFalse(s.state.value.pendingUpload)
        assertEquals(99, s.filters.updatedAt)
        s.applyFromServer(blockBank)
        assertEquals(blockBank, s.filters)
    }

    @Test fun `an upload of an older edit keeps the newer one pending`() {
        val s = store()
        val first = InboundFilters(blockOneTimeCodes = true)
        val second = InboundFilters(blockOneTimeCodes = false, simSlots = listOf(0))
        s.edit(first)
        s.edit(second)
        s.uploaded(sent = first, stored = first.copy(updatedAt = 5))
        assertTrue(s.state.value.pendingUpload)
        assertEquals(second, s.filters)
    }

    @Test fun `blocked texts are counted per local day, nothing else is kept`() {
        val s = store()
        s.applyFromServer(blockBank)
        val reasons = mutableListOf<BlockReason>()
        s.onBlocked = { reasons += it }
        assertFalse(s.admit(text("MyBank", body = "secret balance")))
        assertFalse(s.admit(text("MYBANK")))
        assertTrue(s.admit(text("Friend")))
        assertEquals(2, s.blockedToday())
        assertEquals(listOf(BlockReason.Rule, BlockReason.Rule), reasons)
        val prefs = context.getSharedPreferences("simline_filters", Context.MODE_PRIVATE).all.values.joinToString()
        assertFalse(prefs.contains("secret"))
        now += 24 * 3_600_000L
        assertEquals(0, store().blockedToday())
    }

    @Test fun `clearing on unpair drops the filters and any pending edit`() {
        val s = store()
        s.edit(blockBank)
        s.clear()
        assertEquals(InboundFilters.NONE, s.filters)
        assertFalse(s.state.value.pendingUpload)
    }
}
