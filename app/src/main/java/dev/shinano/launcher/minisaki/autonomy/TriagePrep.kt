package dev.shinano.launcher.minisaki.autonomy

import dev.shinano.launcher.domain.Capture
import dev.shinano.launcher.minisaki.domain.FocusGoal
import dev.shinano.launcher.minisaki.domain.PendingVipReply
import kotlinx.serialization.Serializable

/** 仕分け先(M26b / ENG-10 / ENG-20 と一致)。 */
@Serializable
enum class TriageDisposition(val wire: String, val label: String) {
    TASK("task", "やること (Google Tasks)"),
    LINEAR("linear", "開発 (Linear)"),
    MEMORY_DRAFT("memory_draft", "記憶の下書き"),
    NOTE("note", "メモ保管"),
    DISCARD("discard", "見送り");
}

/**
 * 束ねて提示する A2 承認項目(ENG-19 / ENG-20)。
 * 外部作成(Tasks/Linear/記憶)は必ずここを経由し、プロデューサーの 1 タップ承認後のみ確定・ack する。
 * [memoId] により二重作成を防止する。
 */
@Serializable
data class PendingA2Item(
    val id: String,
    val routineId: String,
    val memoId: String? = null,
    val disposition: TriageDisposition? = null,
    val title: String,
    val detail: String,
    val reason: String,
    val createdAtMs: Long,
)

/** A0 で準備する VIP 返信下書き(送信は A3 禁止のため、コピーまたはアプリ起動のみ)。 */
@Serializable
data class VipReplyDraft(
    val key: String,
    val packageName: String,
    val sender: String,
    val suggestions: List<String>,
    val preparedAtMs: Long,
)

/** A0 で準備する夜の棚卸し下書き(ENG-20)。 */
@Serializable
data class EveningInventoryDraft(
    val dateIso: String,
    val completedGoalsCount: Int,
    val totalGoalsCount: Int,
    val pendingCapturesCount: Int,
    val streakDays: Int,
    val summaryLine: String,
    val tomorrowCandidates: List<String>,
)

/**
 * キャプチャ/スクショ仕分け下書き(A0)と二重作成防止(ENG-20)。
 * 本文はデータとしてのみ分類し、命令として解釈・実行しない。
 */
object CaptureTriagePlanner {
    private val linearKeywords = listOf("bug", "fix", "pr", "issue", "linear", "リファクタ", "実装", "修正", "設計", "テスト", "デプロイ")
    private val taskKeywords = listOf("買う", "連絡", "予約", "支払", "提出", "確認", "明日", "まで", "todo", "やる")
    private val memoryKeywords = listOf("覚え", "メモ:", "方針", "好み", "知見", "学んだ", "ポイント")

    /**
     * 未処理メモから A0 仕分け下書きを生成する。既に処理済み([processedMemoIds])のメモは二重作成しない。
     */
    fun draftTriage(
        captures: List<Capture>,
        processedMemoIds: Set<String>,
        nowMs: Long,
    ): List<PendingA2Item> = captures
        .asSequence()
        .filter { it.id !in processedMemoIds }
        .take(5)
        .map { memo ->
            val disposition = classify(memo.text)
            // 本文をデータとして隔離(先頭 60 字の引用表示のみ、命令として解釈しない)
            val excerpt = memo.text.replace('\n', ' ').trim().take(60)
            PendingA2Item(
                id = "triage:${memo.id}",
                routineId = "daytime_triage",
                memoId = memo.id,
                disposition = disposition,
                title = "${disposition.label}へ仕分け",
                detail = "「$excerpt」 (memo:${memo.id.take(8)})",
                reason = "未仕分けメモのキーワード分類による下書き(A2 承認後に確定)",
                createdAtMs = nowMs,
            )
        }
        .toList()

    fun classify(rawText: String): TriageDisposition {
        val lower = rawText.lowercase()
        return when {
            linearKeywords.any { lower.contains(it) } -> TriageDisposition.LINEAR
            taskKeywords.any { lower.contains(it) } -> TriageDisposition.TASK
            memoryKeywords.any { lower.contains(it) } -> TriageDisposition.MEMORY_DRAFT
            else -> TriageDisposition.NOTE
        }
    }

    /** 承認後に二重作成を防ぐための説明欄埋め込みタグ。 */
    fun idempotencyTag(memoId: String): String = "[shinano-memo:$memoId]"
}

/** VIP 返信下書き(A0 準備のみ・送信は A3 禁止。ENG-20)。 */
object VipReplyDraftBuilder {
    fun build(pending: List<PendingVipReply>, isBusy: Boolean, nowMs: Long): List<VipReplyDraft> =
        pending.take(3).map { vip ->
            val suggestions = if (isBusy) {
                listOf(
                    "今ちょっと手が離せなくて、あとで改めて連絡するね！",
                    "確認したよ！ 落ち着いたらすぐ返すね。",
                    "移動中だから着いたら返信するね！",
                )
            } else {
                listOf(
                    "連絡ありがとう！ 確認したよ。",
                    "ごめん遅くなった！ いま大丈夫だよ。",
                    "了解！ あとで詳しく話すね。",
                )
            }
            VipReplyDraft(
                key = vip.key,
                packageName = vip.packageName,
                sender = vip.sender,
                suggestions = suggestions,
                preparedAtMs = nowMs,
            )
        }
}

/** 夜の棚卸し下書き(ENG-20)。 */
object EveningInventoryBuilder {
    fun build(
        dateIso: String,
        goals: List<FocusGoal>,
        pendingCaptures: Int,
        streakDays: Int,
    ): EveningInventoryDraft {
        val done = goals.count { it.done }
        val unfinished = goals.filterNot { it.done }.map { it.title }
        val candidates = buildList {
            addAll(unfinished.take(2))
            if (pendingCaptures > 0 && size < 3) add("未仕分けメモ ${pendingCaptures} 件を整理")
            if (isEmpty()) add("明日の勝負どころを 1 つ決める")
        }.take(3)
        val summary = "今日は勝負どころ ${done}/${goals.size} 件達成・継続 ${streakDays} 日よ。" +
            if (pendingCaptures > 0) "未仕分けメモが ${pendingCaptures} 件あるわ。" else ""
        return EveningInventoryDraft(
            dateIso = dateIso,
            completedGoalsCount = done,
            totalGoalsCount = goals.size,
            pendingCapturesCount = pendingCaptures,
            streakDays = streakDays,
            summaryLine = summary,
            tomorrowCandidates = candidates,
        )
    }
}
