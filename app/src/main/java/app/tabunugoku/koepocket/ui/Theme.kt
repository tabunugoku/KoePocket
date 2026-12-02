package app.tabunugoku.koepocket.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import app.tabunugoku.koepocket.R

/** 性別ごとの前景色 (文字・アイコン) と背景色 (バッジ)。ライト/ダークで別の値を使う。 */
data class GenderPalette(val fg: Color, val bg: Color)

data class GenderColors(val female: GenderPalette, val male: GenderPalette, val couple: GenderPalette)

private val LightGenderColors = GenderColors(
    female = GenderPalette(fg = Color(0xFFA81D5E), bg = Color(0xFFFFE0EC)),
    male = GenderPalette(fg = Color(0xFF14539E), bg = Color(0xFFDCEBFF)),
    couple = GenderPalette(fg = Color(0xFF5F3599), bg = Color(0xFFECE1FF)),
)

private val DarkGenderColors = GenderColors(
    female = GenderPalette(fg = Color(0xFFFF94C2), bg = Color(0x2EFF82B6)),
    male = GenderPalette(fg = Color(0xFF8FC0FF), bg = Color(0x2E8FC0FF)),
    couple = GenderPalette(fg = Color(0xFFCFAFFF), bg = Color(0x2ECFAFFF)),
)

val LocalGenderColors = staticCompositionLocalOf { LightGenderColors }

private val LightColors = lightColorScheme(
    primary = Color(0xFF0D3562),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD5E4FA),
    onPrimaryContainer = Color(0xFF062345),
    secondary = Color(0xFFB81E64),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFD8E6),
    onSecondaryContainer = Color(0xFF410020),
    tertiary = Color(0xFF6B4C8C),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFECE1FF),
    onTertiaryContainer = Color(0xFF250E44),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFDF8FA),
    onBackground = Color(0xFF1B1B21),
    surface = Color(0xFFFDF8FA),
    onSurface = Color(0xFF1B1B21),
    surfaceVariant = Color(0xFFEDE2E8),
    onSurfaceVariant = Color(0xFF4B454F),
    surfaceDim = Color(0xFFE0D7DD),
    surfaceBright = Color(0xFFFDF8FA),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F1F5),
    surfaceContainer = Color(0xFFF2EAF0),
    surfaceContainerHigh = Color(0xFFECE3EA),
    surfaceContainerHighest = Color(0xFFE5DCE4),
    outline = Color(0xFF7C7480),
    outlineVariant = Color(0xFFCFC5CE),
    inverseSurface = Color(0xFF302E34),
    inverseOnSurface = Color(0xFFF4EFF4),
    inversePrimary = Color(0xFFA5C8FF),
    surfaceTint = Color(0xFF0D3562),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFF82B6),
    onPrimary = Color(0xFF4B0024),
    primaryContainer = Color(0xFF6E1140),
    onPrimaryContainer = Color(0xFFFFD8E6),
    secondary = Color(0xFFA5C8FF),
    onSecondary = Color(0xFF002F65),
    secondaryContainer = Color(0xFF1D4374),
    onSecondaryContainer = Color(0xFFD5E4FA),
    tertiary = Color(0xFFCFAFFF),
    onTertiary = Color(0xFF381E5A),
    tertiaryContainer = Color(0xFF4F3573),
    onTertiaryContainer = Color(0xFFECE1FF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0D141F),
    onBackground = Color(0xFFE5E9F2),
    surface = Color(0xFF0D141F),
    onSurface = Color(0xFFE5E9F2),
    surfaceVariant = Color(0xFF212E42),
    onSurfaceVariant = Color(0xFFBCC5D6),
    surfaceDim = Color(0xFF080E17),
    surfaceBright = Color(0xFF2E3D54),
    surfaceContainerLowest = Color(0xFF080E17),
    surfaceContainerLow = Color(0xFF131C2B),
    surfaceContainer = Color(0xFF182334),
    surfaceContainerHigh = Color(0xFF212E42),
    surfaceContainerHighest = Color(0xFF2A3950),
    outline = Color(0xFF8691A4),
    outlineVariant = Color(0xFF34435A),
    inverseSurface = Color(0xFFE5E9F2),
    inverseOnSurface = Color(0xFF1B2433),
    inversePrimary = Color(0xFF9E1F5C),
    surfaceTint = Color(0xFFFF82B6),
)

@Composable
fun KoePocketTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    CompositionLocalProvider(
        LocalGenderColors provides if (dark) DarkGenderColors else LightGenderColors,
    ) {
        MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, content = content)
    }
}

/** 上部のバー (ホーム・一覧・詳細など) の色。サーフェスの階調で、スクロール時は一段濃くする。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun brandBarColors() = TopAppBarDefaults.topAppBarColors(
    containerColor = MaterialTheme.colorScheme.surface,
    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    titleContentColor = MaterialTheme.colorScheme.onSurface,
    navigationIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
)

/**
 * 下から出るシート ([ModalBottomSheet]) の中身の先頭で呼ぶ。
 * シートは別ウィンドウで、3 ボタン操作のとき、システムが下の帯 (ホーム・戻るボタン) に白い半透明の膜を重ねる。
 * その膜をやめて、シートの色のまま、テーマに合わせた明暗のアイコンで見えるようにする。
 */
@Composable
fun SheetSystemBars() {
    val view = LocalView.current
    val dark = isSystemInDarkTheme()
    SideEffect {
        val window = ((view as? DialogWindowProvider) ?: (view.parent as? DialogWindowProvider))?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !dark
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrandTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    isBrandHome: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        // 上の安全域 (ステータスバー) と、横の安全域 (横画面・カットアウト) だけを確保する
        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isBrandHome) {
                    Box(Modifier.size(10.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = if (isBrandHome) FontWeight.Bold else null,
                )
            }
        },
        actions = actions,
        navigationIcon = {
            if (onBack != null) IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
            }
        },
        colors = brandBarColors(),
    )
}

/**
 * 画面共通のピル型の検索欄。枠線なし、[MaterialTheme.colorScheme] の surfaceContainerHigh 背景、
 * 左に検索アイコン、入力があるときだけ右にクリアボタンを出す。
 * 余白は呼び出し側が [modifier] で決める。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun M3SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    // 枠線はフォーカス時に太く主色にして、入力中の欄を分かりやすくする (outline は非テキストの 3:1 以上を満たす)
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    TextField(
        value = value,
        interactionSource = interaction,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = {
            if (value.isNotEmpty()) IconButton(onClick = onClear) {
                Icon(Icons.Filled.Clear, stringResource(R.string.clear))
            }
        },
        shape = RoundedCornerShape(28.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = container,
            unfocusedContainerColor = container,
            disabledContainerColor = container,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
        ),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(28.dp),
            ),
    )
}
