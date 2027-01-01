package dev.shinano.launcher.ui

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.data.PersonaCardState
import dev.shinano.launcher.minisaki.autonomy.PowerMode
import dev.shinano.launcher.minisaki.domain.Expression
import dev.shinano.launcher.minisaki.domain.FocusPhase
import dev.shinano.launcher.minisaki.domain.MiniSakiUiState
import dev.shinano.launcher.minisaki.ui.ExpressionAvatar
import dev.shinano.launcher.ui.theme.LocalHomeTone

/**
 * ホームのペルソナカード(SPEC-M18 M23 / ENG-12・ENG-13・ENG-16)。
 * ミニ咲季が有効なときは表情差分アバター・状態に応じた一言・ストリーク/勝負どころ/復習チップを表示し、
 * オフのときは従来のペルソナカードとしてそのまま振る舞う。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PersonaCard(
    state: PersonaCardState,
    avatar: Bitmap?,
    onClick: () -> Unit,
    miniSaki: MiniSakiUiState? = null,
    expressions: Map<Expression, Bitmap> = emptyMap(),
    onOpenControls: (() -> Unit)? = null,
    onOpenReview: (() -> Unit)? = null,
    onOpenAutonomyInbox: (() -> Unit)? = null,
) {
    val tone = LocalHomeTone.current
    val noIndication = remember { MutableInteractionSource() }
    val activeMini = miniSaki?.takeIf { it.enabled }
    val image = remember(avatar) { avatar?.asImageBitmap() }

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = HomeMetrics.RowHeight)
            .pressHighlight()
            .combinedClickable(
                interactionSource = noIndication,
                indication = null,
                onClick = onClick,
                onLongClick = onOpenControls,
            )
            .padding(start = HomeMetrics.RowIconStart, end = HomeMetrics.RowEnd, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (activeMini != null) {
            ExpressionAvatar(
                expression = activeMini.expression,
                expressionBitmap = expressions[activeMini.expression],
                fallbackAvatar = avatar,
                size = HomeMetrics.RowIconSize,
            )
        } else {
            Box(Modifier.size(HomeMetrics.RowIconSize).clip(CircleShape).background(Color(0x66000000)), contentAlignment = Alignment.Center) {
                if (image != null) {
                    Image(bitmap = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(HomeMetrics.RowIconSize))
                } else {
                    BasicText(text = state.name.take(1), style = TextStyle(color = Color.White, fontSize = 20.sp))
                }
            }
        }
        Spacer(Modifier.width(HomeMetrics.RowIconLabelGap))
        Column(Modifier.weight(1f)) {
            val headerParts = buildList {
                add(state.name)
                if (state.waiting > 0) add("未配信 ${state.waiting} 件")
                if (activeMini != null && activeMini.focusPhase != FocusPhase.NORMAL) add(activeMini.focusPhase.label)
                if (activeMini != null && activeMini.powerMode != PowerMode.NORMAL) add(activeMini.powerMode.label)
                if (activeMini != null && activeMini.streakDays > 0) add("🔥${activeMini.streakDays}日")
            }
            BasicText(
                text = headerParts.joinToString(" · "),
                style = TextStyle(color = tone.text, fontSize = 16.sp, shadow = tone.shadow),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val displayLine = activeMini?.line?.takeIf { it.isNotBlank() } ?: state.line
            BasicText(
                text = displayLine,
                style = TextStyle(color = tone.subText, fontSize = 14.sp, lineHeight = 20.sp, shadow = tone.shadow),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (activeMini != null) {
                // M6: ルーチン実行結果 1 行 + 必要ならボタン 1 つ(「確認 ○件」または「なんで？」)
                activeMini.routineResultLine?.let { resultLine ->
                    Spacer(Modifier.height(3.dp))
                    BasicText(
                        text = resultLine,
                        style = TextStyle(color = tone.text, fontSize = 12.sp, shadow = tone.shadow),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val activeGoals = activeMini.focusGoals.count { !it.done }
                val chips = buildList {
                    when {
                        activeMini.approvalChipLabel != null -> add(activeMini.approvalChipLabel to onOpenAutonomyInbox)
                        activeMini.pendingA2Count > 0 -> add("確認 ${activeMini.pendingA2Count} 件" to onOpenAutonomyInbox)
                        activeMini.vipDraftCount > 0 -> add("返信下書き ${activeMini.vipDraftCount} 件" to onOpenAutonomyInbox)
                        activeMini.eveningInventory != null -> add("夜の棚卸し" to onOpenAutonomyInbox)
                        activeMini.routineReasonLine != null -> add("なんで？" to onOpenAutonomyInbox)
                    }
                    activeMini.badge?.let { add(it to onOpenControls) }
                    if (activeGoals > 0) add("勝負 $activeGoals 件" to onOpenControls)
                    if (activeMini.dueReviews > 0) add("復習 ${activeMini.dueReviews} 枚" to onOpenReview)
                }
                if (chips.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        chips.take(3).forEach { (text, action) ->
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0x66000000))
                                    .then(if (action != null) Modifier.combinedClickable(onClick = action) else Modifier)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                BasicText(text, style = TextStyle(color = Color.White, fontSize = 11.sp), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}
