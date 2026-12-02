package app.tabunugoku.koepocket.ui

import androidx.compose.ui.res.stringResource
import app.tabunugoku.koepocket.R
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tabunugoku.koepocket.KoeKoeApp
import app.tabunugoku.koepocket.data.KoeKoeApi

private const val HISTORY_SCOPE = "search"

/** 検索で絞り込める性別。[key] は一覧の項目の gender (icon_female 等) と、[g] はサイトの検索の g パラメータ。 */
private enum class SearchGender(@StringRes val labelRes: Int, val key: String, val g: Int) {
    FEMALE(R.string.cat_female, "female", 1), MALE(R.string.cat_male, "male", 2), COUPLE(R.string.cat_couple, "couple", 3)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(app: KoeKoeApp, onOpen: (Long) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    // 選んだ性別 (ビット: 1=女性, 2=男性, 4=カップル)。何も選ばなければ全員が対象
    var genderBits by rememberSaveable { mutableIntStateOf(0) }
    var history by remember { mutableStateOf(app.history.get(HISTORY_SCOPE)) }
    val keyboard = LocalSoftwareKeyboardController.current
    // 履歴の一覧も、タブの再タップで先頭へ戻す
    val historyScroll = rememberScrollState()
    ScrollToTopOnReselect(TabRoutes.SEARCH, historyScroll)
    val search: (String) -> Unit = { q ->
        input = q
        submitted = q.trim()
        if (submitted.isNotEmpty()) history = app.history.add(HISTORY_SCOPE, submitted)
        keyboard?.hide()
    }
    val selected = SearchGender.entries.filter { genderBits and (1 shl it.ordinal) != 0 }

    Column(Modifier.fillMaxSize().imePadding()) {
        BrandTopBar(stringResource(R.string.tab_search))
        M3SearchField(
            value = input,
            onValueChange = { input = it },
            placeholder = stringResource(R.string.keyword_hint),
            onClear = { input = ""; submitted = "" },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search(input) }),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        // 性別 (複数選択可)。検索結果をこの性別だけに絞る
        FlowRow(
            Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchGender.entries.forEach { gnd ->
                val on = gnd in selected
                FilterChip(
                    selected = on,
                    onClick = { genderBits = genderBits xor (1 shl gnd.ordinal) },
                    label = { Text(stringResource(gnd.labelRes)) },
                    leadingIcon = if (on) {
                        { Icon(Icons.Filled.Check, null, Modifier.size(18.dp)) }
                    } else null,
                )
            }
        }
        Spacer(Modifier.height(4.dp))

        if (submitted.isEmpty()) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(historyScroll)) {
                if (history.isEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 48.dp, start = 24.dp, end = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Filled.Search,
                            null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(stringResource(R.string.search_prompt), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                        Text(
                            stringResource(R.string.search_empty_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    HistoryList(
                        history = history,
                        onPick = search,
                        onRemove = { history = app.history.remove(HISTORY_SCOPE, it) },
                        onClear = { history = app.history.clear(HISTORY_SCOPE) },
                    )
                }
            }
        } else {
            // 1種類だけならサイト側で絞る (速い)。2種類以上はサイトが対応していないので、取得した結果をアプリ側で絞る。
            // 3種類すべては絞り込みなしと同じ
            val onlyOne = selected.singleOrNull()
            val clientFilter = if (selected.size == 2) selected.map { it.key }.toSet() else emptySet()
            VoiceListScreen(
                app, KoeKoeApi.searchPath(submitted, onlyOne?.g), onOpen,
                Modifier.weight(1f), genders = clientFilter, reselectRoute = TabRoutes.SEARCH,
            )
        }
    }
}
