package app.tabunugoku.koepocket

import app.tabunugoku.koepocket.data.KoeKoeApi
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.BufferedSink
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class AudioClientTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private val other = MockWebServer()

    @Before fun start() {
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        other.start(InetAddress.getByName("127.0.0.1"), 0)
    }

    @After fun stop() {
        server.shutdown()
        other.shutdown()
    }

    /** テスト用の「信頼するホスト」。[servers] の先頭どおりのオリジンだけを信頼する。 */
    private fun api(vararg servers: MockWebServer) = KoeKoeApi(
        tmp.newFolder(),
        isTrustedAudioUrl = { url -> servers.any { url.startsWith(base(it)) } },
    )

    private fun base(s: MockWebServer) = "http://127.0.0.1:${s.port}/"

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

    @Test fun untrustedHostIsRefusedBeforeAnyTcpConnection() {
        ConnectionCounter().use { counter ->
            val api = KoeKoeApi(tmp.newFolder())
            val request = Request.Builder().url("http://127.0.0.1:${counter.port}/a.mp3").build()
            val e = runCatching { api.audioClient.newCall(request).execute() }.exceptionOrNull()
            assertTrue(e is IOException)
            assertEquals("untrusted audio host", e?.message)
            Thread.sleep(200) // 接続が起きていれば、この間に accept される
            assertEquals(0, counter.accepted())
        }
    }

    @Test fun apiClientStillReachesTheTestServer() {
        server.enqueue(MockResponse().setBody("ok"))
        val api = KoeKoeApi(tmp.newFolder())
        api.client.newCall(Request.Builder().url(server.url("/")).build()).execute().use { assertEquals(200, it.code) }
    }

    @Test fun trustedRedirectsRelativeAndAbsoluteKeepTheRangeHeader() {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/b.mp3"))
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", base(server) + "c.mp3"))
        server.enqueue(MockResponse().setBody("AUDIO"))
        api(server).audioClient.newCall(
            Request.Builder().url(base(server) + "a.mp3").header("Range", "bytes=10-").build(),
        ).execute().use {
            assertEquals(200, it.code)
            assertEquals("AUDIO", it.body.string())
        }
        assertEquals(3, server.requestCount)
        for (path in listOf("/a.mp3", "/b.mp3", "/c.mp3")) {
            val r = server.takeRequest()
            assertEquals(path, r.path)
            assertEquals("bytes=10-", r.getHeader("Range"))
        }
    }

    @Test fun redirectToUntrustedHostIsRefusedBeforeConnecting() {
        ConnectionCounter().use { counter ->
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "http://127.0.0.1:${counter.port}/x.mp3"))
            val e = runCatching {
                api(server).audioClient.newCall(Request.Builder().url(base(server) + "a.mp3").build()).execute()
            }.exceptionOrNull()
            assertTrue(e is IOException)
            assertEquals("untrusted audio host", e?.message)
            Thread.sleep(200)
            assertEquals(0, counter.accepted())
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun tooManyRedirectsFailAfterFive() {
        repeat(7) { server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/loop.mp3")) }
        val e = runCatching {
            api(server).audioClient.newCall(Request.Builder().url(base(server) + "a.mp3").build()).execute()
        }.exceptionOrNull()
        assertTrue(e is IOException)
        assertEquals("too many redirects", e?.message)
        assertEquals(6, server.requestCount) // 最初の 1 回 + 上限の 5 回
    }

    @Test fun crossOriginRedirectDropsAuthorizationAndCookieButKeepsRange() {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", base(other) + "x.mp3"))
        other.enqueue(MockResponse().setBody("AUDIO"))
        api(server, other).audioClient.newCall(
            Request.Builder().url(base(server) + "a.mp3")
                .header("Authorization", "Bearer token")
                .header("Cookie", "k=v")
                .header("Range", "bytes=5-")
                .build(),
        ).execute().use { assertEquals("AUDIO", it.body.string()) }
        val r = other.takeRequest()
        assertNull(r.getHeader("Authorization"))
        assertNull(r.getHeader("Cookie"))
        assertEquals("bytes=5-", r.getHeader("Range"))
    }

    @Test fun seeOtherTurnsPostIntoGetWithoutBody() {
        server.enqueue(MockResponse().setResponseCode(303).setHeader("Location", "/b.mp3"))
        server.enqueue(MockResponse().setBody("AUDIO"))
        api(server).audioClient.newCall(
            Request.Builder().url(base(server) + "a.mp3").post("payload".toRequestBody()).build(),
        ).execute().use { assertEquals("AUDIO", it.body.string()) }
        val first = server.takeRequest()
        val second = server.takeRequest()
        assertEquals("POST", first.method)
        assertEquals("GET", second.method)
        assertEquals(0L, second.bodySize)
    }

    @Test fun seeOtherDropsTransferEncodingHeaderWhenBecomingGet() {
        server.enqueue(MockResponse().setResponseCode(303).setHeader("Location", "/b.mp3"))
        server.enqueue(MockResponse().setBody("AUDIO"))
        api(server).audioClient.newCall(
            Request.Builder().url(base(server) + "a.mp3")
                .header("Transfer-Encoding", "chunked")
                .post("payload".toRequestBody())
                .build(),
        ).execute().use { assertEquals("AUDIO", it.body.string()) }
        server.takeRequest()
        val second = server.takeRequest()
        assertEquals("GET", second.method)
        assertNull(second.getHeader("Transfer-Encoding"))
    }

    @Test fun redirectWithNonEmptyBodyFollowsAndReportsTheFinalUrl() {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/b.mp3").setBody("moved somewhere else"))
        server.enqueue(MockResponse().setBody("AUDIO"))
        api(server).audioClient.newCall(Request.Builder().url(base(server) + "a.mp3").build()).execute().use {
            assertEquals(200, it.code)
            assertEquals("AUDIO", it.body.string())
            assertEquals(base(server) + "b.mp3", it.request.url.toString())
        }
        assertEquals(2, server.requestCount)
    }

    @Test fun temporaryRedirectDoesNotReplayOneShotBody() {
        server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", "/b.mp3"))
        server.enqueue(MockResponse().setBody("AUDIO"))
        val oneShot = object : RequestBody() {
            override fun contentType() = null
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) {
                sink.writeUtf8("payload")
            }
        }
        api(server).audioClient.newCall(
            Request.Builder().url(base(server) + "a.mp3").post(oneShot).build(),
        ).execute().use { assertEquals(307, it.code) }
        assertEquals(1, server.requestCount)
    }

    /** 接続が来たら数えるだけで、何も返さない TCP 待ち受け口。 */
    private class ConnectionCounter : Closeable {
        private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        private val count = AtomicInteger(0)
        val port: Int get() = socket.localPort

        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) {
                    try {
                        socket.accept().close()
                        count.incrementAndGet()
                    } catch (e: IOException) {
                        // 閉じたときに発生する
                    }
                }
            }
        }

        fun accepted(): Int = count.get()
        override fun close() = socket.close()
    }
}
