package app.tabunugoku.koepocket.ui

import androidx.compose.ui.res.stringResource
import app.tabunugoku.koepocket.R
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.tabunugoku.koepocket.KoeKoeApp
import app.tabunugoku.koepocket.data.DownloadWorker
import app.tabunugoku.koepocket.data.FileStore
import app.tabunugoku.koepocket.data.Genre
import app.tabunugoku.koepocket.data.NotFoundException
import app.tabunugoku.koepocket.data.VoiceComment
import app.tabunugoku.koepocket.data.VoiceDetail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ANONYMOUS = "名無し"
private const val DESCRIPTION_LINES = 6
private const val COMMENTS_PAGE = 10

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(
    app: KoeKoeApp,
    id: Long,
    onBack: () -> Unit,
    onTag: (String) -> Unit,
    /** 一覧ページへ移る (タイトル, 一覧のパス)。投稿者・ジャンル用。 */
    onList: (String, String) -> Unit,
) {
    val ctx = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    val dao = app.db.dao()

    var detail by remember { mutableStateOf<VoiceDetail?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var offline by remember { mutableStateOf(false) }
    var removedOnSite by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(id, reload) {
        error = null
        removedOnSite = false
        // ダウンロード済みなら、ローカルのファイルで再生できる詳細を作って表示する。保存していなければ false
        suspend fun showLocal(): Boolean {
            val local = dao.downloaded(id) ?: return false
            detail = VoiceDetail(id, local.title, FileStore.playUri(local.path), local.duration.orEmpty(), emptyList(), emptyList(), author = local.author.orEmpty())
            offline = true
            return true
        }
        val fetched = try {
            app.api.detail(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val gone = e is NotFoundException
            if (gone) {
                // サイトから削除された。お気に入り・保存済みの項目は消さず、印だけ付ける
                removedOnSite = true
                app.library.markRemoved(id)
            }
            // 削除されていても、通信できなくても、ダウンロード済みならローカルのファイルで再生できるようにする
            if (!showLocal()) error = errorMessage(ctx, e)
            return@LaunchedEffect
        }
        if (fetched == null) {
            // ページから音声を読み取れなかったときも、保存済みならローカルのファイルを使う
            if (!showLocal()) {
                detail = null
                error = res.getString(R.string.voice_not_found)
            }
        } else {
            detail = fetched
            offline = false
            // 保存済みの項目の更新に失敗しても、取得できた詳細の表示は妨げない
            try {
                app.library.refresh(fetched)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
            }
        }
    }

    // Flow は remember で固定する (毎回作り直すと再コンポーズのたびに DB を引き直してしまう)
    val favIds by remember(dao) { dao.favoriteIds() }.collectAsState(initial = emptyList())
    val downloaded by remember(dao, id) { dao.downloadedFlow(id) }.collectAsState(initial = null)
    val works by remember(ctx, id) { WorkManager.getInstance(ctx).getWorkInfosForUniqueWorkFlow(DownloadWorker.workName(id)) }
        .collectAsState(initial = emptyList())
    val downloading = works.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
    // この画面でダウンロードが動いたあとに失敗で終わったときだけ知らせる (過去の失敗記録では出さない)
    var sawDownload by remember(id) { mutableStateOf(false) }
    LaunchedEffect(works) {
        if (downloading) sawDownload = true
        else if (sawDownload && works.any { it.state == WorkInfo.State.FAILED }) {
            sawDownload = false
            Toast.makeText(ctx, R.string.download_failed, Toast.LENGTH_SHORT).show()
        }
    }
    val pct = works.firstOrNull { it.state == WorkInfo.State.RUNNING }?.progress?.getInt(DownloadWorker.KEY_PCT, -1) ?: -1
    val player by app.player.state.collectAsState()
    val isCurrent = player.currentId == id

    var pos by remember { mutableLongStateOf(0) }
    var dur by remember { mutableLongStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    // 画面に戻ったとき (バックグラウンドから復帰など) は、位置を読み直す
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) resumeTick++ }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // 必ず一度読み直す。そのあと再生中 (または長さがまだ分からないとき) だけ 500ms ごとに読む (MainActivity のドックと同じ)
    LaunchedEffect(isCurrent, player.isPlaying, player.syncTick, resumeTick) {
        if (!isCurrent) return@LaunchedEffect
        var waits = 0
        do {
            if (!dragging) { pos = app.player.positionMs(); dur = app.player.durationMs() }
            val again = player.isPlaying || (dur == 0L && waits++ < 20)
            if (again) delay(500)
        } while (again)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                title = { Text(stringResource(R.string.voice_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                colors = brandBarColors(),
                actions = {
                    val d = detail
                    if (d != null) {
                        val fav = id in favIds
                        val onFavClick: () -> Unit = {
                            scope.launch {
                                if (fav) {
                                    dao.removeFavorite(id)
                                } else {
                                    app.library.addFavorite(d, partial = offline)
                                    // 設定がONで、まだ保存していなければ自動でダウンロードする
                                    if (app.settings.autoDownloadOnFavorite && downloaded == null && !offline) {
                                        DownloadWorker.enqueue(ctx, id)
                                    }
                                }
                            }
                        }
                        // お気に入り登録済みは、塗りつぶした強調ボタンで示す
                        if (fav) FilledTonalIconButton(
                            onClick = onFavClick,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        ) {
                            Icon(Icons.Filled.Favorite, stringResource(R.string.tab_favorites))
                        } else IconButton(onClick = onFavClick) {
                            Icon(Icons.Outlined.FavoriteBorder, stringResource(R.string.tab_favorites))
                        }
                        when {
                            downloaded != null -> IconButton(onClick = { confirmDelete = true }) {
                                Icon(Icons.Filled.DownloadDone, stringResource(R.string.downloaded_tap_delete), tint = MaterialTheme.colorScheme.primary)
                            }
                            downloading -> Row(verticalAlignment = Alignment.CenterVertically) {
                                if (pct >= 0) {
                                    Text("$pct%", style = MaterialTheme.typography.labelMedium)
                                    Spacer(Modifier.width(6.dp))
                                    CircularProgressIndicator(
                                        progress = { pct / 100f },
                                        modifier = Modifier.size(22.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                        strokeWidth = 3.dp,
                                    )
                                } else {
                                    CircularProgressIndicator(
                                        Modifier.size(22.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                        strokeWidth = 3.dp,
                                    )
                                }
                                Spacer(Modifier.width(14.dp))
                            }
                            else -> IconButton(onClick = { DownloadWorker.enqueue(ctx, id) }) {
                                Icon(Icons.Filled.Download, stringResource(R.string.download))
                            }
                        }
                    }
                },
            )
        },
        // 再生の操作は常に画面の一番下。本文やコメントが長くても位置が動かない
        bottomBar = {
            detail?.let { d ->
                PlayerBar(
                    playing = isCurrent && player.isPlaying,
                    pos = if (isCurrent) pos else 0,
                    dur = if (isCurrent) dur else 0,
                    fallbackDuration = d.duration,
                    onToggle = {
                        val local = downloaded?.let { FileStore.playUri(it.path) }
                        // オフライン表示のときの d.audioUrl は保存先そのものなので、切り替え先にはならない
                        app.player.toggle(id, d.title, local ?: d.audioUrl, fallbackUri = if (local != null && !offline) d.audioUrl else null)
                    },
                    onSeekPreview = { dragging = true; pos = it },
                    onSeekDone = { app.player.seekTo(pos); dragging = false },
                )
            }
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    ) { pad ->
        val saved = downloaded
        if (confirmDelete && saved != null) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text(stringResource(R.string.delete_saved_title)) },
                text = { Text(stringResource(R.string.delete_saved_msg)) },
                confirmButton = {
                    TextButton(onClick = {
                        confirmDelete = false
                        scope.launch {
                            withContext(Dispatchers.IO) { FileStore.delete(ctx, saved.path) }
                            dao.removeDownload(id)
                        }
                    }) { Text(stringResource(R.string.delete)) }
                },
                dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
            )
        }
        val d = detail
        if (d == null) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                val err = error
                if (err != null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(err, modifier = Modifier.padding(horizontal = 24.dp), textAlign = TextAlign.Center)
                    TextButton(onClick = { reload++ }) { Text(stringResource(R.string.reload)) }
                } else CircularProgressIndicator()
            }
            return@Scaffold
        }
        var descExpanded by rememberSaveable { mutableStateOf(false) }
        var descOverflow by remember { mutableStateOf(false) }
        var commentsShown by rememberSaveable { mutableIntStateOf(COMMENTS_PAGE) }

        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text(d.title, style = MaterialTheme.typography.titleLarge) }
            if (d.authorPath != null || d.genrePath != null) item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (d.authorPath != null && d.author.isNotEmpty()) AssistChip(
                        onClick = { onList(res.getString(R.string.author_prefix, d.author), d.authorPath) },
                        leadingIcon = { Icon(Icons.Filled.Person, null, Modifier.size(18.dp)) },
                        label = { Text(d.author) },
                    )
                    if (d.genrePath != null && d.genre.isNotEmpty()) {
                        // サイトの日本語のジャンル名は、アプリ側の訳に置き換える (対応するものがなければそのまま)
                        val genreName = Genre.fromPath(d.genrePath)?.let { stringResource(it.labelRes) } ?: d.genre
                        AssistChip(
                            onClick = { onList(res.getString(R.string.genre_prefix, genreName), d.genrePath) },
                            leadingIcon = { Icon(Icons.Filled.Mic, null, Modifier.size(18.dp)) },
                            label = { Text(genreName) },
                        )
                    }
                }
            }
            if (offline) item {
                // オフライン表示の案内は、状態に合わせた色の面で示す (削除済みは警告の色)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (removedOnSite) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                    contentColor = if (removedOnSite) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (removedOnSite) Icons.Filled.Warning else Icons.Filled.Info,
                            null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (removedOnSite) stringResource(R.string.offline_removed)
                            else stringResource(R.string.offline_view),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            if (d.description.isNotEmpty()) item {
                Column {
                    Text(
                        d.description,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (descExpanded) Int.MAX_VALUE else DESCRIPTION_LINES,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { if (!descExpanded) descOverflow = it.hasVisualOverflow },
                    )
                    if (descOverflow || descExpanded) {
                        TextButton(onClick = { descExpanded = !descExpanded }) { Text(if (descExpanded) stringResource(R.string.close) else stringResource(R.string.read_more)) }
                    }
                }
            }
            if (d.tags.isNotEmpty()) item {
                // タグは折り返して、全部が一目で見えるようにする
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    d.tags.forEach { AssistChip(onClick = { onTag(it) }, label = { Text(it) }) }
                }
            }
            if (!offline) item {
                HorizontalDivider(Modifier.padding(top = 4.dp))
                Text(stringResource(R.string.comments_header, d.comments.size), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
            }
            if (!offline && d.comments.isEmpty()) item {
                Text(
                    stringResource(R.string.comments_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // 投稿者本人のコメントは色を変えて見分けられるようにする (「名無し」は他人と区別できないので対象外)
            items(d.comments.take(commentsShown)) { c ->
                CommentCard(c, isOwner = d.author.isNotEmpty() && d.author != ANONYMOUS && c.author == d.author)
            }
            if (d.comments.size > commentsShown) item {
                OutlinedButton(onClick = { commentsShown += COMMENTS_PAGE }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.show_more_comments, d.comments.size - commentsShown))
                }
            }
        }
    }
}

@Composable
private fun CommentCard(c: VoiceComment, isOwner: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isOwner) scheme.secondaryContainer else scheme.surfaceContainerLow,
        contentColor = if (isOwner) scheme.onSecondaryContainer else scheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.background(scheme.primaryContainer, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text(
                        "${c.no}",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onPrimaryContainer,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.width(8.dp))
                // 名前 (+ 投稿者ラベル) が左、日付が右。名前が長いときだけ省略する
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(c.author, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (isOwner) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.owner_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onPrimary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.background(scheme.primary, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 1.dp),
                        )
                    }
                }
                if (c.postedAt.isNotEmpty()) {
                    Text(SiteText.ago(LocalContext.current, c.postedAt), style = MaterialTheme.typography.labelSmall, color = if (isOwner) scheme.onSecondaryContainer else scheme.onSurfaceVariant)
                }
            }
            Text(c.body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/**
 * 画面下の再生バー: 主役の再生/一時停止ボタン (左) と、シークバー・経過/全体の時間 (右)。
 * 上端は角を丸めた面で、ホーム・戻るボタンの帯の上にも面を広げる。
 */
@Composable
private fun PlayerBar(
    playing: Boolean,
    pos: Long,
    dur: Long,
    fallbackDuration: String,
    onToggle: () -> Unit,
    onSeekPreview: (Long) -> Unit,
    onSeekDone: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledIconButton(
                    onClick = onToggle,
                    modifier = Modifier.size(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) { Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, stringResource(R.string.play_pause)) }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Slider(
                        value = pos.coerceIn(0, maxOf(dur, 1)).toFloat(),
                        onValueChange = { onSeekPreview(it.toLong()) },
                        onValueChangeFinished = onSeekDone,
                        valueRange = 0f..maxOf(dur, 1).toFloat(),
                        enabled = dur > 0,
                        colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.outline),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatTime(pos), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            if (dur > 0) formatTime(dur) else SiteText.duration(LocalContext.current, fallbackDuration),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

fun formatTime(ms: Long): String = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
