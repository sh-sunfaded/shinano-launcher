package dev.shinano.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.data.ShortcutEntry
import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.PopupPlacement
import dev.shinano.launcher.domain.PopupTarget
import dev.shinano.launcher.ui.theme.HomeColors

/**
 * ポップアップカード(SPEC-v0.2 PU1・PU2、根拠 D-01・E-02)。ホームの行の右スワイプで開く、そのアプリのカード。
 *
 * - 角丸約 26 dp の濃紺(`#0A122A`)、**幅 352 dp**(x=40〜392 dp)。縦位置は [PopupPlacement](押した行の縦の中央にそろえ、
 *   上端は y=302 dp、下端は画面の下端から 40 dp より外に出ない)、高さは中身に合わせて**上限 500 dp**(超えたらカード内でスクロール)。
 * - **ホームの行は暗くせず、そのまま見せる**。開くアニメは約 230 ms。BACK、またはカードの外側のタップで閉じる。**下スワイプでは閉じない**。
 * - 中身(上から): 見出し(高さ 48 dp、`↗ アプリ名`。タップでそのアプリを起動。観察待ちの暫定)→ ショートカット(54 dp ピッチ、
 *   アイコン 38 dp の白い角丸の下地で x=56 dp、ラベルは x=118 dp、約 16 sp)。通知(M11)・ほかのアプリとウィジェット(M12)は後で足す。
 * - ショートカットは、**既定のホームであるときだけ**取得できる。既定でない間は、見出しだけのカードになる。
 */
@Composable
fun PopupCard(
    app: AppEntry,
    target: PopupTarget,
    shortcuts: List<ShortcutEntry>,
    progress: () -> Float,
    onClose: () -> Unit,
    onLaunchApp: () -> Unit,
    onShortcut: (ShortcutEntry) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenHeight = maxHeight.value
        val height = PopupPlacement.height(shortcuts.size)
        val top = PopupPlacement.top(target.anchorCenter, height, screenHeight)

        // カードの外側。タップで閉じる。ドラッグ(スクロール・下スワイプ)は受けて捨てる(下のホームを動かさない。下スワイプでは閉じない)。
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { onClose() } }
                .pointerInput(Unit) { detectDragGestures { change, _ -> change.consume() } },
        )

        Column(
            Modifier
                .offset(x = PopupPlacement.LEFT.dp, y = top.dp)
                .width(PopupPlacement.WIDTH.dp)
                .height(height.dp)
                .graphicsLayer {
                    val p = progress()
                    alpha = p
                    val s = 0.94f + 0.06f * p
                    scaleX = s
                    scaleY = s
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .clip(RoundedCornerShape(26.dp))
                .background(CARD_FILL)
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            // 見出し: `↗ アプリ名`(x≈52 dp から)。タップでそのアプリを起動する。
            val noIndication = remember { MutableInteractionSource() }
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(PopupPlacement.HEADER.dp)
                    .clickable(interactionSource = noIndication, indication = null, onClick = onLaunchApp)
                    .padding(start = 12.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(18.dp)) {
                    val w = size.width
                    val sw = w * 0.1f
                    // 外へ出る矢印(右上向き)。
                    drawLine(Color.White, Offset(w * 0.30f, w * 0.70f), Offset(w * 0.82f, w * 0.18f), strokeWidth = sw, cap = StrokeCap.Round)
                    val head = Path().apply { moveTo(w * 0.46f, w * 0.18f); lineTo(w * 0.82f, w * 0.18f); lineTo(w * 0.82f, w * 0.54f) }
                    drawPath(head, Color.White, style = Stroke(width = sw, cap = StrokeCap.Round))
                }
                Spacer(Modifier.width(10.dp))
                BasicText(
                    text = app.label,
                    style = TextStyle(color = HomeColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // ショートカット(54 dp ピッチ)。
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = PopupPlacement.PADDING.dp),
            ) {
                shortcuts.forEach { s -> ShortcutRow(s, onClick = { onShortcut(s) }) }
            }
        }
    }
}

@Composable
private fun ShortcutRow(entry: ShortcutEntry, onClick: () -> Unit) {
    val noIndication = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .height(PopupPlacement.SHORTCUT_PITCH.dp)
            .clickable(interactionSource = noIndication, indication = null, onClick = onClick)
            .padding(start = 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // アイコン 38 dp。白い角丸の下地に、ショートカットのアイコンを載せる。
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(Color.White), contentAlignment = Alignment.Center) {
            entry.icon?.let { Image(bitmap = it, contentDescription = null, modifier = Modifier.size(30.dp)) }
        }
        Spacer(Modifier.width(24.dp))
        BasicText(
            text = entry.label,
            style = TextStyle(color = HomeColors.Text, fontSize = 16.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

private val CARD_FILL = Color(0xFF0A122A)
