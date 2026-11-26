package dev.shinano.launcher.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.R
import dev.shinano.launcher.data.WidgetApp
import dev.shinano.launcher.data.WidgetProvider
import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.IndexLayout
import dev.shinano.launcher.domain.IndexSymbol
import dev.shinano.launcher.ui.theme.SurfaceColors
import kotlinx.coroutines.launch

/**
 * `Select a widget` 画面(SPEC-v0.2 PU4、根拠 F-03)。全画面の専用画面。
 *
 * 大きな見出し、説明、`Suggestions` の下に**ウィジェットを持つアプリの一覧**(アイコン 38 dp(x=41 dp)、名前 x=92 dp、`N Widgets`、
 * 行ピッチ 56 dp)。アプリを押すと、ウィジェットのプレビューが下に開き、選ぶと追加される。右端の索引は、ウィジェットのあるアプリの頭文字だけ。
 * `Edit <App> pop-up` の上に重なる(重なる間、下の画面は消える)。
 */
@Composable
fun SelectWidgetScreen(
    apps: List<WidgetApp>,
    appsByPackage: Map<String, AppEntry>,
    progress: () -> Float,
    onSelect: (WidgetProvider) -> Unit,
) {
    val statusInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf<String?>(null) }
    var indexActive by remember { mutableStateOf<IndexSymbol?>(null) }

    fun labelOf(a: WidgetApp) = appsByPackage[a.packageName]?.label ?: a.packageName
    fun initialOf(a: WidgetApp): Char = appsByPackage[a.packageName]?.initial
        ?: labelOf(a).firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' } ?: '#'
    val symbols = remember(apps) { IndexLayout.editSymbols(apps.mapTo(HashSet()) { initialOf(it) }).filter { it.kind == IndexSymbol.Kind.HEADING } }
    // 先頭の 3 要素: 見出し・説明・`Suggestions` の見出し。
    fun targetIndex(s: IndexSymbol): Int? =
        apps.indexOfFirst { initialOf(it) == s.letter }.takeIf { it >= 0 }?.let { 3 + it }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = OPAQUE_SCRIM * progress() }
                .background(Color.Black)
                .pointerInput(Unit) { detectTapGestures { } },
        )
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                alpha = progress()
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = HomeMetrics.ColumnStart, end = HomeMetrics.ColumnEnd, top = statusInset + 80.dp, bottom = navInset + 40.dp),
            ) {
                item(key = "title") {
                    BasicText(
                        text = stringResource(R.string.select_widget_title),
                        style = TextStyle(color = SurfaceColors.Text, fontSize = 52.sp, lineHeight = 66.sp, shadow = SurfaceColors.TextShadow),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                item(key = "desc") {
                    BasicText(
                        text = stringResource(R.string.select_widget_desc),
                        style = TextStyle(color = SurfaceColors.SubText, fontSize = 14.sp, lineHeight = 20.sp, shadow = SurfaceColors.TextShadow),
                        modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
                    )
                }
                item(key = "suggestions-h") { SectionLabel(stringResource(R.string.edit_favorites_suggestions)) }
                items(apps, key = { it.packageName }) { app ->
                    WidgetAppRow(
                        pkg = app.packageName,
                        label = labelOf(app),
                        count = app.providers.size,
                        expanded = expanded == app.packageName,
                        onToggle = { expanded = if (expanded == app.packageName) null else app.packageName },
                    )
                    if (expanded == app.packageName) {
                        Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 12.dp)) {
                            app.providers.forEach { p -> WidgetPreviewCard(p, onClick = { onSelect(p) }) }
                        }
                    }
                }
            }
        }
        IndexWave(
            symbols = symbols,
            active = indexActive,
            onDown = { s -> indexActive = s; targetIndex(s)?.let { scope.launch { listState.scrollToItem(it) } } },
            onMove = { s -> indexActive = s; targetIndex(s)?.let { scope.launch { listState.scrollToItem(it) } } },
            onUp = { indexActive = null },
        )
    }
}

/** アプリの行: アイコン 38 dp(x=41 dp)、名前 x=92 dp、`N Widgets`、ピッチ 56 dp。 */
@Composable
private fun WidgetAppRow(pkg: String, label: String, count: Int, expanded: Boolean, onToggle: () -> Unit) {
    val noIndication = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .height(EDIT_ROW_HEIGHT)
            .clickable(interactionSource = noIndication, indication = null, onClick = onToggle)
            .padding(start = 1.dp, end = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(pkg, 38.dp)
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                text = label,
                style = TextStyle(color = SurfaceColors.Text, fontSize = 16.sp, lineHeight = 22.8.sp, shadow = SurfaceColors.TextShadow),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text = if (count == 1) stringResource(R.string.select_widget_count_one) else stringResource(R.string.select_widget_count_many, count),
                style = TextStyle(color = SurfaceColors.SubText, fontSize = 13.sp, lineHeight = 18.sp, shadow = SurfaceColors.TextShadow),
            )
        }
        BasicText(text = if (expanded) "⌃" else "⌄", style = TextStyle(color = SurfaceColors.SubText, fontSize = 16.sp))
    }
}

/** 開いたアプリの 1 件: プレビューの画像(提供元が持つ画像。なければアイコン)、名前、大きさ。押すと追加される。 */
@Composable
private fun WidgetPreviewCard(provider: WidgetProvider, onClick: () -> Unit) {
    val noIndication = remember { MutableInteractionSource() }
    val preview = remember(provider) {
        AppContainer.widgetHost.preview(provider.info)?.let { d ->
            runCatching {
                val w = d.intrinsicWidth.coerceIn(1, PREVIEW_MAX_PX)
                val h = (d.intrinsicHeight * (w.toFloat() / d.intrinsicWidth.coerceAtLeast(1))).toInt().coerceIn(1, PREVIEW_MAX_PX)
                d.toBitmap(w, h).asImageBitmap()
            }.getOrNull()
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(PREVIEW_FILL)
            .clickable(interactionSource = noIndication, indication = null, onClick = onClick)
            .padding(16.dp),
    ) {
        if (preview != null) {
            Image(
                bitmap = preview,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp),
            )
            Spacer(Modifier.height(10.dp))
        }
        BasicText(text = provider.label, style = TextStyle(color = SurfaceColors.Text, fontSize = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicText(text = provider.sizeCells, style = TextStyle(color = SurfaceColors.SubText, fontSize = 13.sp))
    }
}

/** 背景の暗さは `Edit favorites` と同じ(観察値はなく暫定)。下の `Edit <App> pop-up` は、重なる間は消える。 */
private const val OPAQUE_SCRIM = 0.6f
private const val PREVIEW_MAX_PX = 720
private val PREVIEW_FILL = Color(0xFF222D47)
