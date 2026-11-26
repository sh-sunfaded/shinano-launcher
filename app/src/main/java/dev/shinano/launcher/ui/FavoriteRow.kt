package dev.shinano.launcher.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.NotifFormat
import dev.shinano.launcher.ui.theme.HomeColors

/**
 * 行の右端の開閉ボタン(v0.3 F8)。[visible] が false の間は何も描かず、押せない。
 * v0.2 の通知(NT5。展開ボタン `>` とポップアップカード)は M11 で置き換える。それまでの暫定で右端に置く。
 */
class RowToggle(val visible: Boolean, val expanded: Boolean, val onClick: () -> Unit)

/**
 * ホームのお気に入りの行(SPEC-v0.2 HM4・HM5)。
 *
 * - 高さ 56 dp。アイコン 44 dp(列の左から 6 dp)、ラベルは列の左から 70 dp(画面の x=110 dp)、約 16 sp・1 行・白。
 * - 押した瞬間(約 50 ms)に白い角丸のハイライトを出し、指を離すまで(長押しの確定まで)保つ。
 *   スクロールが始まる(ポインタが奪われる)と消える。
 * - 長押しのメニューは v0.3 のまま(M9 でボトムシートに置き換える)。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FavoriteRow(
    app: AppEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    menuItems: List<MenuItem> = emptyList(),
    onLongPress: () -> Unit = {},
    highlighted: Boolean = false,
    toggle: RowToggle? = null,
    badge: Int = 0,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    val on = pressed || highlighted
    // 出すときは約 50 ms、消すときは少しゆっくり(消え方の観察値はない。暫定 150 ms)。
    val alpha by animateFloatAsState(
        targetValue = if (on) 1f else 0f,
        animationSpec = tween(if (on) HomeMetrics.HighlightInMillis else HomeMetrics.HighlightOutMillis, easing = LinearEasing),
        label = "rowHighlight",
    )
    val noIndication = remember { MutableInteractionSource() }

    Box(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(HomeMetrics.RowHeight)
                .drawBehind {
                    if (alpha > 0f) {
                        drawRoundRect(
                            color = HomeColors.Highlight,
                            cornerRadius = CornerRadius(HomeMetrics.HighlightCorner.toPx()),
                            alpha = alpha,
                        )
                    }
                }
                // 押下は、スクロール中の誤表示を避けるための遅延(clickable の約 100 ms)を待たず、触れた瞬間に取る。
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        pressed = true
                        waitForUpOrCancellation()
                        pressed = false
                    }
                }
                .combinedClickable(
                    interactionSource = noIndication,
                    indication = null,
                    onClick = onClick,
                    onLongClick = if (menuItems.isEmpty()) null else {
                        { onLongPress(); menuOpen = true }
                    },
                )
                .padding(start = HomeMetrics.RowIconStart, end = HomeMetrics.RowEnd),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(app.packageName, HomeMetrics.RowIconSize)
            Spacer(Modifier.width(HomeMetrics.RowIconLabelGap))
            BasicText(
                text = app.label,
                style = TextStyle(
                    color = HomeColors.Text,
                    fontSize = 16.sp,
                    lineHeight = 22.8.sp,
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                    shadow = HomeColors.TextShadow,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (badge > 0) {
                Spacer(Modifier.width(8.dp))
                BasicText(
                    text = NotifFormat.badge(badge),
                    style = TextStyle(color = HomeColors.SubText, fontSize = 14.sp, shadow = HomeColors.TextShadow),
                )
            }
            if (toggle != null && toggle.visible) {
                Box(
                    Modifier
                        .width(48.dp)
                        .fillMaxHeight()
                        .clickable(interactionSource = noIndication, indication = null, onClick = toggle.onClick),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text = if (toggle.expanded) "▼" else "▶",
                        style = TextStyle(color = HomeColors.SubText, fontSize = 14.sp, shadow = HomeColors.TextShadow),
                    )
                }
            }
        }
        if (menuOpen) {
            ContextMenu(items = menuItems, onDismiss = { menuOpen = false })
        }
    }
}
