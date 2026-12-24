package dev.shinano.launcher.ui

import androidx.compose.animation.animateContentSize
import dev.shinano.launcher.domain.IconShape
import dev.shinano.launcher.domain.CustomIconShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.R
import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.SheetTarget
import dev.shinano.launcher.ui.theme.SurfaceColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** 項目のアイコンの図柄(36 dp の円の中に線で描く。素材は複製せず、自前の簡単な図)。 */
private enum class SheetIcon { Star, List, Info, Trash, EyeOff, Gear, Popup, More, Image, Undo }

/**
 * 行の長押しで出るボトムシート(SPEC-v0.2 LP1〜LP4・LP6、根拠 A-07・C-05)。ホームまたは全アプリ一覧の上に載る。
 *
 * - 背景は黒の不透明度 約 0.68。下から約 350 ms(後半が減速)でせり上がる。シート以外のタップで閉じる。
 * - シート: `#0A122A`、全幅、上の角丸約 32 dp、上端 y=302 dp(項目が多いと 42 dp まで伸び、中身はスクロール)。
 *   見出し(固定): アプリのアイコン約 32 dp + アプリ名約 24 sp。
 * - 項目はカード(`#222D47`、高さ 64 dp、カード間 4 dp、幅 368 dp、まとまり間 約 28 dp)。カードの中: アイコン円 36 dp
 *   (カードの左から 16 dp)、ラベルはカードの左から 70 dp、約 16 sp。
 * - 内容: ①`Favorite`(全アプリ一覧の行で、お気に入りでないとき)または `Edit favorites` / `Edit icon`(M17)/
 *   `Reset icon`(代わりのアイコンがあるとき)/ `App info` / `Uninstall`
 *   (システムアプリは `Hide from app list`)②`Advanced`(展開式): `Edit <App> pop-up`(M12)/ `Hide from app list` ③`Shinano settings`(M13)。
 *   `Edit <App> pop-up` は `Edit <App> pop-up` 画面(M12)を開く。`Shinano settings` は設定画面(`SettingsActivity`。M13)を開く。
 */
@Composable
fun ActionSheet(
    app: AppEntry,
    target: SheetTarget,
    isFavorite: Boolean,
    hasCustomIcon: Boolean,
    iconShape: IconShape,
    progress: () -> Float,
    onClose: () -> Unit,
    onFavorite: () -> Unit,
    onEditFavorites: () -> Unit,
    onEditPopup: () -> Unit,
    onEditIcon: () -> Unit,
    onIconShape: (CustomIconShape) -> Unit,
    onResetIcon: () -> Unit,
    onAppInfo: () -> Unit,
    onUninstall: () -> Unit,
    onHide: () -> Unit,
    onSettings: () -> Unit,
) {
    val statusInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var advancedOpen by remember(target) { mutableStateOf(false) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenHeight = maxHeight
        // 背景の暗幕。タップで閉じる。
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = SCRIM_ALPHA * progress() }
                .background(Color.Black)
                .pointerInput(Unit) { detectTapGestures { onClose() } },
        )
        // シート。上端は y=302 dp(中身が少ないとき)。項目が多いと、ステータスバーの下端まで伸びる。
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(min = screenHeight - SHEET_TOP, max = screenHeight - statusInset)
                .graphicsLayer {
                    translationY = (1f - progress()) * size.height
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .background(SHEET_FILL)
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            // 見出し(スクロールしても固定)。
            Row(
                Modifier.fillMaxWidth().height(HEADER_HEIGHT).padding(start = 34.8.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(app.packageName, 32.dp)
                Spacer(Modifier.width(16.dp))
                BasicText(
                    text = app.label,
                    style = TextStyle(color = SurfaceColors.Text, fontSize = 24.sp),
                    maxLines = 1,
                )
            }
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 32.dp)
                    .padding(bottom = navInset + 16.dp)
                    .animateContentSize(),
                verticalArrangement = Arrangement.spacedBy(CARD_GAP),
            ) {
                // ① 
                if (target.fromList && !isFavorite) {
                    SheetCard(SheetIcon.Star, stringResource(R.string.sheet_favorite), onClick = onFavorite)
                } else {
                    SheetCard(SheetIcon.List, stringResource(R.string.sheet_edit_favorites), onClick = onEditFavorites)
                }
                SheetCard(SheetIcon.Image, stringResource(R.string.sheet_edit_icon), onClick = onEditIcon)
                if (hasCustomIcon) {
                    // `Dots` の設定では画像が出ないので、形は選ばせない。
                    if (iconShape != IconShape.DOTS) IconShapeCard(iconShape, onIconShape)
                    SheetCard(SheetIcon.Undo, stringResource(R.string.sheet_reset_icon), onClick = onResetIcon)
                }
                SheetCard(SheetIcon.Info, stringResource(R.string.sheet_app_info), onClick = onAppInfo)
                if (app.isSystem) {
                    SheetCard(
                        SheetIcon.EyeOff,
                        stringResource(R.string.sheet_hide),
                        subtitle = stringResource(R.string.sheet_hide_system_subtitle),
                        onClick = onHide,
                    )
                } else {
                    SheetCard(SheetIcon.Trash, stringResource(R.string.sheet_uninstall), onClick = onUninstall)
                }
                // ② Advanced(展開式)
                Spacer(Modifier.height(GROUP_GAP - CARD_GAP * 2))
                SheetCard(
                    SheetIcon.More,
                    stringResource(R.string.sheet_advanced),
                    chevronUp = advancedOpen,
                    showChevron = true,
                    onClick = { advancedOpen = !advancedOpen },
                )
                if (advancedOpen) {
                    SheetCard(SheetIcon.Popup, stringResource(R.string.sheet_edit_popup, app.label), onClick = onEditPopup)
                    SheetCard(SheetIcon.EyeOff, stringResource(R.string.sheet_hide), onClick = onHide)
                }
                // ③
                Spacer(Modifier.height(GROUP_GAP - CARD_GAP * 2))
                SheetCard(SheetIcon.Gear, stringResource(R.string.sheet_shinano_settings), onClick = onSettings)
            }
        }
    }
}

/** 代わりのアイコンの形を選ぶカード。いま描いている形の側を塗る(`Rounded square` の設定に従っている間は、どちらも塗らない)。 */
@Composable
private fun IconShapeCard(current: IconShape, onSelect: (CustomIconShape) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(CARD_HEIGHT)
            .clip(RoundedCornerShape(20.dp))
            .background(CARD_FILL)
            .padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = stringResource(R.string.sheet_icon_shape),
            style = TextStyle(color = SurfaceColors.Text, fontSize = 16.sp),
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        ShapeChip(stringResource(R.string.sheet_icon_square), RectangleShape, current == IconShape.DEFAULT) { onSelect(CustomIconShape.SQUARE) }
        Spacer(Modifier.width(8.dp))
        ShapeChip(stringResource(R.string.sheet_icon_round), CircleShape, current == IconShape.CIRCLE) { onSelect(CustomIconShape.ROUND) }
    }
}

@Composable
private fun ShapeChip(label: String, shape: Shape, selected: Boolean, onClick: () -> Unit) {
    val ink = if (selected) INK else SurfaceColors.Text
    Row(
        Modifier
            .height(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) ICON_FILL else CARD_FILL_PRESSED)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(16.dp).clip(shape).background(ink))
        Spacer(Modifier.width(8.dp))
        BasicText(text = label, style = TextStyle(color = ink, fontSize = 14.sp), maxLines = 1)
    }
}

@Composable
private fun SheetCard(
    icon: SheetIcon,
    label: String,
    subtitle: String? = null,
    showChevron: Boolean = false,
    chevronUp: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .height(CARD_HEIGHT)
            .clip(RoundedCornerShape(20.dp))
            .background(if (pressed) CARD_FILL_PRESSED else CARD_FILL)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(start = 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(ICON_FILL), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(36.dp)) { drawGlyph(icon) }
        }
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            BasicText(text = label, style = TextStyle(color = SurfaceColors.Text, fontSize = 16.sp), maxLines = 1)
            subtitle?.let {
                BasicText(text = it, style = TextStyle(color = SurfaceColors.SubText, fontSize = 12.sp), maxLines = 2)
            }
        }
        if (showChevron) {
            Canvas(Modifier.size(20.dp)) {
                val w = size.width
                val path = Path().apply {
                    if (chevronUp) { moveTo(w * 0.2f, w * 0.62f); lineTo(w * 0.5f, w * 0.34f); lineTo(w * 0.8f, w * 0.62f) }
                    else { moveTo(w * 0.2f, w * 0.38f); lineTo(w * 0.5f, w * 0.66f); lineTo(w * 0.8f, w * 0.38f) }
                }
                drawPath(path, SurfaceColors.SubText, style = Stroke(width = w * 0.1f, cap = StrokeCap.Round))
            }
        }
    }
}

/** アイコン円(36 dp)の中の図柄。 */
private fun DrawScope.drawGlyph(icon: SheetIcon) {
    val w = size.width
    val ink = INK
    val sw = w * 0.06f
    val stroke = Stroke(width = sw, cap = StrokeCap.Round)
    val c = Offset(w / 2f, w / 2f)
    when (icon) {
        SheetIcon.Star -> {
            val r = w * 0.27f
            val path = Path()
            for (k in 0 until 10) {
                val a = -PI / 2 + k * PI / 5
                val rr = if (k % 2 == 0) r else r * 0.42f
                val p = Offset(c.x + (rr * cos(a)).toFloat(), c.y + (rr * sin(a)).toFloat() + r * 0.06f)
                if (k == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            path.close()
            drawPath(path, ink, style = Stroke(width = sw, cap = StrokeCap.Round))
        }
        SheetIcon.List -> for (i in 0..2) {
            val y = w * (0.34f + 0.16f * i)
            drawCircle(ink, radius = sw * 0.7f, center = Offset(w * 0.30f, y))
            drawLine(ink, Offset(w * 0.40f, y), Offset(w * 0.72f, y), strokeWidth = sw, cap = StrokeCap.Round)
        }
        SheetIcon.Info -> {
            drawCircle(ink, radius = w * 0.26f, center = c, style = stroke)
            drawCircle(ink, radius = sw * 0.7f, center = Offset(c.x, w * 0.38f))
            drawLine(ink, Offset(c.x, w * 0.46f), Offset(c.x, w * 0.64f), strokeWidth = sw, cap = StrokeCap.Round)
        }
        SheetIcon.Trash -> {
            drawLine(ink, Offset(w * 0.30f, w * 0.34f), Offset(w * 0.70f, w * 0.34f), strokeWidth = sw, cap = StrokeCap.Round)
            drawLine(ink, Offset(w * 0.43f, w * 0.30f), Offset(w * 0.57f, w * 0.30f), strokeWidth = sw, cap = StrokeCap.Round)
            val body = Path().apply {
                moveTo(w * 0.34f, w * 0.38f); lineTo(w * 0.37f, w * 0.68f); lineTo(w * 0.63f, w * 0.68f); lineTo(w * 0.66f, w * 0.38f)
            }
            drawPath(body, ink, style = stroke)
        }
        SheetIcon.EyeOff -> {
            val eye = Path().apply {
                moveTo(w * 0.26f, w * 0.5f)
                quadraticTo(w * 0.5f, w * 0.28f, w * 0.74f, w * 0.5f)
                quadraticTo(w * 0.5f, w * 0.72f, w * 0.26f, w * 0.5f)
            }
            drawPath(eye, ink, style = stroke)
            drawCircle(ink, radius = sw * 0.9f, center = c)
            drawLine(ink, Offset(w * 0.30f, w * 0.68f), Offset(w * 0.70f, w * 0.32f), strokeWidth = sw, cap = StrokeCap.Round)
        }
        SheetIcon.Gear -> {
            drawCircle(ink, radius = w * 0.13f, center = c, style = stroke)
            for (k in 0 until 8) {
                val a = k * PI / 4
                drawLine(
                    ink,
                    Offset(c.x + (w * 0.19f * cos(a)).toFloat(), c.y + (w * 0.19f * sin(a)).toFloat()),
                    Offset(c.x + (w * 0.27f * cos(a)).toFloat(), c.y + (w * 0.27f * sin(a)).toFloat()),
                    strokeWidth = sw * 1.4f,
                    cap = StrokeCap.Round,
                )
            }
        }
        SheetIcon.Popup -> {
            drawRoundRect(ink, topLeft = Offset(w * 0.27f, w * 0.30f), size = androidx.compose.ui.geometry.Size(w * 0.46f, w * 0.40f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.06f), style = stroke)
            drawLine(ink, Offset(w * 0.34f, w * 0.42f), Offset(w * 0.66f, w * 0.42f), strokeWidth = sw, cap = StrokeCap.Round)
            drawLine(ink, Offset(w * 0.34f, w * 0.54f), Offset(w * 0.54f, w * 0.54f), strokeWidth = sw, cap = StrokeCap.Round)
        }
        SheetIcon.More -> for (i in 0..2) drawCircle(ink, radius = sw * 0.85f, center = Offset(w * (0.34f + 0.16f * i), c.y))
        SheetIcon.Image -> {
            drawRoundRect(ink, topLeft = Offset(w * 0.27f, w * 0.29f), size = androidx.compose.ui.geometry.Size(w * 0.46f, w * 0.42f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.06f), style = stroke)
            drawCircle(ink, radius = sw * 0.8f, center = Offset(w * 0.40f, w * 0.41f))
            val hill = Path().apply {
                moveTo(w * 0.30f, w * 0.66f); lineTo(w * 0.44f, w * 0.53f); lineTo(w * 0.52f, w * 0.60f); lineTo(w * 0.61f, w * 0.50f); lineTo(w * 0.72f, w * 0.62f)
            }
            drawPath(hill, ink, style = stroke)
        }
        SheetIcon.Undo -> {
            val turn = Path().apply {
                moveTo(w * 0.34f, w * 0.40f); lineTo(w * 0.58f, w * 0.40f)
                quadraticTo(w * 0.72f, w * 0.40f, w * 0.72f, w * 0.53f)
                quadraticTo(w * 0.72f, w * 0.66f, w * 0.58f, w * 0.66f)
                lineTo(w * 0.40f, w * 0.66f)
            }
            drawPath(turn, ink, style = stroke)
            val head = Path().apply { moveTo(w * 0.43f, w * 0.30f); lineTo(w * 0.32f, w * 0.40f); lineTo(w * 0.43f, w * 0.50f) }
            drawPath(head, ink, style = stroke)
        }
    }
}

private val SHEET_TOP = 302.dp
private val HEADER_HEIGHT = 46.4.dp
private val CARD_HEIGHT = 64.dp
private val CARD_GAP = 4.dp
private val GROUP_GAP = 28.dp
private const val SCRIM_ALPHA = 0.68f
private val SHEET_FILL = Color(0xFF0A122A)
private val CARD_FILL = Color(0xFF222D47)
private val CARD_FILL_PRESSED = Color(0xFF2D3A5C)
private val ICON_FILL = Color(0xFFA9B6FF)
private val INK = Color(0xFF232840)
