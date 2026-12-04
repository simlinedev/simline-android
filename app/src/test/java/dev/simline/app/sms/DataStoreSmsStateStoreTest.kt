package dev.simline.app.sms

import dev.simline.app.link.DeviceFrame
import dev.simline.app.link.ServerFrame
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
import java.time.Instant

/** The real DataStore on a real file: what survives when the process dies. */
class DataStoreSmsStateStoreTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun send(id: String, now: Long) = ServerFrame.Send(
        id = id, to = "+251911234567", body = "x".repeat(25), attempt = 1,
        expiresAt = Instant.ofEpochMilli(now + 3_600_000).toString(),
    )

    @Test
    fun `engine state survives process death on a real DataStore file`() = runBlocking {
        val file = tmp.newFolder().resolve("sms_state.json")
        val radio = FakeRadio()
        val frames = mutableListOf<DeviceFrame>()
        val now = Harness.T0

        // Process 1: accept two messages (rate 1/min), hand one to the radio, get one inbound.
        val job1 = Job()
        val engine1 = SmsEngine(
            DataStoreSmsStateStore.create(file, CoroutineScope(Dispatchers.IO + job1)),
            radio, FakeSims(), link = { { f -> frames += f; true } }, clock = { now },
        )
        engine1.onConfig(1)
        engine1.onSend(send("msg_1", now))
        engine1.onSend(send("msg_2", now))
        engine1.pump()
        engine1.addInbound(InboundMessages.frame("+1555", listOf("hi"), now, 0, 11))
        job1.cancelAndJoin() // process dies

        // Process 2: force-stopped, so the radio dropped the callbacks.
        radio.forceStop()
        frames.clear()
        val engine2 = SmsEngine(
            DataStoreSmsStateStore.create(file, CoroutineScope(Dispatchers.IO + Job())),
            radio, FakeSims(), link = { { f -> frames += f; true } }, clock = { now + 60_000 },
        )
        engine2.pump()

        val s = engine2.snapshot
        assertEquals(1, s.sendRatePerMinute)
        assertEquals(OutboundPhase.DONE, s.outbound.getValue("msg_1").phase)
        assertEquals(SmsErrors.RADIO_RESULT_LOST, s.outbound.getValue("msg_1").errorCode)
        assertEquals(OutboundPhase.RADIO, s.outbound.getValue("msg_2").phase)
        assertEquals(listOf("msg_1", "msg_2"), radio.sends.map { it.id })
        assertEquals(1, s.inbound.size)
        assertEquals(listOf("msg_1" to "failed"), frames.filterIsInstance<DeviceFrame.Status>().map { it.id to it.state })
    }

    @Test
    fun `driver processes submitted frames in order and pumps`() = runBlocking {
        val file = tmp.newFolder().resolve("sms_state.json")
        val radio = FakeRadio()
        val frames = mutableListOf<DeviceFrame>()
        val job = Job()
        val scope = CoroutineScope(Dispatchers.IO + job)
        val engine = SmsEngine(
            DataStoreSmsStateStore.create(file, scope), radio, FakeSims(),
            link = { { f -> synchronized(frames) { frames += f }; true } },
        )
        engine.start(scope)
        val now = System.currentTimeMillis()
        engine.submit(ServerFrame.Config(sendRatePerMinute = 1, heartbeatSeconds = 60))
        engine.submit(send("msg_1", now))
        engine.submit(send("msg_2", now))
        engine.submit(ServerFrame.Cancel("msg_2"))

        withTimeout(10_000) {
            while (synchronized(frames) { frames.count { it is DeviceFrame.Status } } < 1 || radio.sends.isEmpty()) delay(10)
        }
        job.cancelAndJoin()

        assertEquals(listOf("msg_1"), radio.sends.map { it.id })
        val snapshot = synchronized(frames) { frames.toList() }
        assertEquals(listOf("msg_1", "msg_2"), snapshot.filterIsInstance<DeviceFrame.Ack>().map { it.id })
        assertEquals(SmsErrors.CANCELLED, snapshot.filterIsInstance<DeviceFrame.Status>().single().errorCode)
    }
}
