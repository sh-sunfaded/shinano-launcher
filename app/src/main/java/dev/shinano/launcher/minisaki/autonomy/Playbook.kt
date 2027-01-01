package dev.shinano.launcher.minisaki.autonomy

import dev.shinano.launcher.minisaki.domain.DialoguePackValidator
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 自律段階 A0〜A3(ENG-18: Feng et al. 2025 の L1〜L5 との衝突を避けるため改名)。
 * - A0: 観察・下書き準備のみ(表に出ない)
 * - A1: 低リスクな日常ルーチンを実行し結果 1 行を報告
 * - A2: 1 タップ事前承認を得てから実行
 * - A3: 外部送信・削除・購入・契約など不可逆行動(端末側で自律実行を常に禁止)
 */
@Serializable
enum class AutonomyLevel(val rank: Int, val label: String) {
    A0(0, "A0 観察・準備"),
    A1(1, "A1 低リスク実行"),
    A2(2, "A2 1タップ承認"),
    A3(3, "A3 自律禁止");
}

/** 端末側が正本として持つ行動許可リスト(ENG-18)。未知行動と A3 行動は検証時に必ず弾く。 */
object AllowedActions {
    /** A0/A1 で許可する安全行動。 */
    val SAFE_ACTIONS: Set<String> = setOf(
        "set_phase",
        "pick_dialogue",
        "check_battery",
        "check_preflight",
        "check_departure",
        "check_vip_overdue",
        "draft_capture_triage",
        "draft_screenshot_triage",
        "draft_vip_reply",
        "draft_evening_review",
        "record_streak",
        "audit_dormant",
        "degrade_low_battery",
        "batch_sync",
        "summarize_day",
        "collect_measurement",
    )

    /** A2(1 タップ承認)でのみ許可する行動。 */
    val APPROVAL_ACTIONS: Set<String> = setOf(
        "propose_external_create",
        "propose_phase_change",
        "propose_break",
        "propose_threshold_adjust",
        "propose_dormant_cleanup",
    )

    /** 明示的な A3 禁止行動(宣言レベルに関わらず強制拒否)。 */
    val FORBIDDEN_A3_ACTIONS: Set<String> = setOf(
        "send_message",
        "send_email",
        "delete_data",
        "uninstall_app",
        "purchase",
        "payment",
        "contract",
        "shell_exec",
        "ui_automate",
    )

    val ALL_ALLOWED: Set<String> = SAFE_ACTIONS + APPROVAL_ACTIONS

    fun minimumRequiredLevel(action: String): AutonomyLevel = when (action) {
        in SAFE_ACTIONS -> AutonomyLevel.A0
        in APPROVAL_ACTIONS -> AutonomyLevel.A2
        else -> AutonomyLevel.A3
    }
}

/** パック全体の上限予算(ENG-18 / ENG-19 / ENG-24)。端末が絶対上限を強制する。 */
@Serializable
data class PlaybookBudget(
    @SerialName("max_interventions_per_day") val maxInterventionsPerDay: Int = 5,
    @SerialName("max_a2_approvals_per_day") val maxA2ApprovalsPerDay: Int = 3,
    @SerialName("max_sync_batches_per_day") val maxSyncBatchesPerDay: Int = 4,
    @SerialName("battery_target_pct_per_day") val batteryTargetPctPerDay: Double = 1.0,
    @SerialName("polling_allowed") val pollingAllowed: Boolean = false,
    @SerialName("reprompt_cooldown_minutes") val repromptCooldownMinutes: Int = 30,
)

/** ルーチン内の 1 ステップ。 */
@Serializable
data class PlaybookStep(
    val id: String,
    val action: String,
    val level: AutonomyLevel = AutonomyLevel.A0,
    val params: Map<String, String> = emptyMap(),
    @SerialName("max_retries") val maxRetries: Int = 1,
    @SerialName("fallback_action") val fallbackAction: String? = null,
)

/** ルーチン定義(トリガー × 条件 × 行動列 × 上限 × 失敗時の代替 × 報告)。 */
@Serializable
data class PlaybookRoutine(
    val id: String,
    val name: String,
    val trigger: String,
    val conditions: Map<String, String> = emptyMap(),
    @SerialName("max_level") val maxLevel: AutonomyLevel = AutonomyLevel.A1,
    val steps: List<PlaybookStep>,
    @SerialName("fallback_action") val fallbackAction: String? = null,
    @SerialName("cooldown_minutes") val cooldownMinutes: Int = 60,
    val priority: Int = 50,
    @SerialName("benefit_score") val benefitScore: Int = 60,
    @SerialName("interrupt_cost") val interruptCost: Int = 30,
    @SerialName("report_template") val reportTemplate: String = "",
)

/** 行動パック正本(schema `mini_saki_playbook_v1`)。 */
@Serializable
data class Playbook(
    val schema: String = PlaybookValidator.SCHEMA_V1,
    val version: Int = 1,
    val note: String = "",
    val budget: PlaybookBudget = PlaybookBudget(),
    val routines: List<PlaybookRoutine>,
)

@Serializable
data class PlaybookManifest(
    val schema: String = PlaybookValidator.SCHEMA_V1,
    val version: Int = 1,
    @SerialName("playbook_sha256") val playbookSha256: String,
)

sealed interface PlaybookCheckResult {
    data class Ok(val playbook: Playbook, val manifest: PlaybookManifest?) : PlaybookCheckResult
    data class Rejected(val version: Int?, val code: String, val detail: String = "") : PlaybookCheckResult
}

/**
 * 行動パック厳格バリデータ(ENG-18)。
 * - 未知フィールド拒否
 * - 未知行動・A3 行動の完全ブロック
 * - 予算上限(1 日介入 5 回・A2 承認 3 回・送信バッチ 4 回・ポーリング禁止)の強制
 * - SHA-256 マニフェスト照合
 */
object PlaybookValidator {
    const val SCHEMA_V1 = "mini_saki_playbook_v1"
    const val MAX_BYTES = 256 * 1024
    const val MAX_ROUTINES = 20
    const val MAX_STEPS_PER_ROUTINE = 12
    const val MAX_TOTAL_STEPS = 80
    const val HARD_MAX_INTERVENTIONS = 5
    const val HARD_MAX_A2_APPROVALS = 3
    const val HARD_MAX_SYNC_BATCHES = 6
    const val HARD_MAX_BATTERY_PCT = 1.0

    val ALLOWED_TRIGGERS: Set<String> = setOf(
        "wake_up",
        "departure",
        "daytime_triage",
        "homecoming",
        "sleep",
        "weekly",
        "low_battery",
        "manual",
    )

    private val strict = Json { ignoreUnknownKeys = false }
    private val idPattern = Regex("^[a-z0-9][a-z0-9._-]{0,63}$")
    private val sha256Pattern = Regex("^[0-9a-f]{64}$")
    private val urlPattern = Regex("https?:|www\\.", RegexOption.IGNORE_CASE)

    fun validate(playbookJson: String, manifestJson: String? = null): PlaybookCheckResult {
        val bytes = playbookJson.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_BYTES) return PlaybookCheckResult.Rejected(null, "TOO_LARGE")

        val pb = runCatching { strict.decodeFromString(Playbook.serializer(), playbookJson) }.getOrNull()
            ?: return PlaybookCheckResult.Rejected(null, "INVALID_JSON")

        if (pb.schema != SCHEMA_V1) return PlaybookCheckResult.Rejected(pb.version, "UNKNOWN_SCHEMA")
        if (pb.version < 1) return PlaybookCheckResult.Rejected(pb.version, "INVALID_VERSION")
        if (pb.note.length > 500) return PlaybookCheckResult.Rejected(pb.version, "NOTE_TOO_LONG")

        // 予算上限をコードで強制(ENG-18 / ENG-19 / ENG-24)
        val b = pb.budget
        if (b.pollingAllowed) return PlaybookCheckResult.Rejected(pb.version, "POLLING_FORBIDDEN")
        if (b.maxInterventionsPerDay !in 1..HARD_MAX_INTERVENTIONS) {
            return PlaybookCheckResult.Rejected(pb.version, "BUDGET_EXCEEDED", "interventions=${b.maxInterventionsPerDay}")
        }
        if (b.maxA2ApprovalsPerDay !in 0..HARD_MAX_A2_APPROVALS) {
            return PlaybookCheckResult.Rejected(pb.version, "BUDGET_EXCEEDED", "a2=${b.maxA2ApprovalsPerDay}")
        }
        if (b.maxSyncBatchesPerDay !in 1..HARD_MAX_SYNC_BATCHES) {
            return PlaybookCheckResult.Rejected(pb.version, "BUDGET_EXCEEDED", "sync=${b.maxSyncBatchesPerDay}")
        }
        if (b.batteryTargetPctPerDay <= 0.0 || b.batteryTargetPctPerDay > HARD_MAX_BATTERY_PCT) {
            return PlaybookCheckResult.Rejected(pb.version, "BUDGET_EXCEEDED", "battery=${b.batteryTargetPctPerDay}")
        }
        if (b.repromptCooldownMinutes !in 5..24 * 60) {
            return PlaybookCheckResult.Rejected(pb.version, "INVALID_COOLDOWN")
        }

        if (pb.routines.isEmpty() || pb.routines.size > MAX_ROUTINES) {
            return PlaybookCheckResult.Rejected(pb.version, "INVALID_ROUTINE_COUNT")
        }

        val routineIds = HashSet<String>()
        var totalSteps = 0
        for (r in pb.routines) {
            if (!idPattern.matches(r.id) || !routineIds.add(r.id)) {
                return PlaybookCheckResult.Rejected(pb.version, "INVALID_ROUTINE_ID", r.id)
            }
            if (r.name.isBlank() || r.name.length > 80) {
                return PlaybookCheckResult.Rejected(pb.version, "INVALID_ROUTINE_NAME", r.id)
            }
            if (r.trigger !in ALLOWED_TRIGGERS) {
                return PlaybookCheckResult.Rejected(pb.version, "UNKNOWN_TRIGGER", r.trigger)
            }
            if (r.maxLevel == AutonomyLevel.A3) {
                return PlaybookCheckResult.Rejected(pb.version, "A3_FORBIDDEN", r.id)
            }
            if (r.steps.isEmpty() || r.steps.size > MAX_STEPS_PER_ROUTINE) {
                return PlaybookCheckResult.Rejected(pb.version, "INVALID_STEP_COUNT", r.id)
            }
            if (r.cooldownMinutes !in 0..7 * 24 * 60 || r.priority !in 0..1000) {
                return PlaybookCheckResult.Rejected(pb.version, "INVALID_ROUTINE_LIMITS", r.id)
            }
            if (r.reportTemplate.length > 140 || urlPattern.containsMatchIn(r.reportTemplate)) {
                return PlaybookCheckResult.Rejected(pb.version, "INVALID_REPORT", r.id)
            }
            r.fallbackAction?.let { fb ->
                if (fb in AllowedActions.FORBIDDEN_A3_ACTIONS) return PlaybookCheckResult.Rejected(pb.version, "A3_FORBIDDEN", fb)
                if (fb !in AllowedActions.SAFE_ACTIONS) return PlaybookCheckResult.Rejected(pb.version, "UNKNOWN_ACTION", fb)
            }

            val stepIds = HashSet<String>()
            for (s in r.steps) {
                totalSteps++
                if (totalSteps > MAX_TOTAL_STEPS) return PlaybookCheckResult.Rejected(pb.version, "TOO_MANY_STEPS")
                if (!idPattern.matches(s.id) || !stepIds.add(s.id)) {
                    return PlaybookCheckResult.Rejected(pb.version, "INVALID_STEP_ID", s.id)
                }
                if (s.level == AutonomyLevel.A3 || s.action in AllowedActions.FORBIDDEN_A3_ACTIONS) {
                    return PlaybookCheckResult.Rejected(pb.version, "A3_FORBIDDEN", s.action)
                }
                if (s.action !in AllowedActions.ALL_ALLOWED) {
                    return PlaybookCheckResult.Rejected(pb.version, "UNKNOWN_ACTION", s.action)
                }
                val minLevel = AllowedActions.minimumRequiredLevel(s.action)
                if (s.level.rank < minLevel.rank) {
                    return PlaybookCheckResult.Rejected(pb.version, "LEVEL_TOO_LOW", "${s.action} requires ${minLevel.name}")
                }
                if (s.level.rank > r.maxLevel.rank) {
                    return PlaybookCheckResult.Rejected(pb.version, "STEP_EXCEEDS_MAX_LEVEL", s.id)
                }
                if (s.maxRetries !in 0..3) return PlaybookCheckResult.Rejected(pb.version, "INVALID_RETRIES", s.id)
                if (s.params.size > 10 || s.params.any { (k, v) -> k.length > 40 || v.length > 160 || urlPattern.containsMatchIn(v) }) {
                    return PlaybookCheckResult.Rejected(pb.version, "INVALID_PARAMS", s.id)
                }
                s.fallbackAction?.let { fb ->
                    if (fb in AllowedActions.FORBIDDEN_A3_ACTIONS) return PlaybookCheckResult.Rejected(pb.version, "A3_FORBIDDEN", fb)
                    if (fb !in AllowedActions.SAFE_ACTIONS) return PlaybookCheckResult.Rejected(pb.version, "UNKNOWN_ACTION", fb)
                }
            }
        }

        var manifest: PlaybookManifest? = null
        if (manifestJson != null) {
            manifest = runCatching { strict.decodeFromString(PlaybookManifest.serializer(), manifestJson) }.getOrNull()
                ?: return PlaybookCheckResult.Rejected(pb.version, "INVALID_MANIFEST")
            if (manifest.schema != SCHEMA_V1 || manifest.version != pb.version) {
                return PlaybookCheckResult.Rejected(pb.version, "MANIFEST_MISMATCH")
            }
            if (!sha256Pattern.matches(manifest.playbookSha256)) {
                return PlaybookCheckResult.Rejected(pb.version, "INVALID_HASH")
            }
            if (DialoguePackValidator.sha256Hex(bytes) != manifest.playbookSha256) {
                return PlaybookCheckResult.Rejected(pb.version, "HASH_MISMATCH")
            }
        }

        return PlaybookCheckResult.Ok(pb, manifest)
    }
}

/** 行動パックの日本語差分(差分承認画面用。ENG-18)。 */
data class PlaybookChange(
    val kind: String,
    val title: String,
    val detail: String,
) {
    companion object {
        fun between(old: Playbook, next: Playbook): List<PlaybookChange> {
            val changes = mutableListOf<PlaybookChange>()
            if (old.budget != next.budget) {
                changes += PlaybookChange(
                    kind = "変更",
                    title = "予算上限",
                    detail = "介入 ${old.budget.maxInterventionsPerDay}→${next.budget.maxInterventionsPerDay}回/日・A2承認 ${old.budget.maxA2ApprovalsPerDay}→${next.budget.maxA2ApprovalsPerDay}回/日・同期 ${old.budget.maxSyncBatchesPerDay}→${next.budget.maxSyncBatchesPerDay}回/日",
                )
            }
            val prevMap = old.routines.associateBy { it.id }
            val nextMap = next.routines.associateBy { it.id }
            for (r in next.routines) {
                val p = prevMap[r.id]
                when {
                    p == null -> changes += PlaybookChange("追加", r.name, "${r.maxLevel.label} / ${r.steps.size} ステップ (${r.trigger})")
                    p != r -> changes += PlaybookChange("変更", r.name, "${p.maxLevel.name}(${p.steps.size}歩) → ${r.maxLevel.name}(${r.steps.size}歩)")
                }
            }
            for (r in old.routines) {
                if (r.id !in nextMap) changes += PlaybookChange("削除", r.name, r.trigger)
            }
            return changes
        }
    }
}

/**
 * 内蔵行動パック v1(ENG-18 コメント準拠: 7 ルーチン・25 ステップ)。
 * 検証失敗時や未同期時の安全なフォールバック正本。
 */
object BuiltInPlaybook {
    val playbook: Playbook by lazy {
        Playbook(
            schema = PlaybookValidator.SCHEMA_V1,
            version = 1,
            note = "内蔵行動パック v1（朝/出発/日中仕分け/帰宅/就寝/週次/低電池縮退）",
            budget = PlaybookBudget(
                maxInterventionsPerDay = 5,
                maxA2ApprovalsPerDay = 3,
                maxSyncBatchesPerDay = 4,
                batteryTargetPctPerDay = 1.0,
                pollingAllowed = false,
                repromptCooldownMinutes = 30,
            ),
            routines = listOf(
                PlaybookRoutine(
                    id = "morning_routine",
                    name = "朝の立ち上げ",
                    trigger = "wake_up",
                    maxLevel = AutonomyLevel.A1,
                    cooldownMinutes = 360,
                    priority = 90,
                    benefitScore = 80,
                    interruptCost = 20,
                    reportTemplate = "朝の準備を整えたわよ！",
                    steps = listOf(
                        PlaybookStep("m1", "set_phase", AutonomyLevel.A1, mapOf("phase" to "normal")),
                        PlaybookStep("m2", "record_streak", AutonomyLevel.A0, mapOf("kind" to "early_wake")),
                        PlaybookStep("m3", "check_battery", AutonomyLevel.A0),
                        PlaybookStep("m4", "pick_dialogue", AutonomyLevel.A1, mapOf("slot" to "wake_up")),
                    ),
                ),
                PlaybookRoutine(
                    id = "departure_routine",
                    name = "出発の支度",
                    trigger = "departure",
                    maxLevel = AutonomyLevel.A1,
                    cooldownMinutes = 60,
                    priority = 95,
                    benefitScore = 85,
                    interruptCost = 25,
                    reportTemplate = "出発前の確認を済ませたわ。",
                    steps = listOf(
                        PlaybookStep("d1", "set_phase", AutonomyLevel.A1, mapOf("phase" to "commute")),
                        PlaybookStep("d2", "check_battery", AutonomyLevel.A1, mapOf("mode" to "departure")),
                        PlaybookStep("d3", "check_departure", AutonomyLevel.A1),
                        PlaybookStep("d4", "pick_dialogue", AutonomyLevel.A1, mapOf("slot" to "depart")),
                    ),
                ),
                PlaybookRoutine(
                    id = "daytime_triage",
                    name = "日中の仕分けと準備",
                    trigger = "daytime_triage",
                    maxLevel = AutonomyLevel.A2,
                    cooldownMinutes = 90,
                    priority = 60,
                    benefitScore = 65,
                    interruptCost = 35,
                    reportTemplate = "メモと返信の下書きを整理しておいたわ。",
                    steps = listOf(
                        PlaybookStep("t1", "draft_capture_triage", AutonomyLevel.A0),
                        PlaybookStep("t2", "draft_screenshot_triage", AutonomyLevel.A0),
                        PlaybookStep("t3", "check_vip_overdue", AutonomyLevel.A0),
                        PlaybookStep("t4", "draft_vip_reply", AutonomyLevel.A0),
                        PlaybookStep("t5", "propose_external_create", AutonomyLevel.A2),
                    ),
                ),
                PlaybookRoutine(
                    id = "homecoming_routine",
                    name = "帰宅の切り替え",
                    trigger = "homecoming",
                    maxLevel = AutonomyLevel.A1,
                    cooldownMinutes = 60,
                    priority = 75,
                    benefitScore = 70,
                    interruptCost = 20,
                    reportTemplate = "おかえり！ 自宅モードに切り替えたわ。",
                    steps = listOf(
                        PlaybookStep("h1", "set_phase", AutonomyLevel.A1, mapOf("phase" to "wind_down")),
                        PlaybookStep("h2", "check_battery", AutonomyLevel.A0),
                        PlaybookStep("h3", "pick_dialogue", AutonomyLevel.A1, mapOf("slot" to "homecoming")),
                    ),
                ),
                PlaybookRoutine(
                    id = "sleep_routine",
                    name = "就寝前の棚卸し",
                    trigger = "sleep",
                    maxLevel = AutonomyLevel.A2,
                    cooldownMinutes = 240,
                    priority = 85,
                    benefitScore = 75,
                    interruptCost = 25,
                    reportTemplate = "今日の棚卸しを下書きしておいたわ。おやすみ。",
                    steps = listOf(
                        PlaybookStep("s1", "set_phase", AutonomyLevel.A1, mapOf("phase" to "sleep")),
                        PlaybookStep("s2", "draft_evening_review", AutonomyLevel.A0),
                        PlaybookStep("s3", "record_streak", AutonomyLevel.A0, mapOf("kind" to "early_sleep")),
                        PlaybookStep("s4", "batch_sync", AutonomyLevel.A0, mapOf("require_charging" to "true")),
                    ),
                ),
                PlaybookRoutine(
                    id = "weekly_review",
                    name = "週次の見直し",
                    trigger = "weekly",
                    maxLevel = AutonomyLevel.A2,
                    cooldownMinutes = 24 * 60,
                    priority = 40,
                    benefitScore = 60,
                    interruptCost = 30,
                    reportTemplate = "今週の振り返りと休眠アプリ候補をまとめたわ。",
                    steps = listOf(
                        PlaybookStep("w1", "audit_dormant", AutonomyLevel.A0),
                        PlaybookStep("w2", "collect_measurement", AutonomyLevel.A0),
                        PlaybookStep("w3", "propose_threshold_adjust", AutonomyLevel.A2),
                    ),
                ),
                PlaybookRoutine(
                    id = "low_battery_degrade",
                    name = "低電池の縮退運転",
                    trigger = "low_battery",
                    maxLevel = AutonomyLevel.A1,
                    cooldownMinutes = 30,
                    priority = 100,
                    benefitScore = 95,
                    interruptCost = 10,
                    reportTemplate = "電池が少ないから省エネ運転に切り替えたわ。",
                    steps = listOf(
                        PlaybookStep("b1", "degrade_low_battery", AutonomyLevel.A1),
                        PlaybookStep("b2", "pick_dialogue", AutonomyLevel.A1, mapOf("slot" to "gentle_scold")),
                    ),
                ),
            ),
        )
    }
}
