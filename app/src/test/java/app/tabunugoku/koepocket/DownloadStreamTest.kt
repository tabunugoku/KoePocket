package app.tabunugoku.koepocket

import app.tabunugoku.koepocket.data.FileStore
import app.tabunugoku.koepocket.data.downloadAudioToStream
import app.tabunugoku.koepocket.data.runDownloadTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.yield
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread

class DownloadStreamTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private val client = OkHttpClient()

    @Before fun start() = server.start()
    @After fun stop() = server.shutdown()

    private fun url() = server.url("/a.mp3").toString()

    @Test fun writesEveryByteAndReportsProgress() {
        val data = ByteArray(100_000) { (it % 251).toByte() }
        server.enqueue(MockResponse().setBody(Buffer().write(data)))
        val out = ByteArrayOutputStream()
        val progress = mutableListOf<Int>()
        val done = runBlocking { downloadAudioToStream(client, url(), out) { progress.add(it) } }
        assertEquals(data.size.toLong(), done)
        assertArrayEquals(data, out.toByteArray())
        assertTrue(progress.isNotEmpty())
        assertEquals(100, progress.last())
    }

    @Test fun emptyBodyIsAnErrorAndWritesNothing() {
        server.enqueue(MockResponse().setResponseCode(200).setBody(""))
        val out = ByteArrayOutputStream()
        val e = runCatching { runBlocking { downloadAudioToStream(client, url(), out) } }.exceptionOrNull()
        assertTrue("expected IllegalStateException but was $e", e is IllegalStateException)
        assertEquals("empty audio", e?.message)
        assertEquals(0, out.size())
    }

    @Test fun truncatedBodyIsAnError() {
        // Content-Length は 1000 だが、途中で切断される
        server.enqueue(
            MockResponse()
                .setBody(Buffer().write(ByteArray(1000)))
                .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY),
        )
        val out = ByteArrayOutputStream()
        val e = runCatching { runBlocking { downloadAudioToStream(client, url(), out) } }.exceptionOrNull()
        assertNotNull("a truncated download must fail", e)
        assertTrue("written ${out.size()} bytes", out.size() < 1000)
    }

    @Test fun partialContent206IsAnErrorEvenWhenTheLengthMatches() {
        server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 0-9/10").setBody("0123456789"))
        val out = ByteArrayOutputStream()
        val e = runCatching { runBlocking { downloadAudioToStream(client, url(), out) } }.exceptionOrNull()
        assertEquals("HTTP 206", e?.message)
        assertEquals(0, out.size())
    }

    @Test fun chunkedResponseDeliversEveryByte() {
        val data = "chunked-audio-".repeat(500)
        server.enqueue(MockResponse().setChunkedBody(data, 1000))
        val out = ByteArrayOutputStream()
        runBlocking { downloadAudioToStream(client, url(), out) }
        assertEquals(data, out.toString(Charsets.UTF_8.name()))
    }

    @Test fun gzipResponseIsDecodedToEveryByte() {
        val raw = ByteArray(50_000) { (it * 7 % 256).toByte() }
        val gz = ByteArrayOutputStream().also { bos -> GZIPOutputStream(bos).use { it.write(raw) } }.toByteArray()
        server.enqueue(MockResponse().setHeader("Content-Encoding", "gzip").setBody(Buffer().write(gz)))
        val out = ByteArrayOutputStream()
        runBlocking { downloadAudioToStream(client, url(), out) }
        assertArrayEquals(raw, out.toByteArray())
    }

    @Test fun cancellationStopsAPendingBodyReadQuickly() {
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { ss ->
            // 100 バイトだけ送り、そのあとは 1000 バイト目まで送らず待ち続ける
            val bodySent = CountDownLatch(1)
            thread(isDaemon = true) {
                try {
                    ss.accept().use { s ->
                        val o = s.getOutputStream()
                        o.write("HTTP/1.1 200 OK\r\nContent-Length: 1000\r\nConnection: close\r\n\r\n".toByteArray())
                        o.write(ByteArray(100))
                        o.flush()
                        bodySent.countDown()
                        Thread.sleep(30_000)
                    }
                } catch (_: Exception) {
                    // テスト終了時にソケットを閉じると例外になる
                }
            }
            runBlocking {
                val started = CompletableDeferred<Unit>()
                val outcome = CompletableDeferred<Throwable?>()
                val job = launch(Dispatchers.Default) {
                    outcome.complete(
                        runCatching {
                            downloadAudioToStream(client, "http://127.0.0.1:${ss.localPort}/a.mp3", ByteArrayOutputStream()) { started.complete(Unit) }
                        }.exceptionOrNull(),
                    )
                }
                // サーバーが 100 バイトを送り終えてから、最初の進捗 (= 読み込みでブロックする前) まで進んで止める
                assertTrue("server did not send the partial body", bodySent.await(5, TimeUnit.SECONDS))
                withTimeout(5_000) { started.await() }
                val t0 = System.nanoTime()
                job.cancelAndJoin()
                val elapsedMs = (System.nanoTime() - t0) / 1_000_000
                assertTrue("cancellation took ${elapsedMs}ms", elapsedMs < 2_000)
                assertTrue("expected CancellationException but was ${outcome.await()}", outcome.await() is CancellationException)
            }
        }
    }

    @Test fun cancellationStopsAPendingResponseHeaderQuickly() {
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { ss ->
            // 接続は受けるが、応答ヘッダを返さずに保留し続ける
            val accepted = CountDownLatch(1)
            thread(isDaemon = true) {
                try {
                    ss.accept().use { _ ->
                        accepted.countDown()
                        Thread.sleep(30_000)
                    }
                } catch (_: Exception) {
                    // テスト終了時にソケットを閉じると例外になる
                }
            }
            runBlocking {
                val outcome = CompletableDeferred<Throwable?>()
                val job = launch(Dispatchers.Default) {
                    outcome.complete(
                        runCatching {
                            downloadAudioToStream(client, "http://127.0.0.1:${ss.localPort}/a.mp3", ByteArrayOutputStream())
                        }.exceptionOrNull(),
                    )
                }
                assertTrue("server did not accept", accepted.await(5, TimeUnit.SECONDS))
                val t0 = System.nanoTime()
                job.cancelAndJoin()
                val elapsedMs = (System.nanoTime() - t0) / 1_000_000
                assertTrue("cancellation took ${elapsedMs}ms", elapsedMs < 2_000)
                assertTrue("expected CancellationException but was ${outcome.await()}", outcome.await() is CancellationException)
            }
        }
    }

    // ---- runDownloadTransaction: 実ファイル (アプリ専用フォルダ相当) + インメモリの DB 状態 ----

    /** 旧い保存 (OLD) が正式な名前で残っていて、DB がそれを指している状態。 */
    private class Fixture(val dir: File, withOldFile: Boolean = true) {
        val base = "1_title"
        val oldFile = File(dir, "$base.mp3")
        val oldPath: String = oldFile.absolutePath
        val db = mutableMapOf<Long, String>()
        var saves = 0
        init {
            if (withOldFile) {
                oldFile.writeText("OLD")
                db[1L] = oldPath
            }
        }
        fun target() = FileStore.appDirTarget(dir, base)
        fun names() = dir.listFiles()!!.map { it.name }.sorted()
    }

    private suspend fun suspendTransaction(
        f: Fixture,
        download: suspend (OutputStream) -> Unit,
        save: suspend (String) -> Unit = { f.db[1L] = it; f.saves++ },
    ): String = runDownloadTransaction(
        target = f.target(),
        download = download,
        loadOldPath = { f.db[1L] },
        saveToDb = save,
        deletePath = { File(it).delete() },
    )

    private fun transaction(
        f: Fixture,
        download: suspend (OutputStream) -> Unit,
        save: suspend (String) -> Unit = { f.db[1L] = it; f.saves++ },
    ): String = runBlocking { suspendTransaction(f, download, save) }

    @Test fun failedRedownloadKeepsTheOldFileAndRecord() {
        server.enqueue(MockResponse().setResponseCode(200).setBody(""))
        val f = Fixture(tmp.newFolder())
        val e = runCatching { transaction(f, download = { out -> downloadAudioToStream(client, url(), out) }) }.exceptionOrNull()
        assertEquals("empty audio", e?.message)
        assertEquals("OLD", f.oldFile.readText())
        assertEquals(f.oldPath, f.db[1L])
        assertEquals(listOf("1_title.mp3"), f.names())
    }

    @Test fun cancelAfterTheStreamIsClosedDiscardsTheStagedFile() {
        val f = Fixture(tmp.newFolder())
        val job = runBlocking {
            launch {
                suspendTransaction(f, download = { out ->
                    out.write("NEW".toByteArray())
                    // 書き終えて閉じる前にキャンセルされた、という状況を作る
                    currentCoroutineContext().job.cancel()
                })
            }.also { it.join() }
        }
        assertTrue(job.isCancelled)
        assertEquals("OLD", f.oldFile.readText())
        assertEquals(f.oldPath, f.db[1L])
        assertEquals(listOf("1_title.mp3"), f.names())
    }

    @Test fun dbFailureAfterStagingRemovesOnlyTheNewFile() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("NEW"))
        val f = Fixture(tmp.newFolder())
        val e = runCatching {
            transaction(
                f,
                download = { out -> downloadAudioToStream(client, url(), out) },
                save = { throw IOException("db down") },
            )
        }.exceptionOrNull()
        assertEquals("db down", e?.message)
        assertEquals("OLD", f.oldFile.readText())
        assertEquals(f.oldPath, f.db[1L])
        assertEquals(listOf("1_title.mp3"), f.names())
    }

    @Test fun successfulRedownloadSwitchesRecordOnceToAUniqueNameAndRemovesTheOldFile() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("NEW"))
        val f = Fixture(tmp.newFolder())
        val active = transaction(f, download = { out -> downloadAudioToStream(client, url(), out) })
        // 旧ファイルがあるので、正式な名前とは別の一意な名前で確定する (DB 更新後の改名はしない)
        assertFalse(active == f.oldPath)
        assertEquals(active, f.db[1L])
        assertEquals(1, f.saves)
        assertEquals("NEW", File(active).readText())
        assertFalse(f.oldFile.exists())
        assertEquals(listOf(File(active).name), f.names())
    }

    @Test fun firstDownloadUsesTheCanonicalName() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("NEW"))
        val f = Fixture(tmp.newFolder(), withOldFile = false)
        val active = transaction(f, download = { out -> downloadAudioToStream(client, url(), out) })
        assertEquals(f.oldPath, active)
        assertEquals(f.oldPath, f.db[1L])
        assertEquals("NEW", f.oldFile.readText())
        assertEquals(listOf("1_title.mp3"), f.names())
    }

    @Test fun cancellationDuringDbSaveKeepsTheCommittedFileAndRecord() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("NEW"))
        val f = Fixture(tmp.newFolder())
        runBlocking {
            lateinit var self: Job
            val job = launch {
                suspendTransaction(
                    f,
                    download = { out -> downloadAudioToStream(client, url(), out) },
                    save = { path ->
                        // DB に反映された直後に、この処理 (親) がキャンセルされた状況を作る
                        f.db[1L] = path
                        f.saves++
                        self.cancel()
                        // NonCancellable を外すと、ここでキャンセルが伝わり、新ファイルを消してしまう。
                        // (launch の中では coroutineContext が launch 側を指すので、currentCoroutineContext() を使う)
                        yield()
                        currentCoroutineContext().ensureActive()
                    },
                )
            }
            self = job
            job.join()
            assertTrue(job.isCancelled)
        }
        val active = f.db[1L]!!
        assertFalse(active == f.oldPath)
        assertEquals(1, f.saves)
        assertEquals("NEW", File(active).readText())
        assertFalse(f.oldFile.exists())
        assertEquals(listOf(File(active).name), f.names())
    }

    /** 名前が UTF-16 として壊れていない (孤立サロゲートがない) か。 */
    private fun isWellFormedUtf16(s: String): Boolean {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= s.length || !Character.isLowSurrogate(s[i + 1])) return false
                i += 2
            } else if (Character.isLowSurrogate(c)) {
                return false
            } else {
                i++
            }
        }
        return true
    }

    @Test fun longEmojiTitleStaysWithinFilesystemByteLimitForEveryName() {
        // 4 バイトの絵文字を 60 個 (UTF-8 で 240 バイト)
        val title = "🎤".repeat(60)
        val safe = FileStore.safeName(title)
        assertTrue(safe.toByteArray(Charsets.UTF_8).size <= 180)
        assertTrue(isWellFormedUtf16(safe))
        val id = 1234567890L
        val dir = tmp.newFolder()
        val base = "${id}_$safe"
        val target = FileStore.appDirTarget(dir, base)
        target.out.close()
        val tmpName = dir.listFiles()!!.single().name // 書きかけ (.part) の名前
        val finalName = File(target.commit(false)).name // 確定後の名前
        val uniqueName = "$base.${"a".repeat(32)}.mp3" // 同名が残っているときの一意な名前の長さの見積もり
        for (name in listOf(tmpName, finalName, uniqueName)) {
            assertTrue("too long: ${name.toByteArray(Charsets.UTF_8).size}", name.toByteArray(Charsets.UTF_8).size <= 255)
            assertTrue(isWellFormedUtf16(name))
        }
    }

    @Test fun finalizeOldPathDeletionRunsBeforeFinalizeReplacement() {
        val events = mutableListOf<String>()
        val target = FileStore.Target(
            out = ByteArrayOutputStream(),
            commit = { _ -> "/new" },
            discard = { events += "discard" },
            finalizeReplacement = { events += "finalize" },
        )
        runBlocking {
            runDownloadTransaction(
                target = target,
                download = { it.write(1) },
                loadOldPath = { "/old" },
                saveToDb = { events += "save:$it" },
                deletePath = { events += "delete:$it" },
            )
        }
        assertEquals(listOf("save:/new", "delete:/old", "finalize"), events)
    }

    @Test fun daoFailureDuringRedownloadKeepsTheOldFileIntact() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("NEW"))
        val f = Fixture(tmp.newFolder())
        val e = runCatching {
            transaction(f, download = { out -> downloadAudioToStream(client, url(), out) }, save = { throw IOException("dao") })
        }.exceptionOrNull()
        assertEquals("dao", e?.message)
        assertEquals("OLD", f.oldFile.readText())
        assertEquals(f.oldPath, f.db[1L])
        assertEquals(listOf("1_title.mp3"), f.names())
    }
}
