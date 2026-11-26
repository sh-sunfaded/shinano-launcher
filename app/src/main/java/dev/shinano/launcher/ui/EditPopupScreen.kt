package dev.shinano.launcher.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.R
import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.EditPopupModel
import dev.shinano.launcher.domain.IndexLayout
import dev.shinano.launcher.domain.IndexSymbol
import dev.shinano.launcher.ui.theme.SurfaceColors
import kotlinx.coroutines.launch

/**
 * `Edit <App> pop-up` 画面(SPEC-v0.2 PU3、根拠 F-01)。全画面の専用画面。部品は `Edit favorites`(LP5)と共通。
 *
 * 上から: 大きな見出し(`Edit <App> pop-up`。2 行)/ **Widgets**(`+ Add widget` の行と、置いたウィジェット。右端の × で外す)/
 * **Selected**(`<App> shortcuts` を 1 件にまとめた行と、足したアプリ。チェックで出す/出さない)/ **Suggestions**(ほかのアプリ。使用頻度順。
 * チェックでポップアップに足す)。右下に `Done`、右端に索引(`✓` と `#`、`A`〜`Z`)。
 */
@Composable
fun EditPopupScreen(
    model: EditPopupModel,
    shortcutsSubtitle: String?,
    progress: () -> Float,
    onToggleShortcuts: () -> Unit,
    onAddApp: (String) -> Unit,
    onRemoveApp: (String) -> Unit,
    onAddWidget: () -> Unit,
    onRemoveWidget: (Int) -> Unit,
    onDone: () -> Unit,
) {
    val statusInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var indexActive by remember { mutableStateOf<IndexSymbol?>(null) }

    // 索引の飛び先。先頭から: 見出し・`Widgets` の見出し・`Add widget`・ウィジェット × n・`Selected` の見出し・ショートカットの行・足したアプリ × n・`Suggestions` の見出し。
    val selectedHeaderIndex = 3 + model.widgets.size
    val suggestionHeaderIndex = selectedHeaderIndex + 2 + model.selectedApps.size
    val symbols = remember(model.suggestions) { IndexLayout.editSymbols(model.suggestions.mapTo(HashSet()) { it.app.initial }) }
    fun targetIndex(s: IndexSymbol): Int? = when (s.kind) {
        IndexSymbol.Kind.SELECTED -> selectedHeaderIndex
        IndexSymbol.Kind.HEADING -> model.suggestions.indexOfFirst { it.app.initial == s.letter }
            .takeIf { it >= 0 }?.let { suggestionHeaderIndex + 1 + it }
        else -> null
    }

    Box(Modifier.fillMaxSize()) {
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
                        text = stringResource(R.string.edit_popup_title, model.host.label),
                        style = TextStyle(color = SurfaceColors.Text, fontSize = 52.sp, lineHeight = 66.sp, shadow = SurfaceColors.TextShadow),
                        modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
                    )
                }
                item(key = "widgets-h") { SectionLabel(stringResource(R.string.edit_popup_widgets)) }
                item(key = "add-widget") { AddWidgetRow(onAddWidget) }
                items(model.widgets, key = { "w-$it" }) { id -> WidgetRow(id, onRemove = { onRemoveWidget(id) }) }
                item(key = "selected-h") { SectionLabel(stringResource(R.string.edit_favorites_selected)) }
                item(key = "shortcuts") {
                    ChoiceRow(
                        app = model.host,
                        title = stringResource(R.string.edit_popup_shortcuts, model.host.label),
                        subtitle = shortcutsSubtitle ?: stringResource(R.string.edit_popup_shortcuts_subtitle),
                        checked = model.shortcutsOn,
                        onToggle = onToggleShortcuts,
                    )
                }
                items(model.selectedApps, key = { "s-" + it.packageName }) { app ->
                    ChoiceRow(app, app.label, null, checked = true, onToggle = { onRemoveApp(app.packageName) })
                }
                item(key = "suggestions-h") { SectionLabel(stringResource(R.string.edit_favorites_suggestions)) }
                items(model.suggestions, key = { "g-" + it.app.packageName }) { s ->
                    SuggestionRow(
                        app = s.app,
                        subtitle = stringResource(if (s.often) R.string.edit_favorites_often else R.string.edit_favorites_rarely),
                        onToggle = { onAddApp(s.app.packageName) },
                    )
                }
            }
            DoneButton(onDone, Modifier.align(Alignment.BottomEnd))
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

/** `+ Add widget` の行(押すと `Select a widget`)。 */
@Composable
private fun AddWidgetRow(onClick: () -> Unit) {
    val noIndication = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .height(EDIT_ROW_HEIGHT)
            .clickable(interactionSource = noIndication, indication = null, onClick = onClick)
            .padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(20.dp)) {
            val w = size.width
            drawLine(SurfaceColors.Text, Offset(w * 0.1f, w * 0.5f), Offset(w * 0.9f, w * 0.5f), strokeWidth = w * 0.1f, cap = StrokeCap.Round)
            drawLine(SurfaceColors.Text, Offset(w * 0.5f, w * 0.1f), Offset(w * 0.5f, w * 0.9f), strokeWidth = w * 0.1f, cap = StrokeCap.Round)
        }
        Spacer(Modifier.width(11.dp))
        // アイコンの位置(x=75 dp)を空けて、ラベルは x=150 dp。
        Spacer(Modifier.width(38.dp + 37.dp))
        BasicText(
            text = stringResource(R.string.edit_popup_add_widget),
            style = TextStyle(color = SurfaceColors.Text, fontSize = 16.sp, shadow = SurfaceColors.TextShadow),
        )
    }
}

/** 置いたウィジェットの行: 提供元のアイコン + ウィジェット名。右端の × で外す。 */
@Composable
private fun WidgetRow(id: Int, onRemove: () -> Unit) {
    val context = LocalContext.current
    val info = remember(id) { AppContainer.widgetHost.info(id) }
    val label = remember(id) { info?.let { runCatching { it.loadLabel(context.packageManager) }.getOrNull() }?.takeIf { it.isNotBlank() } ?: "Widget" }
    val noIndication = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().height(EDIT_ROW_HEIGHT).padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(20.dp + 11.dp))
        AppIcon(info?.provider?.packageName ?: "", 38.dp)
        Spacer(Modifier.width(37.dp))
        BasicText(
            text = label,
            style = TextStyle(color = SurfaceColors.Text, fontSize = 16.sp, shadow = SurfaceColors.TextShadow),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            Modifier.size(48.dp).clickable(interactionSource = noIndication, indication = null, onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(16.dp)) {
                val w = size.width
                drawLine(SurfaceColors.SubText, Offset(w * 0.1f, w * 0.1f), Offset(w * 0.9f, w * 0.9f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
                drawLine(SurfaceColors.SubText, Offset(w * 0.9f, w * 0.1f), Offset(w * 0.1f, w * 0.9f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
            }
        }
    }
}

/** `Selected` の行(ハンドルなし): チェックボックス + アイコン + 名前(+ 副題)。 */
@Composable
private fun ChoiceRow(app: AppEntry, title: String, subtitle: String?, checked: Boolean, onToggle: () -> Unit) {
    val noIndication = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .height(EDIT_ROW_HEIGHT)
            .clickable(interactionSource = noIndication, indication = null, onClick = onToggle)
            .padding(start = 4.dp, end = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked)
        Spacer(Modifier.width(11.dp))
        AppIcon(app.packageName, 38.dp)
        Spacer(Modifier.width(37.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                text = title,
                style = TextStyle(color = SurfaceColors.Text, fontSize = 16.sp, lineHeight = 22.8.sp, shadow = SurfaceColors.TextShadow),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                BasicText(
                    text = subtitle,
                    style = TextStyle(color = SurfaceColors.SubText, fontSize = 13.sp, lineHeight = 18.sp, shadow = SurfaceColors.TextShadow),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
