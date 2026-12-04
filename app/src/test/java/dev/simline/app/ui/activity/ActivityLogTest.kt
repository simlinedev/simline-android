package dev.simline.app.ui.activity

import dev.simline.app.sms.SmsActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The feed on a real DataStore file: it survives a process restart, in order. */
class ActivityLogTest {

    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `feed and counters survive a restart`() = runBlocking {
        val file = tmp.newFolder().resolve("activity.json")
        val now = System.currentTimeMillis()

        val job1 = Job()
        val log1 = ActivityLog.create(file, CoroutineScope(Dispatchers.IO + job1))
        log1.onEngine(
            listOf(
                SmsActivity("m1", SmsActivity.Kind.Sending, "+251911234567", 0, 1, null, now),
                SmsActivity("m1", SmsActivity.Kind.Sent, "+251911234567", 0, 1, null, now),
                SmsActivity("in1", SmsActivity.Kind.Received, "MyBank", 1, 1, null, now + 1),
                SmsActivity("m2", SmsActivity.Kind.Failed, "+251922222222", null, 1, "EXPIRED", now + 2),
            ),
        )
        withTimeout(5_000) { while (log1.state.value.items.firstOrNull()?.id != "m2") delay(10) }
        job1.cancelAndJoin()

        val job2 = Job()
        val log2 = ActivityLog.create(file, CoroutineScope(Dispatchers.IO + job2))
        withTimeout(5_000) { while (log2.state.value.items.size < 3) delay(10) }
        val s = log2.state.value
        assertEquals(listOf("m2", "in1", "m1"), s.items.map { it.id })
        assertEquals(ActivityKind.Sent, s.items.last().kind)
        assertEquals("EXPIRED", s.items.first().errorCode)
        assertEquals(1, s.sent)
        assertEquals(1, s.received)
        job2.cancelAndJoin()
    }
}
