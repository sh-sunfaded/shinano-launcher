package dev.shinano.launcher.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.domain.IndexLayout
import dev.shinano.launcher.domain.IndexSymbol
import dev.shinano.launcher.ui.theme.HomeColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 右端の索引(SPEC-v0.2 IX1〜IX5・IX9)。ホームにも全アプリ一覧にも同じ部品を出す(B-06)。
 *
 * - 画面の全面に描き(波が左へ最大 93 dp はみ出すため)、触れる範囲は列(幅 48 dp)だけ。
 * - [active] が触れている記号(頂点)。頂点は指に連続追従せず、記号の中心に吸着して 1 つずつ移る(IX4)。
 *   離すと約 100 ms で波が戻る。ガイドの円は触れている間だけ出す(IX5)。
 * - ハプティクス: 記号が変わるたびに `CLOCK_TICK`、触れた瞬間と離した瞬間にも 1 回ずつ(IX9)。
 *   設定 `Allow Haptic Feedback`(ST4)が OFF のときは出さない([LocalHapticsEnabled])。ON のときは、システムのタッチ操作の設定に従う。
 */
@Composable
fun IndexWave(
    symbols: List<IndexSymbol>,
    active: IndexSymbol?,
    onDown: (IndexSymbol) -> Unit,
    onMove: (IndexSymbol) -> Unit,
    onUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val haptics by androidx.compose.runtime.rememberUpdatedState(LocalHapticsEnabled.current)
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()

    // 離したあとも、波が戻る間は直前の頂点を覚えておく。
    var lastApex by remember { mutableStateOf<IndexSymbol?>(null) }
    if (active != null) lastApex = active
    val amplitude by animateFloatAsState(
        targetValue = if (active != null) 1f else 0f,
        animationSpec = tween(if (active != null) 30 else 100),
        label = "indexWave",
    )

    val letterStyle = remember {
        TextStyle(color = HomeColors.Text, fontSize = 16.5.sp, fontWeight = FontWeight.Medium, shadow = HomeColors.TextShadow)
    }
    val guideStyle = remember { TextStyle(color = GUIDE_TEXT, fontSize = 29.sp, fontWeight = FontWeight.Medium) }
    val letterLayouts = remember(symbols, measurer) {
        symbols.mapNotNull { s -> s.heading?.let { s to measurer.measure(it.toString(), letterStyle) } }.toMap()
    }
    val guideLayouts = remember(symbols, measurer) {
        symbols.mapNotNull { s -> s.heading?.let { s to measurer.measure(it.toString(), guideStyle) } }.toMap()
    }

    val count = symbols.size
    val latestSymbols by rememberUpdatedState(symbols)
    val latestDown by rememberUpdatedState(onDown)
    val latestMove by rememberUpdatedState(onMove)
    val latestUp by rememberUpdatedState(onUp)

    BoxWithConstraints(modifier.fillMaxSize()) {
        // 画面(ウィンドウ)の高さ dp。索引の列は下端基準で置くので、高さが要る。
        val screenHeightDp = maxHeight.value
        Canvas(Modifier.fillMaxSize()) {
            val screenH = size.height / density.density
            val cx = size.width / density.density - IndexLayout.CENTER_FROM_RIGHT
            val apexIndex = lastApex?.let { symbols.indexOf(it) } ?: -1
            for (i in 0 until count) {
                val dx = if (apexIndex >= 0) IndexLayout.waveOffset(i - apexIndex) * amplitude else 0f
                val x = (cx - dx) * density.density
                val y = IndexLayout.centerY(i, count, screenH) * density.density
                drawSymbol(symbols[i], Offset(x, y), letterLayouts[symbols[i]])
            }
            // ガイドの円(IX5): 頂点の記号の中心から 34 dp 左、高さは触れている記号の中心。
            if (active != null) {
                val ai = symbols.indexOf(active)
                if (ai >= 0) {
                    val gx = (cx - IndexLayout.waveOffset(0) - IndexLayout.GUIDE_OFFSET) * density.density
                    val gy = IndexLayout.centerY(ai, count, screenH) * density.density
                    drawCircle(GUIDE_FILL, radius = IndexLayout.GUIDE_DIAMETER / 2f * density.density, center = Offset(gx, gy))
                    guideLayouts[active]?.let { l ->
                        drawText(l, topLeft = Offset(gx - l.size.width / 2f, gy - l.size.height / 2f))
                    }
                }
            }
        }

        // 触れる範囲: 列の幅 48 dp、高さは記号の列だけ(IX3)。右端のジェスチャー領域にかかるので、システムの戻る操作から除外する。
        if (count > 0) {
            val topDp = IndexLayout.top(count, screenHeightDp)
            val heightDp = IndexLayout.bottom(count, screenHeightDp) - topDp
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = -(IndexLayout.CENTER_FROM_RIGHT - IndexLayout.TOUCH_HALF_WIDTH).dp, y = topDp.dp)
                    .width((IndexLayout.TOUCH_HALF_WIDTH * 2).dp)
                    .height(heightDp.dp)
                    .systemGestureExclusion()
                    .pointerInput(count, screenHeightDp) {
                        awaitEachGesture {
                            fun symbolAt(localY: Float): IndexSymbol {
                                val yDp = localY / density.density + topDp
                                return latestSymbols[IndexLayout.nearest(yDp, latestSymbols.size, screenHeightDp)]
                            }
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            var current = symbolAt(down.position.y)
                            if (haptics) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            latestDown(current)
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull() ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                change.consume()
                                val s = symbolAt(change.position.y)
                                if (s != current) {
                                    current = s
                                    if (haptics) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    latestMove(s)
                                }
                            }
                            if (haptics) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            latestUp()
                        }
                    },
            )
        }
    }
}

private val GUIDE_FILL = Color(0xE6232840)
private val GUIDE_TEXT = Color(0xFF8D909C)

/** 1 記号を [center](px)に描く。`☆` と `○` は文字ではなく線で描く(フォントの字形に頼らない)。 */
private fun DrawScope.drawSymbol(symbol: IndexSymbol, center: Offset, layout: TextLayoutResult?) {
    val d = density
    when (symbol.kind) {
        IndexSymbol.Kind.HEADING -> layout?.let {
            drawText(it, topLeft = Offset(center.x - it.size.width / 2f, center.y - it.size.height / 2f))
        }
        IndexSymbol.Kind.HOME -> {
            // 輪郭だけの星(外接円の半径 6 dp)
            val r = 6f * d
            val path = Path()
            for (k in 0 until 10) {
                val a = -PI / 2 + k * PI / 5
                val rr = if (k % 2 == 0) r else r * 0.42f
                val p = Offset(center.x + (rr * cos(a)).toFloat(), center.y + (rr * sin(a)).toFloat() + r * 0.08f)
                if (k == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            path.close()
            drawPath(path, HomeColors.Text, style = Stroke(width = 1.4f * d))
        }
        IndexSymbol.Kind.OWN ->
            drawCircle(HomeColors.Text, radius = 3.2f * d, center = center, style = Stroke(width = 1.4f * d))
        IndexSymbol.Kind.SELECTED -> {
            // チェック(`Edit favorites` の `Selected` へ)
            val path = Path().apply {
                moveTo(center.x - 6f * d, center.y + 0.5f * d)
                lineTo(center.x - 2f * d, center.y + 4.5f * d)
                lineTo(center.x + 6f * d, center.y - 4.5f * d)
            }
            drawPath(path, HomeColors.Text, style = Stroke(width = 1.6f * d, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
    }
}

