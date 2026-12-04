package dev.simline.app.link

import dev.simline.app.link.ServerUrl.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerUrlTest {

    private fun release(input: String) = ServerUrl.parse(input, allowLocalHttp = false)
    private fun debug(input: String) = ServerUrl.parse(input, allowLocalHttp = true)

    @Test
    fun `https addresses become origins`() {
        assertEquals(Result.Ok("https://sms.example.com"), release("https://sms.example.com"))
        assertEquals(Result.Ok("https://sms.example.com"), release("  HTTPS://SMS.Example.com/  "))
        assertEquals(Result.Ok("https://sms.example.com:8443"), release("https://sms.example.com:8443"))
        assertEquals(Result.Ok("https://sms.example.com"), release("https://sms.example.com:443"))
        assertEquals(Result.Ok("https://simline.me.workers.dev"), release("simline.me.workers.dev")) // https assumed
        assertEquals(Result.Ok("https://192.168.1.20"), release("https://192.168.1.20"))
    }

    @Test
    fun `release builds refuse plain http, even on the local network`() {
        assertEquals(Result.NeedsHttps, release("http://sms.example.com"))
        assertEquals(Result.NeedsHttps, release("http://localhost:8787"))
        assertEquals(Result.NeedsHttps, release("http://10.0.2.2:8787"))
        assertEquals(Result.NeedsHttps, release("http://192.168.1.20:8787"))
    }

    @Test
    fun `debug builds allow plain http to this machine and private networks only`() {
        assertEquals(Result.Ok("http://localhost:8787"), debug("http://localhost:8787"))
        assertEquals(Result.Ok("http://10.0.2.2:8787"), debug("http://10.0.2.2:8787"))
        assertEquals(Result.Ok("http://127.0.0.1:8787"), debug("http://127.0.0.1:8787"))
        assertEquals(Result.Ok("http://192.168.1.20:8787"), debug("http://192.168.1.20:8787"))
        assertEquals(Result.Ok("http://172.20.0.5"), debug("http://172.20.0.5"))
        assertEquals(Result.Ok("http://10.1.2.3"), debug("http://10.1.2.3"))
        assertEquals(Result.NeedsHttps, debug("http://sms.example.com"))
        assertEquals(Result.NeedsHttps, debug("http://172.32.0.5"))
        assertEquals(Result.NeedsHttps, debug("http://8.8.8.8"))
        assertEquals(Result.Ok("https://sms.example.com"), debug("https://sms.example.com"))
    }

    @Test
    fun `anything that isn't a bare server address is refused`() {
        assertEquals(Result.Empty, release("   "))
        for (input in listOf(
            "ftp://sms.example.com",
            "https://sms.example.com/v1",
            "https://sms.example.com/?x=1",
            "https://sms.example.com#top",
            "https://user:pw@sms.example.com",
            "https://",
            "https://sms example.com",
            "intranet", // no dot: not a public host name
            "simline://pair?code=KQ74XM",
        )) {
            assertEquals(input, Result.Invalid, release(input))
        }
    }

    @Test
    fun `local hosts`() {
        for (host in listOf("localhost", "127.0.0.1", "10.0.2.2", "10.0.0.1", "172.16.0.1", "172.31.255.255", "192.168.0.10", "[::1]")) {
            assertTrue(host, ServerUrl.isLocal(host))
        }
        for (host in listOf("example.com", "172.15.0.1", "172.32.0.1", "192.169.0.1", "11.0.0.1", "256.1.1.1", "10.0.2")) {
            assertFalse(host, ServerUrl.isLocal(host))
        }
    }
}
