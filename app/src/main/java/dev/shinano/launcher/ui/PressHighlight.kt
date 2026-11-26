package dev.shinano.launcher.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import dev.shinano.launcher.ui.theme.LocalHomeTone
import kotlin.math.hypot
import kotlin.math.max

/**
 * 押した瞬間に、触れた位置から白い波紋が広がり、約 200 ms で行全体の角丸(ピル)のハイライトになる。指を離すまで保つ
 * (SPEC-v0.2 HM5・LP1)。小さな円が押した瞬間から見え、約 50 ms でも十分に見える。離す(スクロールが始まって
 * ポインタが奪われる場合も含む)と、約 150 ms で消える。
 *
 * `clickable` の押下表示は、スクロール中の誤表示を避けるため約 100 ms 遅れるので使わず、`pointerInput` で触れた瞬間に取る。
 */
@Composable
fun Modifier.pressHighlight(): Modifier {
    val tone = LocalHomeTone.current
    var pressed by remember { mutableStateOf(false) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val spread = remember { Animatable(0f) }
    val fade = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        if (pressed) {
            fade.snapTo(1f)
            spread.snapTo(0f)
            spread.animateTo(1f, tween(HomeMetrics.RippleMillis, easing = FastOutSlowInEasing))
        } else {
            fade.animateTo(0f, tween(HomeMetrics.HighlightOutMillis))
        }
    }
    return this
        .drawBehind {
            if (fade.value > 0f) {
                val corner = HomeMetrics.HighlightCorner.toPx()
                val clip = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(corner))) }
                // 触れた位置から、いちばん遠い角まで広がる。
                val maxRadius = hypot(max(origin.x, size.width - origin.x), max(origin.y, size.height - origin.y))
                clipPath(clip) {
                    drawCircle(
                        color = tone.highlight,
                        radius = maxRadius * spread.value,
                        center = origin,
                        alpha = fade.value,
                    )
                }
            }
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                origin = down.position
                pressed = true
                waitForUpOrCancellation()
                pressed = false
            }
        }
}
