package dev.shinano.launcher.minisaki.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.minisaki.autonomy.ActionLogEntry
import dev.shinano.launcher.minisaki.autonomy.EveningInventoryDraft
import dev.shinano.launcher.minisaki.autonomy.PendingA2Item
import dev.shinano.launcher.minisaki.autonomy.VipReplyDraft
import dev.shinano.launcher.minisaki.domain.FocusGoal
import dev.shinano.launcher.minisaki.domain.FocusPhase
import dev.shinano.launcher.minisaki.domain.PreflightSummary
import dev.shinano.launcher.minisaki.domain.ReviewCard
import dev.shinano.launcher.minisaki.domain.ReviewGrade
import dev.shinano.launcher.ui.theme.SurfaceColors

/** 予定 5 分前プレフライトカード(ENG-16)。 */
@Composable
fun PreflightBanner(
    preflight: PreflightSummary,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xEE232940))
            .padding(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            BasicText("まもなく: ${preflight.title}", style = TextStyle(color = SurfaceColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium))
            BasicText("閉じる", style = TextStyle(color = Color(0xFFA9B6FF), fontSize = 12.sp), modifier = Modifier.clickable(onClick = onDismiss))
        }
        preflight.location?.let {
            Spacer(Modifier.height(2.dp))
            BasicText("場所: $it", style = TextStyle(color = SurfaceColors.SubText, fontSize = 12.sp))
        }
        Spacer(Modifier.height(6.dp))
        preflight.checklist.forEach { item ->
            BasicText("・$item", style = TextStyle(color = SurfaceColors.Text, fontSize = 13.sp, lineHeight = 18.sp))
        }
    }
}

/** ミニ咲季コントロールシート(勝負どころ・フェーズ切替・誤検知フィードバック。ENG-13 / ENG-15 / ENG-16)。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FocusGoalsSheet(
    phase: FocusPhase,
    streakDays: Int,
    goals: List<FocusGoal>,
    hasLastEvent: Boolean,
    dueReviews: Int,
    onSelectPhase: (FocusPhase) -> Unit,
    onToggleGoal: (String) -> Unit,
    onAddGoal: (String) -> Unit,
    onRemoveGoal: (String) -> Unit,
    onMarkWrong: () -> Unit,
    onOpenReview: () -> Unit,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit,
) {
    val newGoal = rememberTextFieldState()
    SheetBackdrop(onClose) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            BasicText("ミニ咲季 コントロール", style = TextStyle(color = SurfaceColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Medium))
            if (streakDays > 0) {
                BasicText("継続 ${streakDays}日", style = TextStyle(color = Color(0xFFFFB74D), fontSize = 13.sp, fontWeight = FontWeight.Medium))
            }
        }
        Spacer(Modifier.height(12.dp))

        BasicText("フェーズ切替", style = TextStyle(color = SurfaceColors.SubText, fontSize = 12.sp))
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FocusPhase.entries.forEach { p ->
                val selected = p == phase
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) Color(0xFFE5536B) else Color(0xFF2B324A))
                        .clickable { onSelectPhase(p) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    BasicText(p.label, style = TextStyle(color = Color.White, fontSize = 13.sp))
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        BasicText("今日の勝負どころ (最大 3 件)", style = TextStyle(color = SurfaceColors.SubText, fontSize = 12.sp))
        Spacer(Modifier.height(6.dp))
        if (goals.isEmpty()) {
            BasicText("まだ登録されていません", style = TextStyle(color = SurfaceColors.SubText, fontSize = 13.sp))
        } else {
            goals.forEach { g ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF252B40))
                        .clickable { onToggleGoal(g.id) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        text = (if (g.done) "✓ " else "○ ") + g.title,
                        style = TextStyle(color = if (g.done) Color(0xFF81C784) else SurfaceColors.Text, fontSize = 14.sp),
                        modifier = Modifier.weight(1f),
                    )
                    BasicText("削除", style = TextStyle(color = SurfaceColors.SubText, fontSize = 12.sp), modifier = Modifier.clickable { onRemoveGoal(g.id) })
                }
            }
        }
        if (goals.size < 3) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(
                    state = newGoal,
                    textStyle = TextStyle(color = SurfaceColors.Text, fontSize = 14.sp),
                    cursorBrush = SolidColor(SurfaceColors.Text),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF252B40))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    decorator = { inner ->
                        Box {
                            if (newGoal.text.isEmpty()) BasicText("勝負どころを追加…", style = TextStyle(color = SurfaceColors.SubText, fontSize = 14.sp))
                            inner()
                        }
                    },
                )
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF394466))
                        .clickable {
                            val t = newGoal.text.toString().trim()
                            if (t.isNotEmpty()) {
                                onAddGoal(t)
                                newGoal.clearText()
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    BasicText("追加", style = TextStyle(color = Color.White, fontSize = 13.sp))
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (dueReviews > 0) {
                SheetChip("復習カード ($dueReviews)", Color(0xFF3D5AFE), onOpenReview)
            }
            if (hasLastEvent) {
                SheetChip("直前の検知が違う", Color(0xFF4A3040), onMarkWrong)
            }
            SheetChip("設定を開く", Color(0xFF2B324A), onOpenSettings)
        }
    }
}

/** 復習カードシート(間隔反復・ENG-16)。 */
@Composable
fun ReviewCardSheet(
    dueCards: List<ReviewCard>,
    onGrade: (String, ReviewGrade) -> Unit,
    onClose: () -> Unit,
) {
    val card = dueCards.firstOrNull()
    var revealed by remember(card?.id) { mutableStateOf(false) }

    SheetBackdrop(onClose) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            BasicText("復習カード", style = TextStyle(color = SurfaceColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Medium))
            BasicText("残り ${dueCards.size} 枚", style = TextStyle(color = SurfaceColors.SubText, fontSize = 13.sp))
        }
        Spacer(Modifier.height(14.dp))
        if (card == null) {
            BasicText("いま復習するカードはないわ。おつかれさま！", style = TextStyle(color = SurfaceColors.Text, fontSize = 15.sp))
            Spacer(Modifier.height(14.dp))
            SheetChip("閉じる", Color(0xFF2B324A), onClose)
        } else {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF252B40))
                    .padding(16.dp),
            ) {
                BasicText(card.front, style = TextStyle(color = SurfaceColors.Text, fontSize = 16.sp, lineHeight = 22.sp))
                if (revealed) {
                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x33FFFFFF)))
                    Spacer(Modifier.height(12.dp))
                    BasicText(card.back, style = TextStyle(color = Color(0xFFCFD8FF), fontSize = 14.sp, lineHeight = 20.sp))
                }
            }
            Spacer(Modifier.height(14.dp))
            if (!revealed) {
                SheetChip("答えを見る", Color(0xFFE5536B)) { revealed = true }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SheetChip("もう一度", Color(0xFF6B2D3B)) { onGrade(card.id, ReviewGrade.AGAIN) }
                    SheetChip("できた", Color(0xFF2E6B4E)) { onGrade(card.id, ReviewGrade.GOOD) }
                    SheetChip("余裕", Color(0xFF2D4F8A)) { onGrade(card.id, ReviewGrade.EASY) }
                }
            }
        }
    }
}

@Composable
private fun SheetBackdrop(onClose: () -> Unit, content: @Composable () -> Unit) {
    BackHandler(onBack = onClose)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x88000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)
            .navigationBarsPadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(Color(0xFF1A1E2E))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .padding(20.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun SheetChip(label: String, bg: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        BasicText(label, style = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium))
    }
}

/**
 * 自律実行インボックス(M6「なんでそうしたの？」・M7 A2 束ね承認・VIP 返信下書き・夜棚卸し)。
 * 外部作成は必ずここの 1 タップ承認を経由し、メッセージ送信(A3)は絶対に自動実行しない。
 */
@Composable
fun AutonomyInboxSheet(
    reasonLine: String?,
    pendingA2: List<PendingA2Item>,
    vipDrafts: List<VipReplyDraft>,
    eveningInventory: EveningInventoryDraft?,
    recentLogs: List<ActionLogEntry>,
    onApproveA2: (String) -> Unit,
    onRejectA2: (String) -> Unit,
    onDeferA2: (String) -> Unit,
    onCopyVipDraft: (String, String) -> Unit,
    onAdoptEveningCandidate: (String) -> Unit,
    onDismissEvening: () -> Unit,
    onClose: () -> Unit,
) {
    SheetBackdrop(onClose) {
        BasicText("ミニ咲季 行動ログと確認待ち", style = TextStyle(color = SurfaceColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Medium))
        reasonLine?.let {
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF252B40))
                    .padding(12.dp),
            ) {
                BasicText("なんでそうしたの？", style = TextStyle(color = Color(0xFFA9B6FF), fontSize = 12.sp))
                Spacer(Modifier.height(2.dp))
                BasicText(it, style = TextStyle(color = SurfaceColors.Text, fontSize = 13.sp, lineHeight = 18.sp))
            }
        }

        if (pendingA2.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            BasicText("A2 確認待ち (${pendingA2.size} 件・1タップ承認)", style = TextStyle(color = SurfaceColors.SubText, fontSize = 12.sp))
            Spacer(Modifier.height(6.dp))
            pendingA2.take(3).forEach { item ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF252B40))
                        .padding(12.dp),
                ) {
                    BasicText(item.title, style = TextStyle(color = SurfaceColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium))
                    BasicText(item.detail, style = TextStyle(color = SurfaceColors.SubText, fontSize = 12.sp))
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SheetChip("承認", Color(0xFF2E6B4E)) { onApproveA2(item.id) }
                        SheetChip("あとで", Color(0xFF394466)) { onDeferA2(item.id) }
                        SheetChip("却下", Color(0xFF6B2D3B)) { onRejectA2(item.id) }
                    }
                }
            }
        }

        if (vipDrafts.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            BasicText("VIP 返信下書き (自動送信しません)", style = TextStyle(color = SurfaceColors.SubText, fontSize = 12.sp))
            Spacer(Modifier.height(6.dp))
            vipDrafts.take(2).forEach { draft ->
                val firstReply = draft.suggestions.firstOrNull().orEmpty()
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF252B40))
                        .padding(12.dp),
                ) {
                    BasicText("${draft.sender} さんへの下書き", style = TextStyle(color = SurfaceColors.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium))
                    BasicText(firstReply, style = TextStyle(color = SurfaceColors.SubText, fontSize = 12.sp))
                    Spacer(Modifier.height(6.dp))
                    SheetChip("下書きコピーしてアプリを開く", Color(0xFF394466)) { onCopyVipDraft(draft.packageName, firstReply) }
                }
            }
        }

        eveningInventory?.let { inv ->
            Spacer(Modifier.height(12.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF252B40))
                    .padding(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    BasicText("夜の棚卸し下書き (${inv.dateIso})", style = TextStyle(color = SurfaceColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium))
                    BasicText("閉じる", style = TextStyle(color = Color(0xFFA9B6FF), fontSize = 12.sp), modifier = Modifier.clickable(onClick = onDismissEvening))
                }
                Spacer(Modifier.height(4.dp))
                BasicText(inv.summaryLine, style = TextStyle(color = SurfaceColors.SubText, fontSize = 12.sp))
                if (inv.tomorrowCandidates.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    inv.tomorrowCandidates.forEach { cand ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            BasicText("・$cand", style = TextStyle(color = SurfaceColors.Text, fontSize = 13.sp), modifier = Modifier.weight(1f))
                            SheetChip("明日に追加", Color(0xFF2E6B4E)) { onAdoptEveningCandidate(cand) }
                        }
                    }
                }
            }
        }

        if (recentLogs.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            BasicText("直近の行動ログ", style = TextStyle(color = SurfaceColors.SubText, fontSize = 12.sp))
            Spacer(Modifier.height(4.dp))
            recentLogs.take(4).forEach { log ->
                BasicText(
                    text = "[${log.level.name}/${log.outcome}] ${log.action}: ${log.reasonLine}",
                    style = TextStyle(color = SurfaceColors.SubText, fontSize = 11.sp, lineHeight = 16.sp),
                )
            }
        }
    }
}
