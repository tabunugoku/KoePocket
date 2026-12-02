package app.tabunugoku.koepocket.ui

import androidx.compose.ui.res.stringResource
import app.tabunugoku.koepocket.R
import app.tabunugoku.koepocket.data.AppLanguage
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.tabunugoku.koepocket.KoeKoeApp
import app.tabunugoku.koepocket.data.FileStore
import app.tabunugoku.koepocket.setSecureScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(app: KoeKoeApp, onBack: () -> Unit, onLegal: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = app.settings
    var autoDownload by remember { mutableStateOf(settings.autoDownloadOnFavorite) }
    var syncFolders by remember { mutableStateOf(settings.syncFolders) }
    var treeUri by remember { mutableStateOf(settings.downloadTreeUri) }
    var disguise by remember { mutableStateOf(settings.disguiseEnabled) }
    var disguiseApp by remember { mutableStateOf(settings.disguiseAppName) }
    var disguiseTitle by remember { mutableStateOf(settings.disguiseTitle) }
    var secure by remember { mutableStateOf(settings.secureScreen) }
    var cacheCleared by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            // アプリを再起動しても読み書きできるよう、権限を永続化する
            // 永続化できないフォルダ (提供元が対応していない) が選ばれたときは、設定を変えずに戻る
            val persisted = runCatching {
                ctx.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }.isSuccess
            if (!persisted) return@rememberLauncherForActivityResult
            val old = treeUri
            if (old != uri.toString()) scope.launch { releaseTreeIfUnused(app, ctx, old) }
            settings.downloadTreeUri = uri.toString()
            treeUri = uri.toString()
        }
    }

    Column(Modifier.fillMaxSize()) {
        BrandTopBar(stringResource(R.string.settings), onBack = onBack)
        Column(Modifier.weight(1f).imePadding().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            SettingsSection(stringResource(R.string.set_section_storage)) {
                SettingSwitch(
                    title = stringResource(R.string.set_auto_dl_title),
                    description = stringResource(R.string.set_auto_dl_desc),
                    checked = autoDownload,
                ) { autoDownload = it; settings.autoDownloadOnFavorite = it }
                SettingsDivider()
                SettingSwitch(
                    title = stringResource(R.string.set_sync_title),
                    description = stringResource(R.string.set_sync_desc),
                    checked = syncFolders,
                ) {
                    syncFolders = it
                    settings.syncFolders = it
                    if (it) scope.launch { app.library.syncDownloadsFromFavorites() }
                }
                SettingsDivider()
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(stringResource(R.string.set_dl_dir), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        FileStore.displayName(ctx, treeUri),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        stringResource(R.string.set_dl_dir_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { picker.launch(null) }) { Text(stringResource(R.string.choose_folder)) }
                        if (treeUri != null) OutlinedButton(onClick = {
                            val old = treeUri
                            scope.launch { releaseTreeIfUnused(app, ctx, old) }
                            settings.downloadTreeUri = null
                            treeUri = null
                        }) {
                            Text(stringResource(R.string.reset_default))
                        }
                    }
                }
            }

            SettingsSection(stringResource(R.string.set_section_privacy)) {
                SettingSwitch(
                    title = stringResource(R.string.set_disguise_title),
                    description = stringResource(R.string.set_disguise_desc),
                    checked = disguise,
                ) { disguise = it; settings.disguiseEnabled = it }
                if (disguise) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = disguiseApp,
                            onValueChange = { disguiseApp = it; settings.disguiseAppName = it },
                            label = { Text(stringResource(R.string.disguise_app_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = disguiseTitle,
                            onValueChange = { disguiseTitle = it; settings.disguiseTitle = it },
                            label = { Text(stringResource(R.string.disguise_title_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                SettingsDivider()
                SettingSwitch(
                    title = stringResource(R.string.set_secure_title),
                    description = stringResource(R.string.set_secure_desc),
                    checked = secure,
                ) {
                    secure = it
                    settings.secureScreen = it
                    ctx.findActivity()?.let { a -> setSecureScreen(a, it) }
                }
                SettingsDivider()
                LanguageSetting()
                SettingsDivider()
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(stringResource(R.string.set_cache), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.set_cache_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { runCatching { app.api.client.cache?.evictAll() } }
                                cacheCleared = true
                            }
                        }) { Text(stringResource(R.string.clear_cache)) }
                        if (cacheCleared) Text(stringResource(R.string.cache_cleared), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }

            SettingsSection(stringResource(R.string.set_section_about)) {
                NavigationRow(stringResource(R.string.legal_link), onClick = onLegal)
            }
        }
    }
}

/** 設定の 1 グループ。見出しと、その下の面 (サーフェス) にまとめた項目。 */
@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 6.dp),
    )
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) {
        Column(content = content)
    }
}

/** グループ内の区切り線。左右を空けたインセットの細線。 */
@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
    )
}

/** 表示言語の選択。選ぶとすぐに画面が切り替わる (端末の言語設定は変えない)。 */
@Composable
private fun LanguageSetting() {
    var open by remember { mutableStateOf(false) }
    val current = AppLanguage.current()
    val systemLabel = stringResource(R.string.lang_system)
    val label = { l: AppLanguage -> l.nativeName ?: systemLabel }
    NavigationRow(
        title = stringResource(R.string.set_language),
        subtitle = label(current),
        onClick = { open = true },
    )
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(stringResource(R.string.set_language)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                    AppLanguage.entries.forEach { l ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(
                                selected = l == current,
                                role = Role.RadioButton,
                                onClick = { open = false; if (l != current) AppLanguage.apply(l) },
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = l == current, onClick = null)
                            Text(label(l), modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.close)) } },
        )
    }
}

/** 行全体をタップできる、次の画面 / 設定へ進む行。末尾に ＞ のシェブロンを付ける。 */
@Composable
private fun NavigationRow(title: String, subtitle: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 行のどこをタップしても切り替わるスイッチ項目。 */
@Composable
private fun SettingSwitch(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/**
 * 保存先に選んでいたフォルダの永続的な権限を手放す (保存先を変えたときに権限がたまらないように)。
 * そのフォルダの中に保存済みの項目が残っているときは、再生・削除ができなくなるので手放さない。
 */
private suspend fun releaseTreeIfUnused(app: KoeKoeApp, ctx: Context, tree: String?) {
    if (tree == null) return
    val inUse = withContext(Dispatchers.IO) {
        // 保存済みの項目の URI は「<フォルダの URI>/document/…」の形になる
        runCatching { app.db.dao().allDownloads().any { it.path.startsWith("$tree/document/") } }.getOrDefault(true)
    }
    if (inUse) return
    runCatching {
        ctx.contentResolver.releasePersistableUriPermission(
            Uri.parse(tree), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
    }
}

private fun Context.findActivity(): Activity? {
    var c = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
