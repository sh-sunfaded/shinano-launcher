package dev.shinano.launcher.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.NotifFormat
import dev.shinano.launcher.domain.NotifSnapshot
import dev.shinano.launcher.ui.theme.HomeTone
import dev.shinano.launcher.ui.theme.LocalHomeTone

/**
 * ホームのお気に入りの行(SPEC-v0.2 HM4・HM5)。
 *
 * - 高さ 56 dp。アイコン 44 dp(列の左から 6 dp)、ラベルは列の左から 70 dp(画面の x=110 dp)、約 16 sp・1 行・白。
 * - 押した位置から白い波紋が広がり、約 200 ms で行全体の角丸ハイライトになる。指を離すまで保つ。
 *   スクロールが始まる(ポインタが奪われる)と消える([pressHighlight])。
 * - 右スワイプ([onSwipeRight]。GS1: ポップアップ)・左スワイプ([onSwipeLeft]。GS2: 起動)。しきい値([HomeMetrics.RowSwipeThreshold])
 *   に達した時点で、指を離さなくても 1 回だけ呼ぶ。縦スクロールとは、最初の動きの向きで取り合わない。
 *   [onSwipeRight] には、この行の縦の中央の y(px。ウィンドウの座標)を渡す(カードの位置を決めるため)。
 * - 通知があるとき([notif]。NT1): 行が縦に伸び、アイコンは縦中央、テキストは 3 段(上端から 8 dp): ① `アプリ名 · 経過時間`(16 sp)
 *   ② 送信者/タイトル(14 sp)③ 本文(14 sp。通常は 1 行、会話形式は最大 3 行)。最新の 1 件だけ。件数バッジは出さない。
 *   高さは本文 1 行で 80.4 dp、3 行で 126 dp。右端に展開ボタン `>`(NT5。48 × 48 dp)があり、押すとポップアップカードを開く
 *   (右スワイプと同じ。[onSwipeRight] を呼ぶ)。
 * - 長押し(約 400 ms で確定)で [onLongClick] を呼ぶ。確定の振動(`LONG_PRESS`)は `combinedClickable` が出す。
 *   ホームの行も全アプリ一覧の行も、長押しはボトムシート(LP1)を開く。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FavoriteRow(
    app: AppEntry,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onSwipeRight: ((anchorCenterPx: Float) -> Unit)? = null,
    onSwipeLeft: (() -> Unit)? = null,
    notif: NotifSnapshot? = null,
) {
    val tone = LocalHomeTone.current
    val noIndication = remember { MutableInteractionSource() }
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val thresholdPx = with(LocalDensity.current) { HomeMetrics.RowSwipeThreshold.toPx() }

    Box(modifier) {
        Row(
            modifier = Modifier
                .onGloballyPositioned { coords = it }
                .fillMaxWidth()
                .heightIn(min = HomeMetrics.RowHeight)
                // 押下の波紋とハイライト(HM5・LP1)。
                .pressHighlight()
                .combinedClickable(
                    interactionSource = noIndication,
                    indication = null,
                    onClick = onClick,
                    onLongClick = onLongClick,
                )
                // 左右のスワイプ(GS1・GS2)。タップ・長押しより内側に置き、横にドラッグし始めたらタップを取り消す。
                .then(
                    if (onSwipeRight == null && onSwipeLeft == null) Modifier else Modifier.pointerInput(onSwipeRight, onSwipeLeft) {
                        var total = 0f
                        var fired = false
                        detectHorizontalDragGestures(
                            onDragStart = { total = 0f; fired = false },
                            onHorizontalDrag = { change, amount ->
                                change.consume()
                                total += amount
                                if (!fired) {
                                    if (total >= thresholdPx && onSwipeRight != null) {
                                        fired = true
                                        val c = coords
                                        onSwipeRight(if (c != null) c.positionInRoot().y + c.size.height / 2f else 0f)
                                    } else if (total <= -thresholdPx && onSwipeLeft != null) {
                                        fired = true
                                        onSwipeLeft()
                                    }
                                }
                            },
                        )
                    },
                )
                .padding(start = HomeMetrics.RowIconStart, end = HomeMetrics.RowEnd),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(app.packageName, HomeMetrics.RowIconSize)
            Spacer(Modifier.width(HomeMetrics.RowIconLabelGap))
            if (notif == null) {
                BasicText(
                    text = app.label,
                    style = labelStyle(tone),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                val age = remember(notif.postedAt) { NotifFormat.age(notif.postedAt, System.currentTimeMillis()) }
                Column(Modifier.weight(1f).padding(top = NotifTextTop, bottom = NotifTextBottom)) {
                    BasicText(text = "${app.label} · $age", style = labelStyle(tone), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!notif.title.isNullOrBlank()) {
                        BasicText(
                            text = notif.title,
                            style = subStyle(tone).copy(lineHeight = 20.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!notif.text.isNullOrBlank()) {
                        BasicText(
                            text = notif.text,
                            style = subStyle(tone).copy(lineHeight = 22.8.sp),
                            // NT2: 通常の通知は 1 行、会話形式は最大 3 行。
                            maxLines = if (notif.isConversation || notif.isRewritten) 3 else 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // NT5: 展開ボタン `>`(48 × 48 dp)。ポップアップカードを開く。
                Box(
                    Modifier
                        .size(48.dp)
                        .clickable(interactionSource = noIndication, indication = null) {
                            val c = coords
                            onSwipeRight?.invoke(if (c != null) c.positionInRoot().y + c.size.height / 2f else 0f)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(text = ">", style = TextStyle(color = tone.text, fontSize = 20.sp, shadow = tone.shadow))
                }
            }
        }
    }
}

/** NT1: 通知のある行のテキスト: 上端から 8 dp、下は 6.8 dp(本文 1 行で 80.4 dp、3 行で 126 dp になる)。 */
private val NotifTextTop = 8.dp
private val NotifTextBottom = 6.8.dp

private fun labelStyle(tone: HomeTone) = TextStyle(
    color = tone.text,
    fontSize = 16.sp,
    lineHeight = 22.8.sp,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    shadow = tone.shadow,
)

private fun subStyle(tone: HomeTone) = TextStyle(
    color = tone.text,
    fontSize = 14.sp,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    shadow = tone.shadow,
)
