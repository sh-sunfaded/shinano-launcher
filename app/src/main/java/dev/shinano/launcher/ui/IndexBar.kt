package dev.shinano.launcher.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.domain.AppGrouping
import dev.shinano.launcher.ui.theme.LauncherColors

/**
 * ドロワー右端の索引 `A`〜`Z` と `#`(F4)。タップで頭出し、押しっぱなしのなぞりで連続移動。
 * [present] にない頭文字は薄く表示する(押すと直後の見出しへ飛ぶのは呼び出し側の責務)。
 * [onSelect] には押された位置の頭文字を渡し、[onRelease] は指を離したときに呼ぶ。
 */
@Composable
fun IndexBar(
    present: Set<Char>,
    onSelect: (Char) -> Unit,
    onRelease: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val headings = AppGrouping.headings
    val select by rememberUpdatedState(onSelect)
    val release by rememberUpdatedState(onRelease)
    Column(
        modifier = modifier
            .width(32.dp)
            .fillMaxHeight()
            .pointerInput(Unit) {
                awaitEachGesture {
                    fun letterAt(y: Float): Char {
                        val i = (y / size.height * headings.size).toInt().coerceIn(0, headings.lastIndex)
                        return headings[i]
                    }
                    val down = awaitFirstDown()
                    down.consume()
                    select(letterAt(down.position.y))
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        change.consume()
                        select(letterAt(change.position.y))
                    }
                    release()
                }
            },
    ) {
        headings.forEach { h ->
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                BasicText(
                    text = h.toString(),
                    style = TextStyle(
                        color = if (h in present) LauncherColors.OnBackground else LauncherColors.Faint,
                        fontSize = 12.sp,
                    ),
                )
            }
        }
    }
}
