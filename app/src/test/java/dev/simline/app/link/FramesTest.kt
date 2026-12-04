package dev.simline.app.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kotlin side of the protocol round-trip (the server's src/protocol/src/index.test.ts mirrors these). */
class FramesTest {

    /** The server requires `protocolVersion`; kotlinx skips defaults unless @EncodeDefault. */
    @Test
    fun helloAlwaysCarriesProtocolVersion() {
        val json = DeviceFrame.Hello(
            appVersionCode = 202,
            sims = listOf(Sim(slot = 0, carrier = "Carrier", isDefault = true)),
            battery = Battery(level = 50, charging = false),
            network = "wifi",
        ).encode()
        assertTrue(json, json.contains("\"protocolVersion\":$PROTOCOL_VERSION"))
        // Tells the server this build answers check-in pushes.
        assertTrue(json, json.contains("\"checkins\":true"))
        assertFalse(json, json.contains("\"platform\""))
        assertFalse(json, json.contains("\"capabilities\""))
    }


    @Test
    fun `config with per-SIM settings decodes`() {
        val frame = decodeServerFrame(
            """{"type":"config","sendRatePerMinute":20,"heartbeatSeconds":60,"sims":[
              {"slot":0,"label":"Support line","phoneNumber":"+12125550142","sendingEnabled":true,"isDefaultSender":true},
              {"slot":1,"sendingEnabled":false,"isDefaultSender":false}]}""",
        )
        assertEquals(
            ServerFrame.Config(
                sendRatePerMinute = 20,
                heartbeatSeconds = 60,
                sims = listOf(
                    SimConfig(0, "Support line", "+12125550142", sendingEnabled = true, isDefaultSender = true),
                    SimConfig(1, null, null, sendingEnabled = false, isDefaultSender = false),
                ),
            ),
            frame,
        )
    }

    @Test
    fun `config from an older server has no sims`() {
        val frame = decodeServerFrame("""{"type":"config","sendRatePerMinute":20,"heartbeatSeconds":60}""") as ServerFrame.Config
        assertNull(frame.sims)
        assertNull(frame.inboundFilters)
    }

    /**, matches the the server's src/protocol round-trip test. */
    @Test
    fun `config with inbound filters decodes`() {
        val frame = decodeServerFrame(
            """{"type":"config","sendRatePerMinute":20,"heartbeatSeconds":60,"inboundFilters":{"simSlots":[0],"blockOneTimeCodes":true,
              "rules":[{"id":"r1","action":"block","match":"sender","value":"MyBank"},{"id":"r2","action":"allow","match":"senderPrefix","value":"+2519"}],
              "updatedAt":1790000000000,"futureField":1}}""",
        ) as ServerFrame.Config
        assertEquals(
            InboundFilters(
                simSlots = listOf(0),
                blockOneTimeCodes = true,
                rules = listOf(
                    InboundFilterRule("r1", "block", "sender", "MyBank"),
                    InboundFilterRule("r2", "allow", "senderPrefix", "+2519"),
                ),
                updatedAt = 1_790_000_000_000,
            ),
            frame.inboundFilters,
        )
    }

    @Test
    fun `unknown keys in SIM settings are ignored (newer servers)`() {
        val frame = decodeServerFrame(
            """{"type":"config","sendRatePerMinute":20,"heartbeatSeconds":60,"sims":[{"slot":0,"sendingEnabled":true,"isDefaultSender":true,"color":"green"}]}""",
        ) as ServerFrame.Config
        assertEquals(0, frame.sims?.single()?.slot)
    }

    @Test
    fun `hello carries subscription ids and omits them when unknown`() {
        val hello = DeviceFrame.Hello(
            appVersionCode = 2,
            sims = listOf(Sim(0, "Verizon", isDefault = true, subscriptionId = 3), Sim(1, "T-Mobile", isDefault = false)),
            battery = Battery(50, false),
            network = "lte",
        ).encode()
        assertTrue(hello.contains(""""slot":0,"carrier":"Verizon","isDefault":true,"subscriptionId":3"""))
        assertTrue(hello.contains(""""slot":1,"carrier":"T-Mobile","isDefault":false}"""))
        assertFalse(hello.contains("null"))
    }

    @Test
    fun `the Android hello leaves out platform and capabilities (the server defaults to Android)`() {
        val hello = DeviceFrame.Hello(appVersionCode = 2, sims = emptyList(), battery = Battery(50, false), network = "wifi").encode()
        assertFalse(hello.contains("platform"))
        assertFalse(hello.contains("capabilities"))
    }

    @Test
    fun `a Mac hello with capabilities round-trips (mirrors the TypeScript test)`() {
        val hello = DeviceFrame.Hello(
            appVersionCode = 1,
            sims = emptyList(),
            battery = Battery(80, true),
            network = "wifi",
            platform = "macos",
            capabilities = Capabilities(deliveryReports = false, channels = listOf(CHANNEL_SMS, CHANNEL_IMESSAGE)),
        )
        val json = hello.encode()
        assertTrue(json.contains(""""platform":"macos","capabilities":{"deliveryReports":false,"channels":["sms","imessage"]}"""))
        assertEquals(hello, ProtocolJson.decodeFromString(DeviceFrame.serializer(), json))
        assertEquals(Capabilities(true, listOf("sms")), Capabilities.ANDROID)
    }

    @Test
    fun `send frames decode with and without a channel`() {
        val plain = decodeServerFrame(
            """{"type":"send","id":"msg_1","to":"+15550100142","body":"Hi","attempt":1,"expiresAt":"2026-11-27T10:00:00Z"}""",
        ) as ServerFrame.Send
        assertNull(plain.channel)
        val imessage = decodeServerFrame(
            """{"type":"send","id":"msg_2","to":"+15550100142","body":"Hi","attempt":1,"expiresAt":"2026-11-27T10:00:00Z","channel":"sms_or_imessage"}""",
        ) as ServerFrame.Send
        assertEquals(CHANNEL_SMS_OR_IMESSAGE, imessage.channel)
    }

    @Test
    fun `updateRequired and the config update prompt decode (issue 69, mirrors the TypeScript test)`() {
        val frame = decodeServerFrame(
            """{"type":"updateRequired","minVersionCode":202,"latestVersionCode":203,"updateUrl":"https://example.com/simline/update","fallbackUrl":"https://example.com/simline.apk","message":"0.2.1 and older drop messages."}""",
        )
        assertEquals(
            ServerFrame.UpdateRequired(202, 203, "https://example.com/simline/update", "https://example.com/simline.apk", "0.2.1 and older drop messages."),
            frame,
        )
        val minimal = decodeServerFrame("""{"type":"updateRequired","minVersionCode":202,"latestVersionCode":203,"updateUrl":"u"}""")
        assertEquals(ServerFrame.UpdateRequired(202, 203, "u"), minimal)

        val config = decodeServerFrame(
            """{"type":"config","sendRatePerMinute":20,"heartbeatSeconds":60,"latestVersionCode":203,"updateUrl":"u"}""",
        ) as ServerFrame.Config
        assertEquals(203, config.latestVersionCode)
        val older = decodeServerFrame("""{"type":"config","sendRatePerMinute":20,"heartbeatSeconds":60}""") as ServerFrame.Config
        assertNull(older.latestVersionCode)
        assertEquals(4003, CLOSE_UPDATE_REQUIRED)
    }

    @Test
    fun `inbound carries a channel only when set`() {
        val sms = DeviceFrame.Inbound("in_1", "+15550100142", "Hi", simSlot = 0, receivedAt = "2026-11-27T10:00:00Z").encode()
        assertFalse(sms.contains("channel"))
        val imessage = DeviceFrame.Inbound("in_2", "+15550100142", "Hi", receivedAt = "2026-11-27T10:00:00Z", channel = CHANNEL_IMESSAGE)
        assertTrue(imessage.encode().contains(""""channel":"imessage""""))
        assertEquals(imessage, ProtocolJson.decodeFromString(DeviceFrame.serializer(), imessage.encode()))
    }
}
