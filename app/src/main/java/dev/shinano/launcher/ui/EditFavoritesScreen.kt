package dev.shinano.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.shinano.launcher.R
import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.EditFavoritesModel
import dev.shinano.launcher.domain.FavoritesOps
import dev.shinano.launcher.domain.IndexLayout
import dev.shinano.launcher.domain.IndexSymbol
import dev.shinano.launcher.ui.theme.SurfaceColors
import kotlinx.coroutines.launch

/**
 * `Edit favorites` 画面(SPEC-v0.2 LP5、根拠 A-07)。全画面の専用画面で、追加・外す・並べ替えをここで行う。
 *
 * - 大きな見出し `Your favorites`、説明文、**Selected**(チェックボックス + アイコン + 名前 + 右端のドラッグハンドル)、
 *   **Suggestions**(チェックなし。使用頻度の高いものに `Often used`、そうでなければ `Rarely used` の副題)、右下に `Done`。
 * - チェックで追加・外す(行のタップも同じ)。ハンドルをドラッグして並べ替え、離した時点で保存する。
 * - 右端の索引: `✓`(Selected へ)と `#`、`A`〜`Z`(Suggestions にある文字だけ)。Suggestions は使用頻度順なので、
 *   文字は、その文字で始まる最初の行へ飛ぶ(セクションの見出しはない)。
 * - 行ピッチ 56 dp、チェックボックス約 20 dp(x=44 dp)、アイコン約 38 dp(x=75 dp)、ラベル x=150 dp。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EditFavoritesScreen(
    model: EditFavoritesModel,
    progress: () -> Float,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    onCommitOrder: (List<String>) -> Unit,
    onDone: () -> Unit,
) {
    val statusInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // 並べ替え中の表示順。DataStore 側(favorites)が変わったら作り直す。
    var working by remember(model.selected) { mutableStateOf(model.selected) }
    var dragPkg by remember { mutableStateOf<String?>(null) }
    var dragDy by remember { mutableFloatStateOf(0f) }
    var indexActive by remember { mutableStateOf<IndexSymbol?>(null) }

    // 索引の飛び先(行の番号)。先頭の 3 要素: 見出し・説明・`Selected` の見出し。
    val selectedHeaderIndex = 2
    val suggestionHeaderIndex = selectedHeaderIndex + 1 + working.size
    val symbols = remember(model.suggestions) {
        IndexLayout.editSymbols(model.suggestions.mapTo(HashSet()) { it.app.initial })
    }
    fun targetIndex(s: IndexSymbol): Int? = when (s.kind) {
        IndexSymbol.Kind.SELECTED -> selectedHeaderIndex
        IndexSymbol.Kind.HEADING -> model.suggestions.indexOfFirst { it.app.initial == s.letter }
            .takeIf { it >= 0 }?.let { suggestionHeaderIndex + 1 + it }
        else -> null
    }

    Box(Modifier.fillMaxSize()) {
        // 背景: 壁紙を暗くしたもの(黒の不透明度は観察値がなく暫定 0.6)。タッチは下のホームに通さない。
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = EDIT_SCRIM_ALPHA * progress() }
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
                contentPadding = PaddingValues(
                    start = HomeMetrics.ColumnStart,
                    end = HomeMetrics.ColumnEnd,
                    top = statusInset + 80.dp,
                    bottom = navInset + 120.dp,
                ),
            ) {
                item(key = "title") {
                    BasicText(
                        text = stringResource(R.string.edit_favorites_title),
                        style = TextStyle(color = SurfaceColors.Text, fontSize = 52.sp, lineHeight = 66.sp, shadow = SurfaceColors.TextShadow),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                item(key = "desc") {
                    Column(Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp)) {
                        BasicText(
                            text = stringResource(R.string.edit_favorites_desc1),
                            style = TextStyle(color = SurfaceColors.SubText, fontSize = 14.sp, lineHeight = 20.sp, shadow = SurfaceColors.TextShadow),
                        )
                        Spacer(Modifier.height(6.dp))
                        BasicText(
                            text = stringResource(R.string.edit_favorites_desc2),
                            style = TextStyle(color = SurfaceColors.SubText, fontSize = 14.sp, lineHeight = 20.sp, shadow = SurfaceColors.TextShadow),
                        )
                    }
                }
                item(key = "selected-h") { SectionLabel(stringResource(R.string.edit_favorites_selected)) }
                items(working, key = { "s-" + it.packageName }) { app ->
                    val dragging = dragPkg == app.packageName
                    SelectedRow(
                        app = app,
                        modifier = if (dragging) Modifier.zIndex(1f).graphicsLayer { translationY = dragDy } else Modifier.animateItem(),
                        onToggle = { onRemove(app.packageName) },
                        dragModifier = Modifier.pointerInput(app.packageName) {
                            detectDragGestures(
                                onDragStart = { dragPkg = app.packageName; dragDy = 0f },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragDy += amount.y
                                    val visible = listState.layoutInfo.visibleItemsInfo
                                    val me = visible.firstOrNull { it.key == "s-" + app.packageName } ?: return@detectDragGestures
                                    val center = me.offset + me.size / 2f + dragDy
                                    val target = visible.firstOrNull {
                                        (it.key as? String)?.startsWith("s-") == true && it.key != me.key &&
                                            center >= it.offset && center < it.offset + it.size
                                    }
                                    if (target != null) {
                                        val from = working.indexOfFirst { it.packageName == app.packageName }
                                        val to = working.indexOfFirst { "s-" + it.packageName == target.key }
                                        if (from >= 0 && to >= 0) {
                                            working = FavoritesOps.move(working, from, to)
                                            dragDy += if (to > from) -target.size else target.size
                                        }
                                    }
                                },
                                onDragEnd = {
                                    val newOrder = working.map { it.packageName }
                                    dragPkg = null
                                    dragDy = 0f
                                    if (newOrder != model.selected.map { it.packageName }) onCommitOrder(newOrder)
                                },
                                onDragCancel = {
                                    dragPkg = null
                                    dragDy = 0f
                                    working = model.selected
                                },
                            )
                        },
                    )
                }
                item(key = "suggestions-h") { SectionLabel(stringResource(R.string.edit_favorites_suggestions)) }
                items(model.suggestions, key = { "g-" + it.app.packageName }) { s ->
                    SuggestionRow(
                        app = s.app,
                        subtitle = stringResource(if (s.often) R.string.edit_favorites_often else R.string.edit_favorites_rarely),
                        onToggle = { onAdd(s.app.packageName) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }

            // 右下の `Done`(約 125 × 48 dp)。列の右端(右 58 dp)・画面の下端から 60 dp。
            DoneButton(onDone, Modifier.align(Alignment.BottomEnd))
        }

        // 右端の索引(`✓` と `#`、`A`〜`Z`)。触れた記号の行へ飛ぶ。
        IndexWave(
            symbols = symbols,
            active = indexActive,
            onDown = { s -> indexActive = s; targetIndex(s)?.let { scope.launch { listState.scrollToItem(it) } } },
            onMove = { s -> indexActive = s; targetIndex(s)?.let { scope.launch { listState.scrollToItem(it) } } },
            onUp = { indexActive = null },
        )
    }
}

@Composable
internal fun SectionLabel(text: String) {
    Box(Modifier.fillMaxWidth().height(38.4.dp).padding(start = 8.dp), contentAlignment = Alignment.CenterStart) {
        BasicText(
            text = text,
            style = TextStyle(color = SurfaceColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Medium, shadow = SurfaceColors.TextShadow),
        )
    }
}

/** `Selected` の行: チェック済みのチェックボックス + アイコン + 名前 + 右端のドラッグハンドル。 */
@Composable
private fun SelectedRow(app: AppEntry, onToggle: () -> Unit, dragModifier: Modifier, modifier: Modifier = Modifier) {
    val noIndication = remember { MutableInteractionSource() }
    Row(
        modifier
            .fillMaxWidth()
            .height(EDIT_ROW_HEIGHT)
            .clickable(interactionSource = noIndication, indication = null, onClick = onToggle)
            .padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = true)
        Spacer(Modifier.width(11.dp))
        AppIcon(app.packageName, 38.dp)
        Spacer(Modifier.width(37.dp))
        BasicText(
            text = app.label,
            style = TextStyle(color = SurfaceColors.Text, fontSize = 16.sp, shadow = SurfaceColors.TextShadow),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        // ドラッグハンドル(48 dp 幅)。触れてすぐドラッグで並べ替える。
        Box(Modifier.width(48.dp).height(EDIT_ROW_HEIGHT).then(dragModifier), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(20.dp)) {
                for (i in 0..2) {
                    val y = size.height * (0.25f + 0.25f * i)
                    drawLine(SurfaceColors.SubText, Offset(0f, y), Offset(size.width, y), strokeWidth = size.height * 0.08f, cap = StrokeCap.Round)
                }
            }
        }
    }
}

/** `Suggestions` の行: 空のチェックボックス + アイコン + 名前と副題(`Often used` / `Rarely used`)。 */
@Composable
internal fun SuggestionRow(app: AppEntry, subtitle: String, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val noIndication = remember { MutableInteractionSource() }
    Row(
        modifier
            .fillMaxWidth()
            .height(EDIT_ROW_HEIGHT)
            .clickable(interactionSource = noIndication, indication = null, onClick = onToggle)
            .padding(start = 4.dp, end = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = false)
        Spacer(Modifier.width(11.dp))
        AppIcon(app.packageName, 38.dp)
        Spacer(Modifier.width(37.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                text = app.label,
                style = TextStyle(color = SurfaceColors.Text, fontSize = 16.sp, lineHeight = 22.8.sp, shadow = SurfaceColors.TextShadow),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text = subtitle,
                style = TextStyle(color = SurfaceColors.SubText, fontSize = 13.sp, lineHeight = 18.sp, shadow = SurfaceColors.TextShadow),
                maxLines = 1,
            )
        }
    }
}

/** チェックボックス(約 20 dp)。 */
@Composable
internal fun Checkbox(checked: Boolean) {
    Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val corner = CornerRadius(w * 0.2f)
        if (checked) {
            drawRoundRect(CHECK_FILL, cornerRadius = corner)
            val path = Path().apply {
                moveTo(w * 0.22f, w * 0.52f); lineTo(w * 0.43f, w * 0.72f); lineTo(w * 0.78f, w * 0.30f)
            }
            drawPath(path, CHECK_INK, style = Stroke(width = w * 0.11f, cap = StrokeCap.Round))
        } else {
            drawRoundRect(SurfaceColors.Text, topLeft = Offset(w * 0.05f, w * 0.05f), size = Size(w * 0.9f, w * 0.9f), cornerRadius = corner, style = Stroke(width = w * 0.1f))
        }
    }
}

@Composable
internal fun DoneButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val noIndication = remember { MutableInteractionSource() }
    Row(
        modifier
            .padding(end = HomeMetrics.ColumnEnd, bottom = 60.dp)
            .width(125.dp)
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(CHECK_FILL)
            .clickable(interactionSource = noIndication, indication = null, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        Canvas(Modifier.size(18.dp)) {
            val w = size.width
            val path = Path().apply { moveTo(w * 0.12f, w * 0.52f); lineTo(w * 0.40f, w * 0.78f); lineTo(w * 0.88f, w * 0.22f) }
            drawPath(path, CHECK_INK, style = Stroke(width = w * 0.12f, cap = StrokeCap.Round))
        }
        Spacer(Modifier.width(10.dp))
        BasicText(
            text = stringResource(R.string.edit_favorites_done),
            style = TextStyle(color = CHECK_INK, fontSize = 16.sp, fontWeight = FontWeight.Medium),
        )
    }
}

internal val EDIT_ROW_HEIGHT = 56.dp
internal const val EDIT_SCRIM_ALPHA = 0.6f
internal val CHECK_FILL = Color(0xFFA9B6FF)
internal val CHECK_INK = Color(0xFF232840)
