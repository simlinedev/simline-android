package dev.simline.app.diagnostics

import dev.simline.app.sms.SmsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.Executor

/** The diagnostics log masks numbers, never holds text or tokens, and rolls over. */
class DiagnosticsTest {

    @get:Rule val tmp = TemporaryFolder()

    private var now = Instant.parse("2026-11-28T10:00:00Z").toEpochMilli()
    private val direct = Executor { it.run() }

    private fun log(maxBytes: Long = DiagnosticsLog.MAX_BYTES) = DiagnosticsLog(tmp.root, { now }, maxBytes = maxBytes, io = direct)

    @Test fun `numbers are masked, keeping the country prefix and the last two digits`() {
        assertEquals("+44••••••••23", Redact.phone("+44 7700 900-123"))
        assertEquals("09••••••67", Redact.phone("0911234567"))
        assertEquals("•••", Redact.phone("123"))
        assertEquals("M•••", Redact.sender("MyBank"))
        assertEquals("+25••••••••67", Redact.sender("+251911234567"))
    }

    @Test fun `every line is scrubbed of numbers and tokens, dates are kept`() {
        val line = Redact.line(
            "send to +44 7700 900123 with sdt_AbC123xyz_- and fcm dGhpcyBpcyBhIHZlcnkgbG9uZyBmY20gdG9rZW4gdmFsdWU:APA91b on 2026-11-28 msg_01JDQ4ZK5M8N2P",
        )
        assertFalse(line.contains("7700"))
        assertFalse(line.contains("900123"))
        assertFalse(line.contains("AbC123xyz"))
        assertFalse(line.contains("APA91b"))
        assertTrue(line.contains("+44"))
        assertTrue(line.contains("sdt_[redacted]"))
        assertTrue(line.contains("2026-11-28"))
        assertTrue(line.contains("msg_01JDQ4ZK5M8N2P"))
    }

    @Test fun `engine events log ids, slots and result codes, never peers`() {
        val l = log()
        l.onEngine(
            listOf(
                SmsActivity("msg_1", SmsActivity.Kind.Failed, peer = "+447700900123", simSlot = 1, parts = 1, errorCode = "RESULT_ERROR_NO_SERVICE", atMs = now),
                SmsActivity("in_abc", SmsActivity.Kind.Received, peer = "MyBank", simSlot = 0, parts = 1, errorCode = null, atMs = now),
            ),
        )
        val text = l.read()
        assertTrue(text.contains("failed msg_1 sim=2 error=RESULT_ERROR_NO_SERVICE"))
        assertTrue(text.contains("inbound stored sim=1"))
        assertFalse(text.contains("7700"))
        assertFalse(text.contains("MyBank"))
        assertFalse(text.contains("in_abc"))
    }

    @Test fun `lines older than 7 days are dropped and the files stay under the size cap`() {
        val l = log(maxBytes = 4_000)
        l.record("link", "old line")
        now += DiagnosticsLog.MAX_AGE_MS + 1
        repeat(200) { l.record("link", "connected attempt $it") }
        val text = l.read()
        assertFalse(text.contains("old line"))
        assertTrue(text.contains("connected attempt 199"))
        assertTrue(tmp.root.listFiles()!!.sumOf { it.length() } <= 4_000)
        // Multi-line input can't forge extra log lines.
        l.record("link", "a\n2020-01-01T00:00:00Z fake")
        assertEquals(1, l.read().lines().count { it.contains("fake") && it.startsWith(Instant.ofEpochMilli(now).toString()) })
    }

    @Test fun `the report has the summary, masked, then the log`() {
        val report = DiagnosticsReport.render(
            summary = listOf("Device" to "Tecno CK7n", "Test number" to "+44 7700 900123"),
            log = "2026-11-28T10:00:00Z link    connected",
            now = now,
            zone = ZoneOffset.UTC,
        )
        assertTrue(report.startsWith("Simline diagnostics\nGenerated: 2026-11-28T10:00:00Z (Z)"))
        assertTrue(report.contains("Device: Tecno CK7n"))
        assertFalse(report.contains("900123"))
        assertTrue(report.contains("── Log (last 7 days, oldest first) ──\n2026-11-28T10:00:00Z link    connected"))
    }

    @Test fun `an upload too large keeps the summary and the newest lines`() {
        val report = "Simline diagnostics\nApp: 1\n\n── Log (last 7 days, oldest first) ──\n" + (1..5000).joinToString("\n") { "line $it" }
        val trimmed = DiagnosticsUpload.trim(report, max = 2_000)
        assertTrue(trimmed.length <= 2_000)
        assertTrue(trimmed.startsWith("Simline diagnostics\nApp: 1"))
        assertTrue(trimmed.contains("older lines left out"))
        assertTrue(trimmed.endsWith("line 5000"))
        assertEquals(report, DiagnosticsUpload.trim(report, max = 1_000_000))
    }
}
