package app.tabunugoku.koepocket

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.tabunugoku.koepocket.data.KoeKoeApi
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * Media3 の OkHttpDataSource (1.5.1) と OkHttp (5.5.1) の結合動作を、
 * 実際の TLS (HTTPS) のループバック上のサーバーに対して確かめる。
 * 平文 HTTP は使わない (AndroidManifest の usesCleartextTraffic="false" のまま動かすため)。
 * 証明書はテストごとにメモリ上で作る自己署名のもので、テスト用の依存は okhttp-tls のみ。
 */
@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class OkHttpDataSourceTest {
    @get:Rule val tmp = TemporaryFolder()

    /** テスト用の証明書一式。サーバーは [serverCertificates] 、クライアントは [clientCertificates] で使う。 */
    private val serverCertificates: HandshakeCertificates
    private val clientCertificates: HandshakeCertificates

    init {
        val held = HeldCertificate.Builder()
            .commonName("127.0.0.1")
            .addSubjectAlternativeName("127.0.0.1")
            .build()
        serverCertificates = HandshakeCertificates.Builder().heldCertificate(held).build()
        clientCertificates = HandshakeCertificates.Builder().addTrustedCertificate(held.certificate).build()
    }

    /** テスト用の TLS 設定を付けたクライアント。 */
    private fun testClient(base: OkHttpClient = OkHttpClient()): OkHttpClient =
        base.newBuilder()
            .sslSocketFactory(clientCertificates.sslSocketFactory(), clientCertificates.trustManager)
            .build()

    private fun factory() = OkHttpDataSource.Factory(testClient())

    private fun newServer(respond: (String, Map<String, String>) -> LocalResponse) =
        LocalHttpsServer(serverCertificates, respond)

    @Test fun readsFullBodyAndCloses() {
        val body = ByteArray(64) { (it * 3).toByte() }
        newServer { _, _ -> LocalResponse("200 OK", emptyMap(), body) }.use { server ->
            val ds = factory().createDataSource()
            try {
                val length = ds.open(DataSpec(Uri.parse(server.uri)))
                assertEquals(64L, length)
                assertArrayEquals(body, ds.readFully())
            } finally {
                ds.close()
            }
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun readsRangeRequestWith206() {
        val body = ByteArray(64) { it.toByte() }
        newServer { _, headers ->
            if (headers["range"] == "bytes=10-29") {
                LocalResponse(
                    "206 Partial Content",
                    mapOf("Content-Range" to "bytes 10-29/64", "Content-Type" to "application/octet-stream"),
                    body.copyOfRange(10, 30),
                )
            } else {
                LocalResponse("200 OK", emptyMap(), body)
            }
        }.use { server ->
            val spec = DataSpec.Builder().setUri(Uri.parse(server.uri)).setPosition(10).setLength(20).build()
            val ds = factory().createDataSource()
            try {
                assertEquals(20L, ds.open(spec))
                assertArrayEquals(body.copyOfRange(10, 30), ds.readFully())
            } finally {
                ds.close()
            }
            assertEquals("bytes=10-29", server.requestHeaders.single()["range"])
        }
    }

    @Test fun handlesEmptyResponseAndClosesCleanly() {
        newServer { _, _ -> LocalResponse("200 OK", mapOf("Content-Type" to "audio/mpeg"), ByteArray(0)) }.use { server ->
            val ds = factory().createDataSource()
            try {
                ds.open(DataSpec(Uri.parse(server.uri)))
                assertEquals(C.RESULT_END_OF_INPUT, ds.read(ByteArray(16), 0, 16))
            } finally {
                ds.close()
            }
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun audioClientRejectsUntrustedHostViaOkHttpDataSource() {
        // 既定の判定では、ループバックのアドレスは信頼できる音声の取得先ではない
        val api = KoeKoeApi(tmp.newFolder())
        val audioClient = testClient(api.audioClient)
        newServer { _, _ -> LocalResponse("200 OK", emptyMap(), "ok".toByteArray()) }.use { server ->
            val ds: DataSource = OkHttpDataSource.Factory(audioClient).createDataSource()
            try {
                val e = assertThrows(HttpDataSource.HttpDataSourceException::class.java) {
                    ds.open(DataSpec(Uri.parse(server.uri)))
                }
                val causes = generateSequence<Throwable>(e) { it.cause }.toList()
                assertTrue(causes.any { it is IOException && it.message?.contains("untrusted audio host") == true })
            } finally {
                ds.close()
            }
            assertEquals(0, server.requestCount)
        }
    }

    @Test fun audioClientBlocksRedirectViaOkHttpDataSource() {
        newServer { _, _ -> LocalResponse("200 OK", emptyMap(), "evil".toByteArray()) }.use { untrustedServer ->
            newServer { _, _ ->
                LocalResponse("302 Found", mapOf("Location" to untrustedServer.uri), ByteArray(0))
            }.use { trustedServer ->
                val api = KoeKoeApi(
                    tmp.newFolder(),
                    isTrustedAudioUrl = { it.startsWith(trustedServer.baseUrl) },
                )
                val audioClient = testClient(api.audioClient)
                val ds: DataSource = OkHttpDataSource.Factory(audioClient).createDataSource()
                try {
                    val e = assertThrows(HttpDataSource.HttpDataSourceException::class.java) {
                        ds.open(DataSpec(Uri.parse(trustedServer.uri)))
                    }
                    val causes = generateSequence<Throwable>(e) { it.cause }.toList()
                    assertTrue(causes.any { it is IOException && it.message?.contains("untrusted audio host") == true })
                } finally {
                    ds.close()
                }
                // 起点 (trustedServer) には1回だけ届き、遷移先 (untrustedServer) には届かない
                assertEquals(1, trustedServer.requestCount)
                assertTrue(trustedServer.requestLines.single().startsWith("GET /audio.mp3 "))
                assertEquals(0, untrustedServer.requestCount)
            }
        }
    }

    private fun DataSource.readFully(): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16)
        while (true) {
            val n = read(buf, 0, buf.size)
            if (n == C.RESULT_END_OF_INPUT) return out.toByteArray()
            out.write(buf, 0, n)
        }
    }
}

private class LocalResponse(
    val status: String,
    val headers: Map<String, String>,
    val body: ByteArray,
)

/**
 * 1接続1リクエストの最小限の HTTPS サーバー (自己署名証明書、127.0.0.1 のみ)。
 * 応答のあとは必ず接続を閉じる。[use] で閉じると、待受ソケット・処理中の接続・ワーカースレッドを片付ける。
 */
private class LocalHttpsServer(
    certificates: HandshakeCertificates,
    private val respond: (requestLine: String, headers: Map<String, String>) -> LocalResponse,
) : Closeable {
    // accept() は close() で解除するため、待受ソケット自体にはタイムアウトを付けない
    private val socket: ServerSocket = certificates.sslContext().serverSocketFactory
        .createServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val activeClient = AtomicReference<Socket?>(null)
    val baseUrl: String = "https://127.0.0.1:${socket.localPort}/"
    val uri: String = baseUrl + "audio.mp3"
    val requestLines = CopyOnWriteArrayList<String>()
    val requestHeaders = CopyOnWriteArrayList<Map<String, String>>()
    val requestCount: Int get() = requestLines.size

    private val worker = thread(name = "local-https-server", isDaemon = true) {
        while (!socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (e: IOException) {
                return@thread
            }
            activeClient.set(client)
            try {
                // close() と競合して閉じられていた場合に備え、確認してから処理する
                if (!socket.isClosed) serve(client)
            } finally {
                activeClient.set(null)
                client.close()
            }
        }
    }

    private fun serve(client: Socket) {
        client.soTimeout = TIMEOUT_MS
        try {
            // 最初の読み取りで TLS ハンドシェイクが行われる
            val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.ISO_8859_1))
            val requestLine = reader.readLine() ?: return
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
            }
            requestLines.add(requestLine)
            requestHeaders.add(headers)

            val reply = respond(requestLine, headers)
            val head = buildString {
                append("HTTP/1.1 ").append(reply.status).append("\r\n")
                reply.headers.forEach { (k, v) -> append(k).append(": ").append(v).append("\r\n") }
                append("Content-Length: ").append(reply.body.size).append("\r\n")
                append("Connection: close\r\n\r\n")
            }
            client.getOutputStream().apply {
                write(head.toByteArray(Charsets.ISO_8859_1))
                write(reply.body)
                flush()
            }
        } catch (_: IOException) {
            // TLS の失敗や、クライアントが途中で切った場合はそのまま終わる
        }
    }

    override fun close() {
        socket.close()
        // 処理中の接続があれば閉じて、待受スレッドが読み取りで止まらないようにする
        runCatching { activeClient.getAndSet(null)?.close() }
        worker.join(TIMEOUT_MS.toLong())
    }

    private companion object {
        const val TIMEOUT_MS = 5_000
    }
}
