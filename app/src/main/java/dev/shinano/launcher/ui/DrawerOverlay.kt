package dev.shinano.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.R
import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.AppGrouping
import dev.shinano.launcher.ui.theme.LauncherColors
import kotlinx.coroutines.launch

/**
 * Home の上に重なるドロワー(F3)。別画面ではなく Compose の状態。
 * [progress] は開閉アニメーション(0〜1)。開くとき背景を [progress] に応じて暗くする(5.1)。
 * [backProgress] は予測型バックのプレビュー進捗(0〜1)。
 */
@Composable
fun DrawerOverlay(
    state: HomeUiState,
    progress: Float,
    backProgress: Float,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onLaunch: (String) -> Unit,
    onAddFavorite: (String) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onAppInfo: (String) -> Unit,
    onUninstall: (String) -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        // 背景のフェード。タッチは下の Home に通さない(閉じる操作は BACK のみ)。
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = SCRIM_MAX_ALPHA * progress }
                .background(LauncherColors.Scrim)
                .pointerInput(Unit) { detectTapGestures { } },
        )
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = size.width * (1f - progress) + backProgress * 48.dp.toPx()
                    val scale = 1f - 0.05f * backProgress
                    scaleX = scale
                    scaleY = scale
                }
                .background(LauncherColors.Background)
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            DrawerContent(state, onQueryChange, onSearch, onLaunch, onAddFavorite, onRemoveFavorite, onAppInfo, onUninstall)
        }
    }
}

@Composable
private fun DrawerContent(
    state: HomeUiState,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onLaunch: (String) -> Unit,
    onAddFavorite: (String) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onAppInfo: (String) -> Unit,
    onUninstall: (String) -> Unit,
) {
    // 入力欄の値は TextFieldState が同期的に持つ(非同期の StateFlow 経由だとカーソルが跳ぶため)。閉じると破棄される。
    val searchState = rememberTextFieldState()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // 索引をなぞっている間だけ、飛び先の頭文字を画面中央に大きく出す(S1)。
    var guideLetter by remember { mutableStateOf<Char?>(null) }
    val results = state.searchResults
    val sections = state.sections

    // 見出しの LazyColumn 上の位置(見出し 1 + 項目数)。索引の頭出しに使う。
    val headerIndex = remember(sections) {
        var i = 0
        buildMap<Char, Int> { sections.forEach { (h, apps) -> put(h, i); i += 1 + apps.size } }
    }

    @Composable
    fun menuFor(app: AppEntry): List<MenuItem> {
        val favorite = if (app.packageName in state.favoritePackages) {
            MenuItem(stringResource(R.string.menu_remove_favorite)) { onRemoveFavorite(app.packageName) }
        } else {
            MenuItem(stringResource(R.string.menu_add_favorite)) { onAddFavorite(app.packageName) }
        }
        return listOf(
            favorite,
            MenuItem(stringResource(R.string.menu_app_info)) { onAppInfo(app.packageName) },
            MenuItem(stringResource(R.string.menu_uninstall)) { onUninstall(app.packageName) },
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        SearchBar(
            state = searchState,
            onQueryChange = onQueryChange,
            onSearch = onSearch,
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(end = if (results == null) INDEX_WIDTH else 0.dp),
            ) {
                if (results != null) {
                    if (results.isEmpty()) {
                        item(key = "empty") {
                            BasicText(
                                text = stringResource(R.string.search_no_result),
                                style = TextStyle(color = LauncherColors.SubText, fontSize = 16.sp),
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                    items(results, key = { "a-" + it.packageName }) { app ->
                        AppRow(app, onClick = { onLaunch(app.packageName) }, menuItems = menuFor(app))
                    }
                } else {
                    sections.forEach { (heading, apps) ->
                        item(key = "h-$heading") { SectionHeader(heading) }
                        items(apps, key = { "a-" + it.packageName }) { app ->
                            AppRow(app, onClick = { onLaunch(app.packageName) }, menuItems = menuFor(app))
                        }
                    }
                }
            }
            // 索引は検索中は隠す(F5)。
            if (results == null && headerIndex.isNotEmpty()) {
                IndexBar(
                    present = headerIndex.keys,
                    onSelect = { letter ->
                        val target = resolveHeading(letter, headerIndex.keys)
                        guideLetter = target
                        headerIndex[target]?.let { index -> scope.launch { listState.scrollToItem(index) } }
                    },
                    onRelease = { guideLetter = null },
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
            guideLetter?.let { IndexGuide(it, Modifier.align(Alignment.Center)) }
        }
    }
}

/** 頭出しガイド(S1)。タッチは受けない。 */
@Composable
private fun IndexGuide(letter: Char, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(112.dp)
            .background(LauncherColors.Highlight),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = letter.toString(),
            style = TextStyle(color = LauncherColors.OnBackground, fontSize = 72.sp, fontWeight = FontWeight.Bold),
        )
    }
}

@Composable
private fun SectionHeader(heading: Char) {
    BasicText(
        text = heading.toString(),
        style = TextStyle(color = LauncherColors.SubText, fontSize = 14.sp, fontWeight = FontWeight.Bold),
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .padding(start = 16.dp, top = 8.dp),
    )
}

/** 押された頭文字に見出しがなければ、直後の見出し(なければ最後の見出し)へ寄せる。 */
internal fun resolveHeading(letter: Char, present: Set<Char>): Char {
    val order = AppGrouping.headings
    return order.drop(order.indexOf(letter)).firstOrNull { it in present }
        ?: order.last { it in present }
}

private const val SCRIM_MAX_ALPHA = 0.4f
private val INDEX_WIDTH = 32.dp
