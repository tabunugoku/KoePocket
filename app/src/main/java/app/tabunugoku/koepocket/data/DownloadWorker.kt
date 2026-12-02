package app.tabunugoku.koepocket.data

import app.tabunugoku.koepocket.R
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import app.tabunugoku.koepocket.KoeKoeApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean

class DownloadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as KoeKoeApp
        val id = inputData.getLong(KEY_ID, -1)
        // 長いダウンロードを OS に止められないよう、通知つき (フォアグラウンド) で実行する
        runCatching { setForeground(foregroundInfo(app, id)) }
        val detail = try {
            app.api.detail(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: NotFoundException) {
            return Result.failure() // 削除された投稿は何度試しても取得できない
        } catch (e: Exception) {
            return if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        } ?: return Result.failure()
        val target = try {
            FileStore.open(applicationContext, app.settings, id, detail.title)
        } catch (e: Exception) {
            return Result.failure()
        }
        try {
            runDownloadTransaction(
                target = target,
                download = { out ->
                    downloadAudioToStream(app.api.audioClient, detail.audioUrl, out) { pct ->
                        setProgress(workDataOf(KEY_PCT to pct))
                        // 通知の進捗も合わせる (失敗しても、ダウンロード自体は続ける)
                        if (pct >= 0) runCatching { setForeground(foregroundInfo(app, id, pct)) }
                    }
                },
                loadOldPath = { app.db.dao().downloaded(id)?.path },
                saveToDb = { path -> app.library.addDownload(detail, path) },
                deletePath = { path -> FileStore.delete(applicationContext, path) },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 途中で失敗した書きかけは runDownloadTransaction が片付けている。通常の失敗と同じく再試行する
            return if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        }
        return Result.success()
    }

    /** [pct] が 0 以上なら進捗を表示し、分からない (負) ときは動き続ける表示にする。 */
    private fun foregroundInfo(app: KoeKoeApp, id: Long, pct: Int = -1): ForegroundInfo {
        val ctx = applicationContext
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, ctx.getString(R.string.notif_channel_download), NotificationManager.IMPORTANCE_LOW))
        // 通知の偽装が有効なら、再生通知と同じく表示を差し替える
        val s = app.settings
        val disguised = s.disguiseEnabled
        val title = if (disguised) s.disguiseTitle.ifBlank { s.disguiseAppName } else ctx.getString(R.string.notif_downloading)
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setOngoing(true)
            .setSilent(true)
            .apply { if (pct >= 0) setProgress(100, pct, false) else setProgress(0, 0, true) }
            .build()
        if (disguised && s.disguiseAppName.isNotBlank()) n.extras.putString("android.substName", s.disguiseAppName)
        // 同時に動く別の投稿のダウンロードと通知 ID が重ならないよう、投稿 ID から決める
        val nid = NOTIFICATION_ID + (id % 1_000_000_000L).toInt()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(nid, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(nid, n)
        }
    }

    companion object {
        private const val CHANNEL_ID = "download"
        private const val NOTIFICATION_ID = 2000
        const val TAG = "download"
        private const val MAX_ATTEMPTS = 3
        private const val KEY_ID = "id"
        const val KEY_PCT = "pct"
        fun workName(id: Long) = "dl_$id"

        fun enqueue(ctx: Context, id: Long) {
            val req = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(workDataOf(KEY_ID to id))
                .addTag(TAG)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(workName(id), ExistingWorkPolicy.KEEP, req)
        }
    }
}

/**
 * 音声を [url] から [client] で取得して [out] に書き込み、書き込んだバイト数を返す ([out] は閉じない)。
 *
 * - HTTP 200 以外 (206 の部分応答や 204 など) は例外にする。全体を取得した音声だけを保存するため。
 * - 0 バイト、または途中で切れた応答は例外にする (不完全なファイルを確定させないため)。
 * - 呼び出し元の coroutine がキャンセルされたら、読み込み待ち (ブロック中) の通信もすぐに止め、
 *   [CancellationException] として抜ける。
 */
internal suspend fun downloadAudioToStream(
    client: OkHttpClient,
    url: String,
    out: OutputStream,
    onProgress: suspend (pct: Int) -> Unit = {},
): Long = coroutineScope {
    val call = client.newCall(Request.Builder().url(url).build())
    val finished = AtomicBoolean(false)
    // 読み込みはブロックしているので、協調的なキャンセルでは止まらない。キャンセルされた瞬間に別スレッドから通信を止める。
    val cancelWatcher = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            if (!finished.get()) call.cancel()
        }
    }
    try {
        val done = withContext(Dispatchers.IO) {
            call.execute().use { res ->
                // 全体の音声は 200 だけ。206 (部分) や 204 を正常な保存として扱わない
                if (res.code != 200) error("HTTP ${res.code}")
                val body = res.body
                val total = body.contentLength()
                var done = 0L
                var lastPct = -1
                val buf = ByteArray(32 * 1024)
                body.byteStream().use { input ->
                    while (true) {
                        ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val pct = if (total > 0) (done * 100 / total).toInt() else -1
                        if (pct != lastPct) {
                            lastPct = pct
                            onProgress(pct)
                        }
                    }
                }
                if (done <= 0L) error("empty audio")
                if (total > 0L && done < total) error("incomplete audio: $done/$total")
                done
            }
        }
        finished.set(true)
        done
    } catch (e: IOException) {
        // キャンセルで通信が止められた結果の例外なら、キャンセルとして伝える (リトライさせない)
        ensureActive()
        throw e
    } finally {
        cancelWatcher.cancel()
    }
}

/**
 * 音声を [target] に書き込み、保存先を確定して DB を新しいパスへ切り替える。
 *
 * 旧ファイルは DB の切り替えが済むまで消さない。そのため、どの段階で失敗・キャンセルしても、前の保存は残る。
 * 1. ダウンロードして閉じる。キャンセルされていたら確定せず、書きかけを捨てる。
 * 2. 新しいファイルを不変なパスで確定し、DB を新しいパスへ切り替える。失敗なら新しいファイルだけ消す。
 * 3. 切り替え後は [NonCancellable] の中で、後始末 (表示名の整理と旧ファイルの削除) だけを行う。パスは変えない。
 * 戻り値は、有効になった保存先のパス。
 */
internal suspend fun runDownloadTransaction(
    target: FileStore.Target,
    download: suspend (OutputStream) -> Unit,
    loadOldPath: suspend () -> String?,
    saveToDb: suspend (String) -> Unit,
    deletePath: (String) -> Unit,
): String {
    val finalPath = try {
        target.out.use { download(it) }
        // out を閉じている間にキャンセルされていたら、確定に進まず書きかけを捨てる
        coroutineContext.ensureActive()
        target.commit(false)
    } catch (e: Throwable) {
        runCatching { target.discard() }
        throw e
    }
    // ここからは DB 切り替えと後始末を中断不可で行う。
    // saveToDb が DB に反映された直後に親がキャンセルされても、新ファイルを誤って消さないため。
    return withContext(NonCancellable) {
        val oldPath = try {
            loadOldPath().also { saveToDb(finalPath) }
        } catch (e: Throwable) {
            // 旧ファイルには一切触れていないので、新ファイルだけ消せば旧 DB と旧ファイルが無傷で残る
            runCatching { deletePath(finalPath) }
            throw e
        }
        // 旧ファイルは DB から読んだ旧パス (URI) だけを消す。同名の別行には触れない
        if (oldPath != null && oldPath != finalPath) runCatching { deletePath(oldPath) }
        runCatching { target.finalizeReplacement() }
        finalPath
    }
}
