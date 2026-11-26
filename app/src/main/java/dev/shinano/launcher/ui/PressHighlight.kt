package dev.shinano.launcher.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.input.pointer.pointerInput
import dev.shinano.launcher.ui.theme.HomeColors

/**
 * 押した瞬間(約 50 ms)に、白い角丸(ピル)のハイライトを出し、指を離すまで保つ(SPEC-v0.2 HM5)。
 * `clickable` の押下表示は、スクロール中の誤表示を避けるため約 100 ms 遅れるので使わず、`pointerInput` で触れた瞬間に取る。
 * スクロールが始まって(ポインタが奪われて)も、離しても、消える。[forceOn] が true の間は出したままにする(並べ替え中など)。
 */
@Composable
fun Modifier.pressHighlight(forceOn: Boolean = false): Modifier {
    var pressed by remember { mutableStateOf(false) }
    val on = pressed || forceOn
    // 出すときは約 50 ms、消すときは少しゆっくり(消え方の観察値はない。暫定 150 ms)。
    val alpha by animateFloatAsState(
        targetValue = if (on) 1f else 0f,
        animationSpec = tween(if (on) HomeMetrics.HighlightInMillis else HomeMetrics.HighlightOutMillis, easing = LinearEasing),
        label = "pressHighlight",
    )
    return this
        .drawBehind {
            if (alpha > 0f) {
                drawRoundRect(
                    color = HomeColors.Highlight,
                    cornerRadius = CornerRadius(HomeMetrics.HighlightCorner.toPx()),
                    alpha = alpha,
                )
            }
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                pressed = true
                waitForUpOrCancellation()
                pressed = false
            }
        }
}
