package dev.shinano.launcher.settings

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.ui.theme.LocalSettingsColors
import dev.shinano.launcher.ui.theme.SettingsColors

/*
 * 設定画面の共通の部品。どのページも、ここの部品だけで組む。
 * 文字は 3 段階(見出し 26、行の名前 18、値と説明 16)。関連する行は 1 つのまとまり(Group)にし、行の下には今の値を出す。
 */

internal val colors: SettingsColors
    @Composable @ReadOnlyComposable get() = LocalSettingsColors.current

private val OUTER = 24.dp
private val INNER = 4.dp
private val GAP = 2.dp

@Composable
internal fun Txt(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = colors.text,
    size: TextUnit = 16.sp,
    weight: FontWeight = FontWeight.Normal,
    maxLines: Int = Int.MAX_VALUE,
    align: TextAlign = TextAlign.Start,
) = BasicText(
    text = text,
    style = TextStyle(color = color, fontSize = size, lineHeight = size * 1.5f, fontWeight = weight, textAlign = align),
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
    modifier = modifier,
)

/** 線だけの小さな絵(24 × 24)。素材は使わず、自前で描く。 */
internal enum class Glyph(val path: String) {
    Back("M15 5 L8 12 L15 19"),
    Next("M9 6 L15 12 L9 18"),
    Plus("M12 5 V19 M5 12 H19"),
    Home("M4 11 L12 4 L20 11 V20 H4 Z M10 20 V14 H14 V20"),
    Apps("M4 4 H10 V10 H4 Z M14 4 H20 V10 H14 Z M4 14 H10 V20 H4 Z M14 14 H20 V20 H14 Z"),
    Look("M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 Z M12 3 V21 M12 8 H20 M12 12 H21 M12 16 H20"),
    Device("M7 3 H17 V21 H7 Z M11 18 H13"),
    Bell("M6 17 V11 A6 6 0 0 1 18 11 V17 M4 17 H20 M10 20.5 H14"),
    Mode("M4 8 H20 M4 16 H20 M9 5 V11 M15 13 V19"),
    History("M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 Z M12 7 V12 L15.5 14"),
    Person("M12 4 A4 4 0 1 0 12 12 A4 4 0 1 0 12 4 Z M4 20.5 A8 6 0 0 1 20 20.5"),
    Moon("M20 14 A8.5 8.5 0 1 1 10 4 A7 7 0 0 0 20 14 Z"),
    Muse("M12 3 L14 10 L21 12 L14 14 L12 21 L10 14 L3 12 L10 10 Z"),
    Block("M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 Z M5.8 5.8 L18.2 18.2"),
}

@Composable
internal fun GlyphIcon(glyph: Glyph, size: Dp = 24.dp, color: Color = colors.text) {
    val path = remember(glyph) { PathParser().parsePathString(glyph.path).toPath() }
    Canvas(Modifier.size(size)) {
        scale(this.size.width / 24f, Offset.Zero) { drawPath(path, color, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
    }
}

/** 行の左に置く、丸い下地つきの絵。 */
@Composable
internal fun GlyphCircle(glyph: Glyph) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(colors.tint), contentAlignment = Alignment.Center) { GlyphIcon(glyph, 22.dp, colors.accent) }
}

/** ページの枠: 戻るボタンと名前(固定)、その下に中身。広い画面では幅を抑える。 */
@Composable
internal fun PageFrame(title: String, onBack: () -> Unit, state: LazyListState = rememberLazyListState(), content: LazyListScope.() -> Unit) {
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(Modifier.fillMaxSize().background(colors.bg).statusBarsPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 640.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 20.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(52.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onBack).semantics { contentDescription = "戻る" },
                    contentAlignment = Alignment.Center,
                ) { GlyphIcon(Glyph.Back, 26.dp) }
                Txt(title, Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, size = 26.sp, weight = FontWeight.Bold, maxLines = 2)
            }
            LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = nav + 40.dp), content = content)
        }
    }
}

/** まとまりの見出し。上を広く空けて、前のまとまりと分ける。 */
@Composable
internal fun Heading(text: String) = Txt(text, Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp).semantics { heading() }, color = colors.accent, weight = FontWeight.Bold)

/** まとまりの外に置く説明。 */
@Composable
internal fun Note(text: String, color: Color = colors.sub) = Txt(text, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), color = color)

/** 関連する行のまとまり。 */
@Composable
internal fun Group(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(OUTER)), verticalArrangement = Arrangement.spacedBy(GAP), content = content)

/** 長い一覧を、1 つのまとまりに見せる。 */
internal fun <T> LazyListScope.groupItems(list: List<T>, key: (T) -> Any, content: @Composable (T) -> Unit) =
    itemsIndexed(list, key = { _, it -> key(it) }) { i, it ->
        val top = if (i == 0) OUTER else INNER
        val bottom = if (i == list.lastIndex) OUTER else INNER
        Box(Modifier.padding(bottom = if (i == list.lastIndex) 0.dp else GAP).clip(RoundedCornerShape(top, top, bottom, bottom))) { content(it) }
    }

@Composable
private fun RowBody(title: String, value: String?, lead: (@Composable () -> Unit)?, titleColor: Color, valueLines: Int, modifier: Modifier, trail: (@Composable () -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(INNER)).background(colors.card).then(modifier).heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (lead != null) {
            lead()
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Txt(title, size = 18.sp, color = titleColor, maxLines = 3)
            if (value != null) Txt(value, color = colors.sub, maxLines = valueLines)
        }
        if (trail != null) {
            Spacer(Modifier.width(12.dp))
            trail()
        }
    }
}

/** 押すと進む・動く行。[value] は今の値。 */
@Composable
internal fun Item(
    title: String,
    value: String? = null,
    lead: (@Composable () -> Unit)? = null,
    danger: Boolean = false,
    accent: Boolean = false,
    next: Boolean = false,
    valueLines: Int = Int.MAX_VALUE,
    trail: (@Composable () -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) = RowBody(
    title, value, lead, if (danger) colors.danger else if (accent) colors.accent else colors.text, valueLines,
    if (onClick != null) Modifier.combinedClickable(role = Role.Button, onLongClick = onLongClick, onClick = onClick) else Modifier,
    trail ?: if (next) ({ GlyphIcon(Glyph.Next, 20.dp, colors.sub) }) else null,
)

@Composable
internal fun SwitchItem(title: String, value: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) =
    RowBody(title, value, null, colors.text, Int.MAX_VALUE, Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange)) { SwitchMark(checked) }

/** 1 つだけ選ぶ行。 */
@Composable
internal fun RadioItem(title: String, value: String? = null, selected: Boolean, onSelect: () -> Unit) =
    RowBody(title, value, { RadioMark(selected) }, colors.text, Int.MAX_VALUE, Modifier.selectable(selected, role = Role.RadioButton, onClick = onSelect), null)

@Composable
private fun RadioMark(selected: Boolean) {
    val color = if (selected) colors.accent else colors.off
    Canvas(Modifier.size(24.dp)) {
        drawCircle(color, radius = size.width * 0.42f, style = Stroke(2.dp.toPx()))
        if (selected) drawCircle(color, radius = size.width * 0.24f)
    }
}

@Composable
private fun SwitchMark(checked: Boolean) {
    Box(Modifier.size(width = 52.dp, height = 32.dp).clip(CircleShape).background(if (checked) colors.accent else colors.off).padding(4.dp)) {
        Box(Modifier.size(24.dp).align(if (checked) Alignment.CenterEnd else Alignment.CenterStart).clip(CircleShape).background(if (checked) colors.onAccent else colors.card))
    }
}

/** 主なボタン([primary])と、控えめなボタン。 */
@Composable
internal fun Button(text: String, modifier: Modifier = Modifier, primary: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier.fillMaxWidth().padding(vertical = 4.dp).heightIn(min = 56.dp).clip(RoundedCornerShape(28.dp)).background(if (primary) colors.accent else colors.tint)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Txt(text, color = if (primary) colors.onAccent else if (danger) colors.danger else colors.text, size = 18.sp, weight = FontWeight.Medium, align = TextAlign.Center) }
}

/** 行の中の、文字だけのボタン。 */
@Composable
internal fun TextButton(text: String, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        Txt(text, color = colors.accent, weight = FontWeight.Bold)
    }
}

/** 対応が要ることの案内。1 ページに 1 つだけ出す。 */
@Composable
internal fun Notice(title: String, text: String, action: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp).clip(RoundedCornerShape(OUTER)).background(colors.notice).padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Txt(title, size = 18.sp, weight = FontWeight.Bold)
        Txt(text)
        Button(action, onClick = onClick)
    }
}

/** 下から出る面。長いときは中でスクロールする。 */
@Composable
internal fun Sheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).pointerInput(Unit) { detectTapGestures { onClose() } })
        Column(
            Modifier.align(Alignment.BottomCenter).padding(top = 48.dp).widthIn(max = 640.dp).fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(colors.bg).pointerInput(Unit) { detectTapGestures { } }
                .verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = nav + 20.dp),
        ) {
            Txt(title, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).semantics { heading() }, size = 22.sp, weight = FontWeight.Bold)
            content()
        }
    }
}

/** 確かめてから行う操作。 */
@Composable
internal fun ConfirmSheet(title: String, text: String, action: String, onClose: () -> Unit, onConfirm: () -> Unit) = Sheet(title, onClose) {
    Txt(text, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp))
    Button(action, primary = false, danger = true) { onClose(); onConfirm() }
    Button("キャンセル", onClick = onClose)
}

/** 入力の行。名前が上、入力欄が下。[secure] は、入力した文字を伏せる。 */
@Composable
internal fun InputItem(label: String?, state: TextFieldState, hint: String = "", secure: Boolean = false) {
    val style = TextStyle(color = colors.text, fontSize = 18.sp)
    val cursor = SolidColor(colors.accent)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(INNER)).background(colors.card).padding(horizontal = 16.dp, vertical = 12.dp)) {
        if (label != null) Txt(label, color = colors.sub)
        Box(contentAlignment = Alignment.CenterStart) {
            if (state.text.isEmpty() && hint.isNotEmpty()) Txt(hint, color = colors.sub, size = 18.sp, maxLines = 1)
            val field = Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(vertical = 5.dp).semantics { contentDescription = label ?: hint }
            if (secure) {
                BasicSecureTextField(state = state, modifier = field, textStyle = style, cursorBrush = cursor)
            } else {
                BasicTextField(state = state, modifier = field, textStyle = style, lineLimits = TextFieldLineLimits.SingleLine, cursorBrush = cursor)
            }
        }
    }
}

/** ペルソナの顔。画像がなければ、名前の 1 文字目。 */
@Composable
internal fun Avatar(bitmap: Bitmap?, name: String, size: Dp) {
    Box(Modifier.size(size).clip(CircleShape).background(colors.tint), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            val image = remember(bitmap) { bitmap.asImageBitmap() }
            Image(bitmap = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        } else {
            Txt(name.take(1), color = colors.accent, size = (size.value * 0.4f).sp, weight = FontWeight.Bold)
        }
    }
}

/** package → アプリ名(一覧に無ければ package のまま)。 */
@Composable
internal fun rememberAppLabels(): (String) -> String {
    val apps by AppContainer.appRepository.apps.collectAsStateWithLifecycle()
    val labels = remember(apps) { apps.associate { it.packageName to it.label } }
    return remember(labels) { { pkg: String -> labels[pkg] ?: pkg } }
}
