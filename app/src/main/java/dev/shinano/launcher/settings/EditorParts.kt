package dev.shinano.launcher.settings

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
import dev.shinano.launcher.domain.EditorConfig
import dev.shinano.launcher.domain.EditorRule
import dev.shinano.launcher.domain.Lane
import dev.shinano.launcher.domain.PersonaSettings
import dev.shinano.launcher.domain.Rendered

/** 通知の編集長の各ページで共通の部品。 */

private val WARN = Color(0xFFFFC27A)
internal val GOOD = Color(0xFF8FE0B8)
internal val BAD = Color(0xFFFF9C9C)
private val LINE = Color(0xFF34405F)

/** 区分の色。どのページでも同じ色で見分けられるようにする。 */
internal val Lane.color: Color
    get() = when (this) {
        Lane.PASS -> SUB
        Lane.REPLACE -> ACCENT
        Lane.DIGEST -> GOOD
        Lane.DROP_LOG -> WARN
    }

/** 選ぶときの名前と説明。 */
internal val Lane.choice: Pair<String, String>
    get() = when (this) {
        Lane.PASS -> "そのまま届ける" to "元の通知に触れません"
        Lane.REPLACE -> "言い換える" to "ペルソナが代わりに伝えます"
        Lane.DIGEST -> "まとめて届ける" to "決まった時刻に 1 つにまとめます"
        Lane.DROP_LOG -> "記録だけ残す" to "知らせずに、履歴で見られるようにします"
    }

/** ルールの効く範囲。アプリ全体なら null。 */
internal fun EditorRule.scopeText(): String? = listOfNotNull(
    channel?.let { "種類: $it" },
    sender?.let { "相手: $it" },
    signature?.let { "この形: ${it.replace('\n', ' ')}" },
).joinToString("、").ifEmpty { null }

internal fun EditorConfig.appRule(packageName: String): EditorRule? = rules.firstOrNull { it.packageName == packageName && it.scopeText() == null }

@Composable
internal fun Txt(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = TEXT,
    size: TextUnit = 16.sp,
    weight: FontWeight = FontWeight.Normal,
    maxLines: Int = Int.MAX_VALUE,
    align: TextAlign = TextAlign.Start,
) = BasicText(
    text = text,
    style = TextStyle(color = color, fontSize = size, lineHeight = size * 1.4f, fontWeight = weight, textAlign = align),
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
    modifier = modifier,
)

/** 戻るボタンと見出しが上に固定されたページ。 */
@Composable
internal fun EditorScaffold(title: String, onBack: () -> Unit, content: LazyListScope.() -> Unit) {
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 20.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onBack).semantics { contentDescription = "戻る" },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(20.dp)) {
                    val w = 2.5.dp.toPx()
                    drawLine(TEXT, Offset(size.width * 0.66f, size.height * 0.12f), Offset(size.width * 0.28f, size.height * 0.5f), w, StrokeCap.Round)
                    drawLine(TEXT, Offset(size.width * 0.28f, size.height * 0.5f), Offset(size.width * 0.66f, size.height * 0.88f), w, StrokeCap.Round)
                }
            }
            Txt(title, Modifier.padding(start = 4.dp), size = 22.sp, weight = FontWeight.Medium, maxLines = 2)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = nav + 32.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

/** まとまりの見出し。 */
@Composable
internal fun Heading(text: String, note: String? = null) {
    Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 18.dp, bottom = 2.dp)) {
        Txt(text, size = 15.sp, weight = FontWeight.Medium, color = SUB)
        if (note != null) Txt(note, size = 13.sp, color = SUB)
    }
}

@Composable
internal fun Hint(text: String) = Txt(text, Modifier.padding(horizontal = 8.dp, vertical = 6.dp), color = SUB, size = 14.sp)

/** 角丸の面。[warn] は、対応が要ることを枠の色で示す。 */
@Composable
internal fun Panel(warn: Boolean = false, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(CARD).then(if (warn) Modifier.border(1.5.dp, WARN, shape) else Modifier).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/** 対応が要ることの案内と、それを直すボタン。 */
@Composable
internal fun Attention(title: String, text: String, action: String, onClick: () -> Unit) = Panel(warn = true) {
    Txt(title, size = 17.sp, weight = FontWeight.Medium)
    Txt(text, color = SUB, size = 14.sp)
    ActionButton(action, onClick = onClick)
}

@Composable
internal fun ActionButton(text: String, modifier: Modifier = Modifier, primary: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val fill = if (primary) ACCENT else LINE
    Box(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp)).background(fill)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Txt(text, color = if (primary) BG else if (danger) BAD else TEXT, weight = FontWeight.Medium, align = TextAlign.Center) }
}

/** 一覧の 1 行(面つき)。[leading] はアイコン、[trailing] は今の状態。 */
@Composable
internal fun ItemRow(title: String, subtitle: String? = null, leading: (@Composable () -> Unit)? = null, trailing: @Composable RowScope.() -> Unit = {}, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CARD)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Txt(title, size = 17.sp, maxLines = 2)
            if (subtitle != null) Txt(subtitle, color = SUB, size = 14.sp, maxLines = 2)
        }
        Spacer(Modifier.width(10.dp))
        trailing()
    }
}

/** 区分の札。 */
@Composable
internal fun LaneBadge(lane: Lane) {
    Txt(lane.label, Modifier.clip(RoundedCornerShape(10.dp)).background(lane.color.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 4.dp), color = lane.color, size = 14.sp, weight = FontWeight.Medium, maxLines = 1)
}

@Composable
internal fun Arrow() {
    Canvas(Modifier.size(14.dp)) {
        val w = 2.dp.toPx()
        drawLine(SUB, Offset(size.width * 0.3f, size.height * 0.1f), Offset(size.width * 0.7f, size.height * 0.5f), w, StrokeCap.Round)
        drawLine(SUB, Offset(size.width * 0.7f, size.height * 0.5f), Offset(size.width * 0.3f, size.height * 0.9f), w, StrokeCap.Round)
    }
}

/** 選択肢の 1 つ。[selected] が null なら、選択の印を出さない。 */
@Composable
internal fun Option(title: String, subtitle: String, selected: Boolean? = null, tint: Color = TEXT, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(CARD).then(if (selected == true) Modifier.border(2.dp, tint, shape) else Modifier)
            .clickable(role = if (selected == null) Role.Button else Role.RadioButton, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Txt(title, size = 17.sp, weight = FontWeight.Medium, color = tint)
            Txt(subtitle, color = SUB, size = 14.sp)
        }
        if (selected == true) Txt("選択中", color = tint, size = 13.sp)
    }
}

/** 下から出る面。[content] が長いときは中でスクロールする。 */
@Composable
internal fun EditorSheet(title: String, onClose: () -> Unit, icon: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).pointerInput(Unit) { detectTapGestures { onClose() } })
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(top = 40.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .background(BG)
                .pointerInput(Unit) { detectTapGestures { } }
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = navInset + 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(width = 40.dp, height = 4.dp).clip(CircleShape).background(LINE))
            Row(Modifier.padding(top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    icon()
                    Spacer(Modifier.width(12.dp))
                }
                Txt(title, size = 22.sp, weight = FontWeight.Medium, maxLines = 2)
            }
            content()
        }
    }
}

/** 見出しつきの入力欄。[secure] は、入力した文字を伏せる。 */
@Composable
internal fun InputField(label: String?, state: TextFieldState, hint: String = "", secure: Boolean = false) {
    val style = TextStyle(color = TEXT, fontSize = 17.sp)
    val box = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CARD).padding(horizontal = 16.dp, vertical = 14.dp)
    Column(Modifier.padding(vertical = 4.dp)) {
        if (label != null) Txt(label, Modifier.padding(start = 8.dp, bottom = 4.dp), color = SUB, size = 14.sp)
        Box(contentAlignment = Alignment.CenterStart) {
            if (secure) {
                BasicSecureTextField(state = state, modifier = box, textStyle = style, cursorBrush = SolidColor(ACCENT))
            } else {
                BasicTextField(state = state, modifier = box, textStyle = style, lineLimits = TextFieldLineLimits.SingleLine, cursorBrush = SolidColor(ACCENT))
            }
            if (state.text.isEmpty() && hint.isNotEmpty()) Txt(hint, Modifier.padding(horizontal = 16.dp), color = SUB.copy(alpha = 0.6f), size = 16.sp, maxLines = 1)
        }
    }
}

/** 横に並んだ選択。文字が大きいときは、欠けないように 2 つずつの段にする。 */
@Composable
internal fun Segments(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val perRow = if (LocalDensity.current.fontScale > 1.15f) 2 else labels.size
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(BG).padding(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        labels.indices.chunked(perRow).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { i ->
                    Box(
                        Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(if (i == selected) ACCENT else Color.Transparent)
                            .selectable(selected = i == selected, role = Role.RadioButton) { onSelect(i) },
                        contentAlignment = Alignment.Center,
                    ) { Txt(labels[i], color = if (i == selected) BG else TEXT, size = 14.sp, weight = FontWeight.Medium, maxLines = 1) }
                }
            }
        }
    }
}

/** ペルソナの顔。画像がなければ、名前の 1 文字目。 */
@Composable
internal fun Avatar(bitmap: Bitmap?, name: String, size: Dp) {
    Box(Modifier.size(size).clip(CircleShape).background(LINE), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            val image = remember(bitmap) { bitmap.asImageBitmap() }
            Image(bitmap = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        } else {
            Txt(name.take(1), size = (size.value * 0.44f).sp, weight = FontWeight.Medium)
        }
    }
}

/** 言い換えた通知の見本。 */
@Composable
internal fun NotificationPreview(rendered: Rendered, persona: PersonaSettings, app: String) {
    val image by AppContainer.personaAvatar.image.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(LINE.copy(alpha = 0.6f)).padding(14.dp)) {
        Avatar(image, persona.name, 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Txt("${persona.name} · $app", color = SUB, size = 13.sp, maxLines = 1)
            Txt(rendered.text, size = 15.sp)
            rendered.original?.let { Txt("原文: $it", color = SUB, size = 13.sp, maxLines = 2) }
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

/** 行の中の小さなボタン(押せる範囲は 48 dp)。 */
@Composable
internal fun SmallButton(text: String, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
        Txt(text, color = ACCENT, size = 15.sp, weight = FontWeight.Medium)
    }
}
