package dev.shinano.launcher.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.R
import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.IndexLayout
import dev.shinano.launcher.domain.IndexPhase
import dev.shinano.launcher.domain.IndexSymbol
import dev.shinano.launcher.domain.UsageChannel
import dev.shinano.launcher.ui.theme.HomeColors

/** 全アプリ一覧の見出しの高さと文字(SPEC-v0.2 DR2): 高さ 43.2 dp、約 21 sp。 */
private val HeadingHeight = 43.2.dp

/** Shinano 自身のセクション(IX8)の見出しの記号。見出しの文字(`#`、`A`〜`Z`)と衝突しない。 */
private const val OWN_SECTION = '○'

private sealed interface Entry {
    val section: Char
    val key: String

    data class Header(val heading: Char) : Entry {
        override val section get() = heading
        override val key get() = "h-$heading"
    }

    data class App(val app: AppEntry, override val section: Char) : Entry {
        override val key get() = "a-${app.packageName}"
    }

    data object OwnHeader : Entry {
        override val section get() = OWN_SECTION
        override val key get() = "own-h"
    }

    data object OwnItem : Entry {
        override val section get() = OWN_SECTION
        override val key get() = "own-i"
    }
}

/**
 * 全アプリ一覧(SPEC-v0.2 第5.3節 DR1〜DR5、IX6・IX7)。ホームの上に重なる Compose の状態で、[progress] が開閉(0〜1。描画のときだけ読む)。
 *
 * - 見出し(`#`、`A`〜`Z`。該当のないものは出さない)→ そのセクションのアプリ、の繰り返し。末尾に Shinano のセクション(IX8)。
 * - 索引に触れている間([IndexPhase.Touching])は、**触れている文字のセクションだけ**を表示する(スクロールなし。
 *   文字が変わった次のフレームで入れ替える)。見出しの上端は y=258.8 dp(一覧の終端ではそれ以上上がらず、下がる)。
 *   離す([IndexPhase.Browsing])と、前後のセクションが約 220 ms でフェードインして連続した一覧になり、右下に検索ボタンが出る。
 * - 背景は黒の不透明度 約 0.28 で暗くする(IX6)。タッチは下のホームに通さない。
 */
@Composable
fun AllAppsOverlay(
    state: HomeUiState,
    progress: () -> Float,
    onLaunch: (String, UsageChannel) -> Unit,
    onAddFavorite: (String) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onAppInfo: (String) -> Unit,
    onUninstall: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
) {
    val sections = state.sections
    val entries = remember(sections) {
        buildList<Entry> {
            sections.forEach { (h, apps) ->
                add(Entry.Header(h))
                apps.forEach { add(Entry.App(it, h)) }
            }
            add(Entry.OwnHeader)
            add(Entry.OwnItem)
        }
    }
    val headerIndex = remember(entries) {
        buildMap<Char, Int> { entries.forEachIndexed { i, e -> if (e is Entry.Header || e is Entry.OwnHeader) put(e.section, i) } }
    }

    val touching: IndexSymbol? = state.nav.touching
    val browsing = state.nav.index is IndexPhase.Browsing
    // 触れている記号の見出し。`☆`(ホームへ戻る)のときは null で、一覧は何も出さない。
    val target: Char? = when (touching?.kind) {
        IndexSymbol.Kind.HEADING -> touching.letter
        IndexSymbol.Kind.OWN -> OWN_SECTION
        else -> null
    }

    val listState = rememberLazyListState()
    LaunchedEffect(target) {
        target?.let { t -> headerIndex[t]?.let { listState.scrollToItem(it) } }
    }

    // 触れている間は、触れている文字以外のセクションを描かない。離したら約 220 ms でフェードイン(IX7)。
    val othersAlpha = remember { Animatable(if (touching != null) 0f else 1f) }
    LaunchedEffect(touching != null) {
        if (touching != null) othersAlpha.snapTo(0f) else othersAlpha.animateTo(1f, tween(220))
    }

    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val statusInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    Box(Modifier.fillMaxSize()) {
        // 背景の暗幕。タッチは下のホームに通さない。
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = SCRIM_MAX_ALPHA * progress() }
                .background(Color.Black)
                .pointerInput(Unit) { detectTapGestures { } },
        )

        Box(
            Modifier.fillMaxSize().graphicsLayer {
                alpha = progress()
                compositingStrategy = CompositingStrategy.ModulateAlpha // 全面のオフスクリーンバッファを作らない(GPU メモリの節約)
            },
        ) {
            val results = state.searchResults
            if (results != null) {
                // 暫定(M8 で置き換える)の検索結果: 見出し・索引なしの平坦な一覧。
                LazyColumn(
                    modifier = Modifier.fillMaxSize().imePadding(),
                    contentPadding = PaddingValues(
                        start = HomeMetrics.ColumnStart,
                        end = HomeMetrics.ColumnEnd,
                        top = statusInset + 72.dp,
                        bottom = navInset,
                    ),
                ) {
                    items(results, key = { "r-" + it.packageName }) { app ->
                        AppRowWithMenu(app, state, UsageChannel.SEARCH, onLaunch, onAddFavorite, onRemoveFavorite, onAppInfo, onUninstall)
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().then(if (state.searching) Modifier.imePadding() else Modifier),
                    contentPadding = PaddingValues(
                        start = HomeMetrics.ColumnStart,
                        end = HomeMetrics.ColumnEnd,
                        top = if (state.searching) statusInset + 72.dp else IndexLayout.HEADING_TOP.dp,
                        bottom = navInset,
                    ),
                ) {
                    items(entries, key = { it.key }) { e ->
                        val dim = Modifier.graphicsLayer {
                            alpha = if (e.section == target) 1f else othersAlpha.value
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        }
                        when (e) {
                            is Entry.Header -> SectionHeading(e.heading.toString(), dim)
                            is Entry.OwnHeader -> SectionHeading(stringResource(R.string.own_section_title), dim)
                            is Entry.OwnItem -> OwnItem(dim)
                            is Entry.App -> Box(dim) {
                                AppRowWithMenu(e.app, state, UsageChannel.HOME, onLaunch, onAddFavorite, onRemoveFavorite, onAppInfo, onUninstall)
                            }
                        }
                    }
                }
            }

            if (state.searching) {
                Box(Modifier.padding(top = statusInset + 4.dp, start = 24.dp, end = 24.dp)) {
                    val searchState = rememberTextFieldState()
                    SearchBar(searchState, onQueryChange = onQueryChange, onSearch = onSearch)
                }
            } else {
                SearchButton(visible = browsing, onClick = onOpenSearch, modifier = Modifier.align(Alignment.BottomEnd))
            }
        }
    }
}

@Composable
private fun AppRowWithMenu(
    app: AppEntry,
    state: HomeUiState,
    channel: UsageChannel,
    onLaunch: (String, UsageChannel) -> Unit,
    onAddFavorite: (String) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onAppInfo: (String) -> Unit,
    onUninstall: (String) -> Unit,
) {
    // 長押しは v0.3 の小さなメニューのまま(M9 でボトムシートに置き換える)。
    val favorite = if (app.packageName in state.favoritePackages) {
        MenuItem(stringResource(R.string.menu_remove_favorite)) { onRemoveFavorite(app.packageName) }
    } else {
        MenuItem(stringResource(R.string.menu_add_favorite)) { onAddFavorite(app.packageName) }
    }
    FavoriteRow(
        app = app,
        onClick = { onLaunch(app.packageName, channel) },
        menuItems = listOf(
            favorite,
            MenuItem(stringResource(R.string.menu_app_info)) { onAppInfo(app.packageName) },
            MenuItem(stringResource(R.string.menu_uninstall)) { onUninstall(app.packageName) },
        ),
    )
}

/** 見出し(DR2): 高さ 43.2 dp、約 21 sp、白(影つき)、文字の左端は列の左から 8 dp(x≈48 dp)。 */
@Composable
private fun SectionHeading(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(HeadingHeight).padding(start = 8.dp), contentAlignment = Alignment.CenterStart) {
        BasicText(
            text = text,
            style = TextStyle(color = HomeColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Medium, shadow = HomeColors.TextShadow),
            maxLines = 1,
        )
    }
}

/**
 * Shinano のセクションの項目 `Shinano settings`(IX8)。設定画面(SettingsActivity)は M13 で入るので、それまでは何も起きない。
 * ラベルの位置は行と同じ(列の左から 70 dp)。アイコンは付けない。
 */
@Composable
private fun OwnItem(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(HomeMetrics.RowHeight).padding(start = HomeMetrics.RowLabelStart), contentAlignment = Alignment.CenterStart) {
        BasicText(
            text = stringResource(R.string.own_settings_item),
            style = TextStyle(color = HomeColors.Text, fontSize = 16.sp, shadow = HomeColors.TextShadow),
            maxLines = 1,
        )
    }
}

/** 右下の検索ボタン(IX7): 円形 56 dp、列の右端(右 58 dp)・画面の下端から 60 dp。離したあとにフェードインする。 */
@Composable
private fun SearchButton(visible: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(200), label = "searchButton")
    if (alpha <= 0f) return
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .padding(end = HomeMetrics.ColumnEnd, bottom = 60.dp)
            .size(56.dp)
            .graphicsLayer { this.alpha = alpha }
            .clip(CircleShape)
            .background(Color(0xE6232840))
            .clickable(interactionSource = interaction, indication = null, enabled = visible, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(24.dp)) {
            val w = size.width
            drawCircle(Color.White, radius = w * 0.32f, center = Offset(w * 0.43f, w * 0.43f), style = Stroke(width = w * 0.09f))
            drawLine(Color.White, Offset(w * 0.67f, w * 0.67f), Offset(w * 0.9f, w * 0.9f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
        }
    }
}

private const val SCRIM_MAX_ALPHA = 0.28f
