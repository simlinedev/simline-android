package dev.simline.app.sms

import android.content.Context
import dev.simline.app.link.ServerFrame
import dev.simline.app.link.Sim
import dev.simline.app.link.SimConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** `config.sims` handling: persistence, the SIM_DISABLED safety net, Android 8–9 defaults. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SimSettingsTest {

    private lateinit var context: Context
    private val support = SimConfig(0, "Support line", "+12125550142", sendingEnabled = true, isDefaultSender = true)
    private val personalOff = SimConfig(1, "Personal", null, sendingEnabled = false, isDefaultSender = false)

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("simline_sims", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `settings persist across restarts and clear on unpair`() {
        val settings = SimSettings.create(context)
        assertNull(settings.sims.value)
        settings.apply(listOf(personalOff, support))

        val reloaded = SimSettings.create(context)
        assertEquals(listOf(support, personalOff), reloaded.sims.value) // sorted by slot
        assertEquals(support, reloaded.defaultSender())
        assertTrue(reloaded.isSendingDisabled(1))
        assertFalse(reloaded.isSendingDisabled(0))
        assertFalse(reloaded.isSendingDisabled(5)) // unknown slot: not blocked
        assertFalse(reloaded.isSendingDisabled(null))

        reloaded.clear()
        assertNull(SimSettings.create(context).sims.value)
    }

    @Test
    fun `corrupt stored settings are ignored`() {
        context.getSharedPreferences("simline_sims", Context.MODE_PRIVATE).edit().putString("sim_config_v1", "{nope").commit()
        assertNull(SimSettings.create(context).sims.value)
    }

    @Test
    fun `resolver reports subscription ids and checks the target SIM`() {
        val settings = SimSettings.create(context).apply { apply(listOf(support, personalOff)) }
        val resolver = TelephonySimResolver(FakeFacts(sdkInt = 34), settings)
        assertEquals(listOf(Sim(0, "Carrier 0", true, 11), Sim(1, "Carrier 1", false, 22)), resolver.sims())
        assertTrue(resolver.isSendingDisabled(resolver.resolve(1)!!))
        assertFalse(resolver.isSendingDisabled(resolver.resolve(0)!!))
        assertFalse(resolver.isSendingDisabled(resolver.resolve(null)!!))
    }

    @Test
    fun `on Android 8-9 the default SIM's setting applies to sends without a slot`() {
        val settings = SimSettings.create(context).apply { apply(listOf(SimConfig(0, sendingEnabled = false, isDefaultSender = true))) }
        val resolver = TelephonySimResolver(FakeFacts(sdkInt = 28, modems = 1), settings)
        assertEquals(listOf(Sim(0, "Carrier 0", true)), resolver.sims()) // no subscription id below API 29
        val target = resolver.resolve(null)!!
        assertTrue(resolver.isSendingDisabled(target))
    }

    @Test
    fun `engine applies config sims, then refuses sends to a disabled SIM with SIM_DISABLED`() = runBlocking {
        val settings = SimSettings.create(context)
        val radio = FakeRadio()
        val frames = mutableListOf<dev.simline.app.link.DeviceFrame>()
        val h = Harness(radio = radio)
        val engine = SmsEngine(
            store = FakeDisk(),
            radio = radio,
            sims = TelephonySimResolver(FakeFacts(sdkInt = 34), settings),
            link = { { f -> synchronized(frames) { frames += f }; true } },
            clock = { h.now },
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            engine.start(scope)
            engine.submit(ServerFrame.Config(20, 60, sims = listOf(support, personalOff)))
            engine.submit(h.send("msg_off", simSlot = 1))
            engine.submit(h.send("msg_on", simSlot = 0))
            withTimeout(5_000) {
                while (synchronized(frames) { frames.filterIsInstance<dev.simline.app.link.DeviceFrame.Status>().none { it.id == "msg_off" } }) {
                    delay(10)
                }
            }
            val failed = synchronized(frames) { frames.filterIsInstance<dev.simline.app.link.DeviceFrame.Status>().first { it.id == "msg_off" } }
            assertEquals("failed", failed.state)
            assertEquals(SmsErrors.SIM_DISABLED, failed.errorCode)
            assertEquals(listOf(support, personalOff), settings.sims.value)
            withTimeout(5_000) { while (radio.sends.none { it.id == "msg_on" }) delay(10) }
            assertTrue(radio.sends.none { it.id == "msg_off" })
        } finally {
            scope.cancel()
        }
    }

    /** Dual-SIM phone: slot 0 → sub 11 (default), slot 1 → sub 22. */
    private class FakeFacts(override val sdkInt: Int, private val modems: Int = 2) : TelephonyFacts {
        override fun modemCount() = modems
        override fun subscriptionIdForSlot(slot: Int): Int? = if (sdkInt >= 29) listOf(11, 22).getOrNull(slot) else null
        override fun slotForSubscription(subscriptionId: Int): Int? = if (sdkInt >= 29) listOf(11, 22).indexOf(subscriptionId).takeIf { it >= 0 } else null
        override fun defaultSmsSubscriptionId(): Int? = 11
        override fun isSimReady(slot: Int) = slot < modems
        override fun carrierName(subscriptionId: Int?) = "Carrier ${if (subscriptionId == 22) 1 else 0}"
    }
}
