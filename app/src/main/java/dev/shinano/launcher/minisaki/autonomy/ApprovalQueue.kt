package dev.shinano.launcher.minisaki.autonomy

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** M27b: 咲季に投げる箱の仕分け先(ENG-26)。Linear 作成・予定変更・返信下書きは毎回確認。 */
enum class TriageDestination(val key: String, val label: String, val alwaysConfirm: Boolean) {
    TASK("task", "タスク", false),
    LINEAR("linear", "Linear候補", true),
    MEMORY_DRAFT("memory_draft", "記憶下書き", false),
    REPLY_DRAFT("reply_draft", "返信下書き", true),
    CALENDAR_DRAFT("calendar_draft", "予定候補", true),
    NOTE("note", "控え", false),
    DISCARD("discard", "破棄", false);

    companion object {
        fun fromKey(key: String?): TriageDestination = entries.firstOrNull { it.key == key } ?: NOTE
    }
}

/** サーバ(`GET /v1/approvals`)から同期される承認キューカード(ENG-26)。 */
@Serializable
data class ApprovalQueueItem(
    val id: String,
    @SerialName("capture_id") val captureId: String,
    val state: String = "awaiting_approval",
    val destination: String,
    @SerialName("card_prompt") val cardPrompt: String,
    val title: String,
    @SerialName("draft_body") val draftBody: String = "",
    val expression: String = "normal",
    @SerialName("saki_line") val sakiLine: String = "",
    val urgent: Boolean = false,
    @SerialName("requires_explicit_confirm") val requiresExplicitConfirm: Boolean = false,
    @SerialName("idempotency_tag") val idempotencyTag: String = "",
    @SerialName("created_at") val createdAt: Long = 0L,
    @SerialName("updated_at") val updatedAt: Long = 0L,
) {
    val destinationEnum: TriageDestination get() = TriageDestination.fromKey(destination)
    val needsExplicitConfirm: Boolean get() = requiresExplicitConfirm || destinationEnum.alwaysConfirm
}

/** スマホからサーバ(`POST /v1/approvals/decisions`)へ送る承認/修正/破棄の決定(ENG-26)。 */
@Serializable
data class ApprovalDecisionPayload(
    @SerialName("approval_id") val approvalId: String,
    val decision: String, // "approve" | "edit" | "reject"
    @SerialName("edited_title") val editedTitle: String? = null,
    @SerialName("edited_body") val editedBody: String? = null,
    @SerialName("edited_destination") val editedDestination: String? = null,
    val wrong: Boolean = false,
    @SerialName("decided_at") val decidedAt: Long,
)

@OptIn(ExperimentalSerializationApi::class)
object ApprovalQueueCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
    }

    @Serializable
    private data class ApprovalsEnvelope(val approvals: List<ApprovalQueueItem> = emptyList())

    @Serializable
    private data class DecisionsRequest(val decisions: List<ApprovalDecisionPayload>)

    @Serializable
    private data class DecisionsResponse(val accepted: List<String> = emptyList())

    fun decodeApprovals(body: String): List<ApprovalQueueItem>? =
        runCatching { json.decodeFromString(ApprovalsEnvelope.serializer(), body).approvals }.getOrNull()

    fun encodeItem(item: ApprovalQueueItem): String = json.encodeToString(ApprovalQueueItem.serializer(), item)

    fun decodeItem(raw: String): ApprovalQueueItem? = runCatching { json.decodeFromString(ApprovalQueueItem.serializer(), raw) }.getOrNull()

    fun encodeDecision(item: ApprovalDecisionPayload): String = json.encodeToString(ApprovalDecisionPayload.serializer(), item)

    fun decodeDecision(raw: String): ApprovalDecisionPayload? = runCatching { json.decodeFromString(ApprovalDecisionPayload.serializer(), raw) }.getOrNull()

    fun encodeDecisionsBatch(list: List<ApprovalDecisionPayload>): ByteArray =
        json.encodeToString(DecisionsRequest.serializer(), DecisionsRequest(list)).toByteArray()

    fun decodeAccepted(body: String, sent: List<ApprovalDecisionPayload>): Set<String>? =
        runCatching { json.decodeFromString(DecisionsResponse.serializer(), body) }.getOrNull()?.accepted?.toSet()?.let { ids ->
            sent.mapNotNullTo(HashSet()) { d -> d.approvalId.takeIf { it in ids } }
        }
}

/**
 * M27b 承認カードの束ね表示と介入予算制御(ENG-26)。
 * 既定では夜の棚卸し(19 時以降)に束ね、急ぎ(`urgent=true`)だけ即時表示する。
 * 1 日の承認表示上限は最大 3 回(表に出る介入予算 5 回/日の内側)。
 */
object ApprovalBundler {
    const val EVENING_START_HOUR = 19
    const val MAX_SURFACED_PER_DAY = 3

    /** いまホームカードに表出してよい承認カード(介入予算内)。 */
    fun surfaceableNow(
        items: List<ApprovalQueueItem>,
        hour: Int,
        surfacedToday: Int,
        maxPerDay: Int = MAX_SURFACED_PER_DAY,
    ): List<ApprovalQueueItem> {
        val remaining = (maxPerDay - surfacedToday).coerceAtLeast(0)
        if (remaining == 0) return emptyList()
        val isEvening = hour >= EVENING_START_HOUR
        val eligible = items.filter { it.urgent || isEvening }
            .sortedWith(compareByDescending<ApprovalQueueItem> { it.urgent }.thenBy { it.createdAt })
        return eligible.take(remaining)
    }

    /** ペルソナカード上の短いチップ文言。 */
    fun chipLabel(items: List<ApprovalQueueItem>, hour: Int): String? {
        if (items.isEmpty()) return null
        val urgentCount = items.count { it.urgent }
        return when {
            urgentCount > 0 -> "急ぎ承認 $urgentCount 件"
            hour >= EVENING_START_HOUR -> "承認待ち ${items.size} 件"
            else -> "夜の承認 ${items.size} 件"
        }
    }
}
