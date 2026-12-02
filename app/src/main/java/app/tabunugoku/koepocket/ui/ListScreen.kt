package app.tabunugoku.koepocket.ui

import androidx.compose.ui.res.stringResource
import app.tabunugoku.koepocket.R
import androidx.annotation.StringRes
import android.content.Context
import java.io.IOException
import app.tabunugoku.koepocket.data.NotFoundException
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Female
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Male
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tabunugoku.koepocket.KoeKoeApp
import app.tabunugoku.koepocket.data.VoiceItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 一覧の読み込み。[genders] (female / male / couple) を指定すると、取得したページをその性別だけに絞る。
 * 絞り込みで1ページ分が空になっても、見える項目が [MIN_NEW] 件たまるか、最後のページになるまで続けて読み込む
 * (1回の読み込みでの上限は [MAX_PAGES] ページ)。
 */
class ListViewModel(
    private val app: KoeKoeApp,
    private val path: String,
    private val genders: Set<String> = emptySet(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var items by mutableStateOf<List<VoiceItem>>(emptyList()); private set
    var loading by mutableStateOf(false); private set
    var refreshing by mutableStateOf(false); private set
    /** 更新が成功するたびに増える。画面側が先頭へ戻すきっかけにする。 */
    var refreshCount by mutableIntStateOf(0); private set
    var error by mutableStateOf<String?>(null); private set
    private var page = 0
    /** まだ続きのページがあるか。 */
    var hasNext = true; private set
    /** 直前の読み込みが 1 ページ目からの取り直しだったか。再試行で同じ種類の読み込みをやり直すために覚えておく。 */
    private var lastReset = false

    init { load(reset = false) }

    fun loadMore() = load(reset = false)

    /** 1ページ目から取り直す。取得に失敗したときは、表示中の一覧をそのまま残す。 */
    fun refresh() = load(reset = true)

    private fun load(reset: Boolean) {
        if (loading || (!reset && !hasNext)) return
        lastReset = reset
        loading = true
        refreshing = reset
        error = null
        scope.launch {
            try {
                var acc = if (reset) emptyList() else items
                var pageNo = if (reset) 0 else page
                var more = if (reset) true else hasNext
                var added = 0
                var fetched = 0
                while (more && added < MIN_NEW && fetched < MAX_PAGES) {
                    val res = app.api.list(path, pageNo + 1, fresh = reset && fetched == 0)
                    pageNo++
                    fetched++
                    more = res.hasNext && res.items.isNotEmpty()
                    val before = acc.size
                    acc = (acc + filterByGender(res.items, genders)).distinctBy { it.id }
                    added += acc.size - before
                    items = acc
                    page = pageNo
                    hasNext = more
                    if (reset && fetched == 1) refreshCount++
                }
            } catch (e: Exception) {
                error = errorMessage(app, e)
            } finally {
                loading = false
                refreshing = false
            }
        }
    }

    /** 失敗した読み込みを、同じ種類 (続き / 1 ページ目から) でやり直す。 */
    fun retry() = load(reset = lastReset)

    /** 一覧を手放すとき。読み込み中の通信を止める。 */
    fun close() = scope.cancel()
}

/**
 * 開いた一覧 (パス・性別ごと) を、直近 [MAX_LISTS] 件だけ覚えておく。
 * ジャンルやタグを切り替えるたびに読み込み済みの一覧がたまり続けないよう、古いものから手放す。主スレッドからだけ使う。
 */
object ListCache {
    private const val MAX_LISTS = 8
    private val lists = object : LinkedHashMap<String, ListViewModel>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ListViewModel>): Boolean {
            val drop = size > MAX_LISTS
            if (drop) eldest.value.close()
            return drop
        }
    }

    fun get(key: String, create: () -> ListViewModel): ListViewModel = lists.getOrPut(key, create)
}

private const val MIN_NEW = 8
private const val MAX_PAGES = 6

/** 下部のタブのルート。タブの定義と、再タップを受け取る各画面が同じ値を使う。 */
object TabRoutes {
    const val HOME = "home"
    const val SEARCH = "search"
    const val FAVORITES = "favorites"
    const val DOWNLOADS = "downloads"
}

/**
 * 下部のタブを、選択中にもう一度タップしたことを各画面へ伝える。値はタブのルート。
 * 先頭へ戻している最中の連打でも落とさないよう、少し余裕を持たせてある (あふれたら古いものを捨てる)。
 */
object TabReselect {
    val events = MutableSharedFlow<String>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
}

/** [route] のタブが再タップされたら、[state] の一覧を先頭へ戻す。[route] が null なら何もしない。 */
@Composable
fun ScrollToTopOnReselect(route: String?, state: LazyListState) {
    if (route == null) return
    LaunchedEffect(route, state) {
        TabReselect.events.collect { if (it == route) state.scrollToItem(0) }
    }
}

/** [route] のタブが再タップされたら、[state] (縦にスクロールする領域) を先頭へ戻す。[route] が null なら何もしない。 */
@Composable
fun ScrollToTopOnReselect(route: String?, state: ScrollState) {
    if (route == null) return
    LaunchedEffect(route, state) {
        TabReselect.events.collect { if (it == route) state.scrollTo(0) }
    }
}

/** 読み込みの失敗を、利用者に見せる文言にする。 */
fun errorMessage(ctx: Context, e: Exception): String = when (e) {
    is NotFoundException -> ctx.getString(R.string.post_removed)
    is IOException -> ctx.getString(R.string.network_error)
    else -> ctx.getString(R.string.load_failed)
}

/** [genders] が空なら絞り込まない。 */
fun filterByGender(items: List<VoiceItem>, genders: Set<String>): List<VoiceItem> =
    if (genders.isEmpty()) items else items.filter { it.gender in genders }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceListScreen(
    app: KoeKoeApp,
    path: String,
    onOpen: (Long) -> Unit,
    modifier: Modifier = Modifier,
    genders: Set<String> = emptySet(),
    reselectRoute: String? = null,
) {
    val key = path + "|" + genders.sorted().joinToString(",")
    val vm = remember(key) { ListCache.get(key) { ListViewModel(app, path, genders) } }
    val ctx = LocalContext.current
    // ジャンルやタグ (key) を切り替えたら、前の一覧のスクロール位置を引き継がず先頭から始める
    val state = rememberSaveable(key, saver = LazyListState.Saver) { LazyListState() }
    ScrollToTopOnReselect(reselectRoute, state)
    val nearEnd by remember(vm, state) { derivedStateOf { state.layoutInfo.let { it.visibleItemsInfo.lastOrNull()?.index ?: 0 } >= vm.items.size - 3 } }
    // 通信エラーのあとは自動では続きを読まない (エラーの表示と、手動の再試行に任せる)
    LaunchedEffect(nearEnd, vm.items.size) { if (nearEnd && vm.items.isNotEmpty() && vm.error == null) vm.loadMore() }

    LaunchedEffect(vm.refreshCount) { if (vm.refreshCount > 0) state.scrollToItem(0) }
    // 0 件のときの「再読み込み」: 続きがあれば続きを、なければ 1 ページ目から取り直す (loadMore は続きがないと何もしない)
    val reload: () -> Unit = { if (vm.hasNext) vm.loadMore() else vm.refresh() }

    PullToRefreshBox(isRefreshing = vm.refreshing, onRefresh = vm::refresh, modifier = modifier.fillMaxSize()) {
        LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
            items(vm.items, key = { it.id }) { v ->
                VoiceRow(
                    title = v.title,
                    subtitle = "${v.author} · ${stringResource(R.string.comments_short, v.comments)} · ${SiteText.ago(ctx, v.postedAgo)}",
                    onClick = { onOpen(v.id) },
                    gender = v.gender,
                    trailing = {
                        // 再生時間といいね数は右端に固定する。投稿者名が長くても切れない
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                SiteText.duration(ctx, v.duration),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                "♥ ${v.likes}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = 68.dp, end = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                )
            }
            if (vm.items.isEmpty()) item {
                // 0 件のときは、画面の中央に状態を出す (リストの中なので、引っ張って更新も効く)
                Box(Modifier.fillParentMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    EmptyListState(
                        loading = vm.loading,
                        refreshing = vm.refreshing,
                        error = vm.error,
                        hasNext = vm.hasNext,
                        onReload = reload,
                        onRetry = vm::retry,
                    )
                }
            } else item {
                // 続きの読み込み中・読み込みエラーは、リストの末尾に出す
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    val err = vm.error
                    when {
                        vm.loading && !vm.refreshing -> CircularProgressIndicator()
                        err != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(err)
                            TextButton(onClick = vm::retry) { Text(stringResource(R.string.reload)) }
                        }
                        // 自動では続きが読めなかったとき (絞り込みで連続して除かれた等) の、手動の続き
                        vm.hasNext -> TextButton(onClick = vm::loadMore) { Text(stringResource(R.string.reload)) }
                    }
                }
            }
        }
    }
}

/** 一覧が 0 件のときの中央表示: 読み込み中 / 失敗 / 続きがある / 0 件確定 の 4 通り。 */
@Composable
private fun EmptyListState(
    loading: Boolean,
    refreshing: Boolean,
    error: String?,
    hasNext: Boolean,
    onReload: () -> Unit,
    onRetry: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    when {
        loading && !refreshing -> CircularProgressIndicator()
        // 引っ張って更新している最中は、上の更新表示に任せる
        loading -> Unit
        error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(48.dp), tint = scheme.error)
            Text(error, textAlign = TextAlign.Center, color = scheme.onSurface)
            FilledTonalButton(onClick = onRetry) { Text(stringResource(R.string.reload)) }
        }
        hasNext -> FilledTonalButton(onClick = onReload) { Text(stringResource(R.string.reload)) }
        else -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.AudioFile, null, Modifier.size(48.dp), tint = scheme.onSurfaceVariant)
            Text(stringResource(R.string.empty_list), textAlign = TextAlign.Center, color = scheme.onSurfaceVariant)
            OutlinedButton(onClick = onReload) { Text(stringResource(R.string.reload)) }
        }
    }
}

@Composable
fun VoiceRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    gender: String? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    ListItem(
        headlineContent = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingContent = { GenderBadge(gender) },
        trailingContent = trailing,
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** 投稿の種別 (女性 / 男性 / カップル) を、色とアイコンで示す丸みのあるバッジ。種別が分からないときは同じ大きさの空き。 */
@Composable
fun GenderBadge(gender: String?) {
    val style = genderStyle(gender, LocalGenderColors.current)
    Box(
        Modifier.size(40.dp).background(style?.bg ?: Color.Transparent, RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (style != null) Icon(style.icon, stringResource(style.label), tint = style.fg, modifier = Modifier.size(24.dp))
    }
}

private class GenderStyle(@StringRes val label: Int, val icon: ImageVector, val fg: Color, val bg: Color)

private fun genderStyle(gender: String?, colors: GenderColors): GenderStyle? = when (gender) {
    "female" -> GenderStyle(R.string.cat_female, Icons.Filled.Female, colors.female.fg, colors.female.bg)
    "male" -> GenderStyle(R.string.cat_male, Icons.Filled.Male, colors.male.fg, colors.male.bg)
    "couple" -> GenderStyle(R.string.cat_couple, Icons.Filled.Group, colors.couple.fg, colors.couple.bg)
    else -> null
}
