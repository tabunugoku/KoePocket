package app.tabunugoku.koepocket

import androidx.compose.ui.res.stringResource
import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.annotation.StringRes
import androidx.compose.ui.platform.LocalResources
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import app.tabunugoku.koepocket.data.AppSettings
import app.tabunugoku.koepocket.data.Category
import app.tabunugoku.koepocket.data.Genre
import app.tabunugoku.koepocket.data.KoeKoeApi
import app.tabunugoku.koepocket.ui.*

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as KoeKoeApp
        setSecureScreen(this, app.settings.secureScreen)
        app.player // 再生サービスへの接続を先に開始する
        setContent {
            KoePocketTheme {
                val dark = isSystemInDarkTheme()
                val activity = this@MainActivity
                // システムバーは透明にし、アイコンの明暗だけをテーマに合わせる (ライト/ダークの切り替えに追従する)
                DisposableEffect(dark) {
                    // 明暗を明示して渡す (構成変更のたびに Activity が 3 ボタンの膜の設定を戻すのを防ぐ)
                    val barStyle = if (dark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    }
                    activity.enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
                    // 3 ボタン操作のとき、システムが下の帯に白い半透明の膜を重ねないようにする
                    if (Build.VERSION.SDK_INT >= 29) activity.window.isNavigationBarContrastEnforced = false
                    onDispose {}
                }
                Box(Modifier.fillMaxSize()) {
                    var accepted by remember { mutableStateOf(app.settings.acceptedLegalVersion >= AppSettings.LEGAL_VERSION) }
                    if (!accepted) {
                        ConsentGate(
                            onAccept = { app.settings.acceptedLegalVersion = AppSettings.LEGAL_VERSION; accepted = true },
                            onDecline = { finishAndRemoveTask() },
                        )
                    } else {
                        if (Build.VERSION.SDK_INT >= 33) {
                            val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
                            LaunchedEffect(Unit) { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                        }
                        AppRoot(app)
                    }
                }
            }
        }
    }
}

private enum class NavTab(
    val route: String,
    @StringRes val label: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    HOME(TabRoutes.HOME, R.string.tab_home, Icons.Filled.Home, Icons.Outlined.Home),
    // 選択中は塗りつぶしの虫めがねに変え、非選択のアウトラインと形で区別できるようにする
    SEARCH(TabRoutes.SEARCH, R.string.tab_search, Icons.AutoMirrored.Filled.ManageSearch, Icons.Outlined.Search),
    FAVORITES(TabRoutes.FAVORITES, R.string.tab_favorites, Icons.Filled.Favorite, Icons.Outlined.FavoriteBorder),
    DOWNLOADS(TabRoutes.DOWNLOADS, R.string.tab_downloads, Icons.Filled.Download, Icons.Outlined.Download),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppRoot(app: KoeKoeApp) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val dest = entry?.destination
    val player by app.player.state.collectAsState()
    val openDetail = { id: Long -> nav.navigate("detail/$id") }
    // タイトルとパスは、記号を含むので Base64(URL セーフ) にしてルートに載せる
    val openList = { title: String, path: String -> nav.navigate("list/${b64(title)}/${b64(path)}") }
    val res = LocalResources.current
    val openTag = { tag: String -> openList(res.getString(R.string.tag_prefix, tag), KoeKoeApi.tagPath(tag)) }

    val showTabs = NavTab.entries.any { t -> dest?.hierarchy?.any { it.route == t.route } == true }
    val onDetail = dest?.route?.startsWith("detail/") == true
    // 再生中の小さなドックは、詳細画面以外のすべての画面に出す
    val currentId = player.currentId
    val showMini = currentId != null && !onDetail
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0), // 各画面のバーが自分でステータスバー分を確保する
        bottomBar = {
            // 下端のインセット (ホーム・戻るボタンの帯) はここで一元的に確保する
            // - タブがあるとき: NavigationBar が処理する
            // - タブがなく再生中のとき: ドックの外側ラッパーが処理する
            // - タブがなく詳細画面のとき: 詳細画面の再生バーが処理する
            Column {
                if (currentId != null && !onDetail) {
                    Box(Modifier.fillMaxWidth().then(if (showTabs) Modifier else Modifier.navigationBarsPadding())) {
                        MiniPlayer(
                            app = app,
                            currentId = currentId,
                            title = player.title,
                            isPlaying = player.isPlaying,
                            syncTick = player.syncTick,
                            onOpen = { openDetail(currentId) },
                        )
                    }
                }
                if (showTabs) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        // 横画面・カットアウトの左右の安全域を、下端のバーの中で確保する
                        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                    ) {
                        NavTab.entries.forEach { t ->
                            val isCurrent = dest?.hierarchy?.any { it.route == t.route } == true
                            NavigationBarItem(
                                selected = isCurrent,
                                onClick = {
                                    // 選択中のタブをもう一度押したら、一覧を先頭へ戻す
                                    if (isCurrent) TabReselect.events.tryEmit(t.route)
                                    else nav.navigate(t.route) {
                                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(if (isCurrent) t.selectedIcon else t.unselectedIcon, stringResource(t.label))
                                },
                                label = {
                                    Text(
                                        stringResource(t.label),
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                } else if (!showMini && !onDetail) {
                    Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars).fillMaxWidth())
                }
            }
        },
    ) { pad ->
        // 横の安全域は NavHost で一度だけ確保し、中の画面のバーが二重に足さないよう消費させる
        val horizontal = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
        NavHost(
            nav,
            startDestination = NavTab.HOME.route,
            modifier = Modifier.padding(pad).consumeWindowInsets(pad).windowInsetsPadding(horizontal).consumeWindowInsets(horizontal),
        ) {
            composable(NavTab.HOME.route) { HomeScreen(app, openDetail, onSettings = { nav.navigate("settings") }) }
            composable("settings") {
                SettingsScreen(app, onBack = { nav.popBackStack() }, onLegal = { nav.navigate("legal") })
            }
            composable("legal") { LegalScreen(onBack = { nav.popBackStack() }) }
            composable(NavTab.SEARCH.route) { SearchScreen(app, openDetail) }
            composable(NavTab.FAVORITES.route) { FavoritesScreen(app, openDetail) }
            composable(NavTab.DOWNLOADS.route) { DownloadsScreen(app, openDetail) }
            composable("detail/{id}") { e ->
                val id = e.arguments?.getString("id")?.toLongOrNull()
                if (id == null) {
                    LaunchedEffect(Unit) { nav.popBackStack() }
                    return@composable
                }
                DetailScreen(
                    app, id,
                    onBack = { nav.popBackStack() }, onTag = openTag, onList = openList,
                )
            }
            composable("list/{title}/{path}") { e ->
                val title = e.arguments?.getString("title")?.let(::unb64)
                val path = e.arguments?.getString("path")?.let(::unb64)
                if (title == null || path == null) {
                    LaunchedEffect(Unit) { nav.popBackStack() }
                    return@composable
                }
                Column {
                    BrandTopBar(title, onBack = { nav.popBackStack() })
                    VoiceListScreen(app, path, openDetail, Modifier.weight(1f))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(app: KoeKoeApp, onOpen: (Long) -> Unit, onSettings: () -> Unit) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var genre by rememberSaveable { mutableStateOf(Genre.ALL) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var showTagPicker by remember { mutableStateOf(false) }
    Column {
        BrandTopBar("KoePocket", isBrandHome = true, actions = {
            IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, stringResource(R.string.settings)) }
        })
        PrimaryTabRow(
            selectedTabIndex = selected,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary,
        ) {
            Category.entries.forEachIndexed { i, c ->
                Tab(
                    selected = i == selected,
                    onClick = { selected = i },
                    text = { Text(stringResource(c.labelRes)) },
                    selectedContentColor = MaterialTheme.colorScheme.primary,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val category = Category.entries[selected]
        // タグとジャンル (カテゴリ内の分類) は 1 行にまとめる。ジャンルとタグは排他で、タグ選択中はジャンルの選択表示を外す
        // タグは数が多いので、チップを並べず選択画面 (検索つき) から選ぶ
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            item {
                FilterChip(
                    selected = tag != null,
                    onClick = { showTagPicker = true },
                    leadingIcon = { Icon(Icons.Filled.Sell, null, Modifier.size(18.dp)) },
                    modifier = Modifier.widthIn(max = 180.dp),
                    label = {
                        Text(
                            tag?.let { stringResource(R.string.tag_prefix, it) } ?: stringResource(R.string.tag_filter),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
            if (tag != null) item {
                // 小さな × ではなく、指で押しやすい 48dp の領域にする
                IconButton(onClick = { tag = null }) {
                    Icon(Icons.Filled.Close, stringResource(R.string.tag_clear))
                }
            }
            items(Genre.entries) { g ->
                val on = tag == null && g == genre
                FilterChip(
                    selected = on,
                    onClick = { genre = g; tag = null },
                    label = { Text(stringResource(g.labelRes)) },
                    leadingIcon = if (on) {
                        { Icon(Icons.Filled.Check, null, Modifier.size(18.dp)) }
                    } else null,
                )
            }
        }
        if (showTagPicker) {
            TagPickerSheet(
                app = app,
                current = tag,
                onPick = { tag = it; showTagPicker = false },
                onDismiss = { showTagPicker = false },
            )
        }
        VoiceListScreen(app, category.path(genre, tag), onOpen, Modifier.weight(1f), reselectRoute = TabRoutes.HOME)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TagPickerSheet(app: KoeKoeApp, current: String?, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val q = query.trim()

    // タグはサイト (all_tag.php) から人気順に取得する。1ページ60件・約360ページあるので、
    // スクロールの終わりに達したときに次のページを読み込む。通信できないときは前回の1ページ目を使う
    var tags by remember { mutableStateOf(app.settings.cachedTags) }
    var nextPage by remember { mutableIntStateOf(1) }
    var hasMore by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val loadMore: () -> Unit = {
        if (!loading && hasMore) {
            loading = true
            scope.launch {
                try {
                    val page = app.api.tagsPage(nextPage)
                    if (page.isEmpty()) {
                        hasMore = false
                    } else {
                        tags = if (nextPage == 1) page else (tags + page).distinct()
                        if (nextPage == 1) app.settings.cachedTags = page
                        nextPage++
                    }
                    failed = false
                } catch (e: Exception) {
                    failed = true
                    hasMore = false
                } finally {
                    loading = false
                }
            }
        }
    }
    LaunchedEffect(Unit) { loadMore() }

    val matches = remember(tags, q) { tags.filter { q.isEmpty() || it.contains(q, ignoreCase = true) } }
    // 入力で絞っているのに候補が少ないときは、続きのページも自動で探す (入力のたびに最大10ページまで)
    var autoPages by remember(q) { mutableIntStateOf(0) }
    LaunchedEffect(q, tags.size, loading, hasMore) {
        if (q.isNotEmpty() && matches.size < 10 && hasMore && !loading && autoPages < 10) {
            autoPages++
            loadMore()
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom) },
    ) {
        SheetSystemBars()
        Column(Modifier.fillMaxHeight(0.8f).padding(horizontal = 16.dp)) {
            Text(stringResource(R.string.tag_filter), style = MaterialTheme.typography.titleMedium)
            M3SearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.tag_search_hint),
                onClear = { query = "" },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.padding(vertical = 8.dp),
            )
            // 下端の余白はシート側が処理する (二重に足さない)
            LazyColumn(Modifier.weight(1f)) {
                // 一覧にないタグも、入力してそのまま使える
                if (q.isNotEmpty() && q !in tags) item {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.tag_use, q)) },
                        leadingContent = { Icon(Icons.Filled.Search, null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { onPick(q) },
                    )
                }
                items(matches) { t ->
                    ListItem(
                        headlineContent = { Text(t) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        trailingContent = { if (t == current) Icon(Icons.Filled.Check, stringResource(R.string.selected_mark)) },
                        modifier = Modifier.clickable { onPick(t) },
                    )
                }
                item {
                    // 末尾に来たら次のページを読み込む
                    when {
                        hasMore && q.isEmpty() -> {
                            LaunchedEffect(tags.size) { loadMore() }
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(24.dp))
                            }
                        }
                        failed && tags.isEmpty() -> Text(stringResource(R.string.tag_load_failed), Modifier.padding(16.dp))
                        failed -> TextButton(onClick = { hasMore = true; loadMore() }) { Text(stringResource(R.string.tag_more_failed)) }
                    }
                }
            }
        }
    }
}

/**
 * 再生中の小さなドック (浮遊カード)。タップで詳細画面へ、右の丸いボタンで再生・一時停止。
 * 下端に進み具合を細く出す。長さが分からないときは 0 の静的なトラックのまま。
 */
@Composable
private fun MiniPlayer(
    app: KoeKoeApp,
    currentId: Long,
    title: String,
    isPlaying: Boolean,
    syncTick: Long,
    onOpen: () -> Unit,
) {
    var pos by remember { mutableLongStateOf(0) }
    var dur by remember { mutableLongStateOf(0) }
    // 画面に戻ったとき (バックグラウンドから復帰など) は、位置を読み直す
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) resumeTick++ }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(currentId, isPlaying, syncTick, resumeTick) {
        // 必ず一度読み直す。そのあと再生中 (または長さがまだ分からないとき) だけ 500ms ごとに読む
        var waits = 0
        do {
            pos = app.player.positionMs()
            dur = app.player.durationMs()
            val again = isPlaying || (dur == 0L && waits++ < 20)
            if (again) delay(500)
        } while (again)
    }
    Surface(
        onClick = onOpen,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column {
            Row(
                Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "${formatTime(pos)} / ${formatTime(dur)}",
                        // 数字の幅をそろえ、時間が変わってもドックの幅が揺れないようにする
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                FilledIconButton(
                    onClick = { if (isPlaying) app.player.pause() else app.player.resume() },
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, stringResource(R.string.play_pause))
                }
            }
            LinearProgressIndicator(
                progress = { if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth().height(3.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.outline,
                gapSize = 4.dp,
            )
        }
    }
}

private fun b64(s: String): String =
    android.util.Base64.encodeToString(s.toByteArray(), android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)

private fun unb64(s: String): String =
    String(android.util.Base64.decode(s, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING))

/** 最近使ったアプリの一覧やスクリーンショットに画面を映さない (FLAG_SECURE) かどうかを切り替える。 */
fun setSecureScreen(activity: android.app.Activity, enabled: Boolean) {
    if (enabled) activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    else activity.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
}
