package app.tabunugoku.koepocket.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.net.URLEncoder

/** 投稿が存在しない (削除された) ことを表す。 */
class NotFoundException : Exception("not found")

/** サイトへの負荷を抑えるため、HTMLリクエストの間隔に下限を設けている。 */
class KoeKoeApi(
    cacheDir: File,
    // テストで差し替えられるようにしている
    private val baseUrl: String = KoeKoeParser.BASE,
    private val minIntervalMs: Long = MIN_INTERVAL_MS,
    private val isTrustedAudioUrl: (String) -> Boolean = KoeKoeParser::isTrustedAudioUrl,
) {
    val client: OkHttpClient = OkHttpClient.Builder()
        .cache(Cache(File(cacheDir, "http"), 20L * 1024 * 1024))
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
        }
        .build()

    /** 音声の取得 (ダウンロード・再生) 用。音声を HTTP キャッシュに書き込まず、一覧や詳細のキャッシュを押し出さない。 */
    val audioClient: OkHttpClient = client.newBuilder()
        .cache(null)
        // リダイレクトは OkHttp に任せず自前で辿り、どの先にも接続する前に信頼できるか確かめる
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor { chain -> followAudioRedirects(chain) }
        // 多層防御: 実際に接続する直前にも、同じ確認をする
        .addNetworkInterceptor { chain ->
            if (!isTrustedAudioUrl(chain.request().url.toString())) throw IOException("untrusted audio host")
            chain.proceed(chain.request())
        }
        .build()

    /**
     * 音声のリダイレクトを自前で辿る。次の接続の前に行き先を確かめ、信頼できない先へは接続しない。
     * クロスオリジンでは認証情報を渡さず、303 (および 301/302 の GET/HEAD 以外) はメソッドを GET にする。
     */
    private fun followAudioRedirects(chain: Interceptor.Chain): Response {
        var req = chain.request()
        if (!isTrustedAudioUrl(req.url.toString())) throw IOException("untrusted audio host")
        var redirects = 0
        while (true) {
            val res = chain.proceed(req)
            val location = res.header("Location")
            if (res.code !in REDIRECT_CODES || location == null) return res
            if (redirects >= MAX_AUDIO_REDIRECTS) {
                res.close()
                throw IOException("too many redirects")
            }
            val next = req.url.resolve(location)
            if (next == null) {
                res.close()
                throw IOException("invalid redirect location")
            }
            if (!isTrustedAudioUrl(next.toString())) {
                res.close()
                throw IOException("untrusted audio host")
            }
            val toGet = res.code == 303 || (res.code in 301..302 && req.method != "GET" && req.method != "HEAD")
            // 本文を再送する必要があるのに、一度しか送れない本文なら、追従せず応答をそのまま返す
            if (!toGet && req.body?.isOneShot() == true) return res
            redirects++

            val builder = req.newBuilder().url(next)
            val crossOrigin = req.url.scheme != next.scheme || req.url.host != next.host || req.url.port != next.port
            if (crossOrigin) builder.removeHeader("Authorization").removeHeader("Cookie")
            if (toGet) {
                builder.method("GET", null)
                    .removeHeader("Content-Type")
                    .removeHeader("Content-Length")
                    .removeHeader("Transfer-Encoding")
            }
            res.close()
            req = builder.build()
        }
    }

    private val gate = Mutex()
    private var last = 0L

    private suspend fun getHtml(url: String, fresh: Boolean = false): String = withContext(Dispatchers.IO) {
        gate.withLock {
            val wait = minIntervalMs - (System.currentTimeMillis() - last)
            if (wait > 0) delay(wait)
            try {
                client.newCall(Request.Builder().url(url).apply { if (fresh) cacheControl(CacheControl.FORCE_NETWORK) }.build()).execute().use { res ->
                    // 投稿が削除されたページは 404 (または 410) になる
                    if (res.code == 404 || res.code == 410) throw NotFoundException()
                    if (!res.isSuccessful) error("HTTP ${res.code}")
                    res.body.string()
                }
            } finally {
                last = System.currentTimeMillis()
            }
        }
    }

    /** [fresh] が true のときは、HTTPキャッシュを使わず必ずサイトから取得する (更新操作用)。 */
    suspend fun list(path: String, page: Int, fresh: Boolean = false): VoiceListPage {
        val url = baseUrl + path + if (page > 1) (if ('?' in path) "&p=$page" else "?p=$page") else ""
        return KoeKoeParser.parseList(getHtml(url, fresh))
    }

    private val tagPages = HashMap<Int, List<String>>()

    /**
     * サイトのタグ一覧 (all_tag.php) の [page] ページ目 (1始まり、1ページ60件、人気順)。
     * 全部で約360ページあるので、必要になったぶんだけ取得する。空リストは最後のページを過ぎたこと。
     */
    suspend fun tagsPage(page: Int): List<String> =
        tagPages[page] ?: KoeKoeParser.parseTags(
            getHtml("${baseUrl}all_tag.php" + if (page > 1) "?p=$page" else ""),
        ).also { if (it.isNotEmpty()) tagPages[page] = it }

    suspend fun detail(id: Long): VoiceDetail? =
        KoeKoeParser.parseDetail(getHtml("${baseUrl}detail.php?n=$id"), id)

    companion object {
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) KoeKoeViewer/0.1"
        private const val MIN_INTERVAL_MS = 400L
        private const val MAX_AUDIO_REDIRECTS = 5
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        /** [g] は性別の絞り込み (1=女性, 2=男性, 3=カップル)。サイト側では1種類しか指定できない。 */
        fun searchPath(word: String, g: Int? = null) =
            "search.php?word=" + URLEncoder.encode(word, "UTF-8") + if (g != null) "&g=$g" else ""

        fun tagPath(tag: String) = "tag_list.php?tag=" + URLEncoder.encode(tag, "UTF-8")
    }
}
