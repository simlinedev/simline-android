package dev.simline.app.link

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ServerCheckTest {
    private val server = MockWebServer()

    @Before fun setUp() = server.start()
    @After fun tearDown() = server.close()

    private fun origin() = server.url("/").toString().trimEnd('/')
    private fun answer(code: Int, body: String) = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun `a Simline server answers GET health with ok and its app policy`() {
        answer(200, """{"ok":true,"app":{"android":{"latestVersionCode":203},"macos":{}}}""")
        assertEquals(ServerCheck.Result.Ok, ServerCheck().check(origin()))
        assertEquals("/health", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `another web server is not a Simline server`() {
        answer(200, "<html>hello</html>")
        assertEquals(ServerCheck.Result.NotSimline, ServerCheck().check(origin()))
        answer(200, """{"ok":true}""")
        assertEquals(ServerCheck.Result.NotSimline, ServerCheck().check(origin()))
        answer(404, """{"error":"not_found"}""")
        assertEquals(ServerCheck.Result.NotSimline, ServerCheck().check(origin()))
    }

    @Test
    fun `no server is unreachable`() {
        val gone = origin()
        server.close()
        assertTrue(ServerCheck().check(gone) is ServerCheck.Result.Unreachable)
    }
}
