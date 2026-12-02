package app.tabunugoku.koepocket

import app.tabunugoku.koepocket.data.KoeKoeApi
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.concurrent.TimeUnit

class AudioClientTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()

    @Before fun start() = server.start()
    @After fun stop() = server.shutdown()

    @Test fun audioClientHasNoHttpCacheWhileApiClientHasOne() {
        val api = KoeKoeApi(tmp.newFolder())
        assertNull(api.audioClient.cache)
        assertTrue(api.client.cache != null)
    }

    @Test fun audioClientRefusesUntrustedHostWithoutSendingARequest() {
        val api = KoeKoeApi(tmp.newFolder())
        val request = Request.Builder().url(server.url("/a.mp3")).build()
        val e = runCatching { api.audioClient.newCall(request).execute().use { } }.exceptionOrNull()
        assertTrue(e is IOException)
        assertTrue(e?.message?.contains("untrusted audio host") == true)
        assertEquals(0, server.requestCount)
    }

    @Test fun audioClientAllowsTrustedHostWithoutCaching() {
        server.enqueue(MockResponse().setBody("audio").addHeader("Cache-Control", "max-age=3600"))
        server.enqueue(MockResponse().setBody("audio").addHeader("Cache-Control", "max-age=3600"))
        val api = KoeKoeApi(tmp.newFolder(), isTrustedAudioUrl = { it.startsWith(server.url("/").toString()) })
        val url = server.url("/a.mp3")
        repeat(2) {
            api.audioClient.newCall(Request.Builder().url(url).build()).execute().use { res ->
                assertEquals(200, res.code)
                assertEquals("audio", res.body.string())
            }
        }
        // キャッシュされないので、2回ともサーバーに届く
        assertEquals(2, server.requestCount)
    }

    @Test fun audioClientBlocksRedirectFromTrustedToUntrustedHost() {
        val trustedServer = server
        val untrustedServer = MockWebServer()
        untrustedServer.start()
        try {
            untrustedServer.enqueue(MockResponse().setBody("evil"))
            trustedServer.enqueue(
                MockResponse().setResponseCode(302).addHeader("Location", untrustedServer.url("/evil.mp3").toString()),
            )
            val api = KoeKoeApi(tmp.newFolder(), isTrustedAudioUrl = { it.startsWith(trustedServer.url("/").toString()) })
            val request = Request.Builder().url(trustedServer.url("/a.mp3")).build()
            val e = runCatching { api.audioClient.newCall(request).execute().use { } }.exceptionOrNull()
            assertTrue(e is IOException)
            assertTrue(e?.message?.contains("untrusted audio host") == true)
            // 起点 (trustedServer) には1回だけ届き、遷移先 (untrustedServer) には届かない
            assertEquals(1, trustedServer.requestCount)
            val first = trustedServer.takeRequest(1, TimeUnit.SECONDS)
            assertEquals("/a.mp3", first?.path)
            assertEquals(0, untrustedServer.requestCount)
        } finally {
            untrustedServer.shutdown()
        }
    }

    @Test fun apiClientStillReachesTheTestServer() {
        server.enqueue(MockResponse().setBody("ok"))
        val api = KoeKoeApi(tmp.newFolder())
        api.client.newCall(Request.Builder().url(server.url("/")).build()).execute().use { assertEquals(200, it.code) }
    }
}
