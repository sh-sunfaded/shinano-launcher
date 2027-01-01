package dev.shinano.launcher.minisaki.autonomy

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** ルーチン単位の履歴種別(ENG-21)。 */
@Serializable
enum class OutcomeKind { SUCCESS, RECOVERED, FAILED, APPROVED, REJECTED, DEFERRED, WRONG }

@Serializable
data class RoutineOutcomeStats(
    @SerialName("routine_id") val routineId: String,
    val success: Int = 0,
    val recovered: Int = 0,
    val failed: Int = 0,
    val approved: Int = 0,
    val rejected: Int = 0,
    val deferred: Int = 0,
    val wrong: Int = 0,
) {
    val totalRuns: Int get() = success + recovered + failed
    val totalDecisions: Int get() = approved + rejected
    val approvalRate: Double get() = if (totalDecisions == 0) 1.0 else approved.toDouble() / totalDecisions
    val wrongRate: Double get() = if (totalRuns == 0) 0.0 else wrong.toDouble() / totalRuns
    val failureRecoveryRate: Double get() = if (recovered + failed == 0) 1.0 else recovered.toDouble() / (recovered + failed)
}

/**
 * ルーチン別の信頼段階(ENG-18 第9節 / ENG-21)。
 * - A0/A1 から開始し、成功回数と承認率で昇格、wrong/却下で即降格する。
 * - 端末側で A3 には絶対に昇格させない。
 */
object TrustEngine {
    const val PROMOTE_MIN_SUCCESS = 5
    const val PROMOTE_MIN_APPROVAL_RATE = 0.80
    const val PROMOTE_MAX_WRONG_RATE = 0.10
    const val DEMOTE_WRONG_RATE = 0.25
    const val DEMOTE_MIN_REJECTIONS = 2

    fun evaluateLevel(
        current: AutonomyLevel,
        playbookMax: AutonomyLevel,
        stats: RoutineOutcomeStats?,
    ): AutonomyLevel {
        val cappedMax = if (playbookMax == AutonomyLevel.A3) AutonomyLevel.A2 else playbookMax
        val base = if (current.rank > cappedMax.rank) cappedMax else current
        if (stats == null) return base

        // 降格判定(優先): wrong 率 25% 以上、または却下 2 回以上かつ承認率 50% 未満
        val shouldDemote = (stats.totalRuns >= 2 && stats.wrongRate >= DEMOTE_WRONG_RATE) ||
            (stats.rejected >= DEMOTE_MIN_REJECTIONS && stats.approvalRate < 0.50)
        if (shouldDemote) {
            return when (base) {
                AutonomyLevel.A2 -> AutonomyLevel.A1
                AutonomyLevel.A1 -> AutonomyLevel.A0
                else -> AutonomyLevel.A0
            }
        }

        // 昇格判定: 成功 5 回以上・承認率 80% 以上・wrong 率 10% 以下(上限は playbookMax / A2)
        val shouldPromote = (stats.success + stats.recovered) >= PROMOTE_MIN_SUCCESS &&
            stats.approvalRate >= PROMOTE_MIN_APPROVAL_RATE &&
            stats.wrongRate <= PROMOTE_MAX_WRONG_RATE
        if (shouldPromote && base.rank < cappedMax.rank) {
            return when (base) {
                AutonomyLevel.A0 -> AutonomyLevel.A1
                AutonomyLevel.A1 -> if (cappedMax.rank >= AutonomyLevel.A2.rank) AutonomyLevel.A2 else AutonomyLevel.A1
                else -> cappedMax
            }
        }
        return base
    }
}

/** 単純ヒューリスティックによる次版パック向け閾値調整ヒント(ENG-21: ミニ自身は変更しない)。 */
@Serializable
data class ThresholdHint(
    @SerialName("routine_id") val routineId: String,
    val suggestion: String,
    val detail: String,
)

object ThresholdAdvisor {
    fun suggest(statsByRoutine: Map<String, RoutineOutcomeStats>): List<ThresholdHint> =
        statsByRoutine.values.mapNotNull { s ->
            when {
                s.totalRuns >= 3 && s.wrongRate >= 0.20 -> ThresholdHint(
                    s.routineId,
                    "DEMOTE_AND_WIDEN_COOLDOWN",
                    "wrong率が${(s.wrongRate * 100).toInt()}%のためクールダウン延長・信頼降格を推奨",
                )
                s.totalDecisions >= 3 && s.approvalRate < 0.50 -> ThresholdHint(
                    s.routineId,
                    "REDUCE_INTERVENTION",
                    "A2承認率が${(s.approvalRate * 100).toInt()}%のため介入頻度削減を推奨",
                )
                s.deferred >= 3 -> ThresholdHint(
                    s.routineId,
                    "SHIFT_TIMING",
                    "「あとで」が${s.deferred}回のため提示タイミング見直しを推奨",
                )
                else -> null
            }
        }
}

/** 却下の記憶(ENG-21: 却下された提案バージョンやカテゴリを二度と出し直さない)。 */
@Serializable
data class RejectionMemory(
    val rejectedPlaybookVersions: Set<Int> = emptySet(),
    val rejectedPlaybookHashes: Set<String> = emptySet(),
    val rejectedProposalKeys: Set<String> = emptySet(),
    val disabledMeasurementCategories: Set<String> = emptySet(),
) {
    fun isPlaybookRejected(version: Int, hash: String?): Boolean =
        version in rejectedPlaybookVersions || (hash != null && hash in rejectedPlaybookHashes)

    fun isProposalRejected(key: String): Boolean = key in rejectedProposalKeys

    fun rememberRejectedPlaybook(version: Int, hash: String?): RejectionMemory = copy(
        rejectedPlaybookVersions = (rejectedPlaybookVersions + version).toList().takeLast(50).toSet(),
        rejectedPlaybookHashes = if (hash != null) (rejectedPlaybookHashes + hash).toList().takeLast(50).toSet() else rejectedPlaybookHashes,
    )

    fun rememberRejectedProposal(key: String): RejectionMemory = copy(
        rejectedProposalKeys = (rejectedProposalKeys + key).toList().takeLast(100).toSet(),
    )

    fun disableMeasurementCategory(category: String): RejectionMemory = copy(
        disabledMeasurementCategories = disabledMeasurementCategories + category,
    )
}

/** 評価指標 6 項目(ENG-21)。 */
@Serializable
data class AutonomyKpi(
    @SerialName("interventions_per_day") val interventionsPerDay: Double,
    @SerialName("a2_approval_rate") val a2ApprovalRate: Double,
    @SerialName("wrong_rate") val wrongRate: Double,
    @SerialName("quiet_completion_rate") val quietCompletionRate: Double,
    @SerialName("failure_recovery_rate") val failureRecoveryRate: Double,
    @SerialName("battery_delta_pct_per_day") val batteryDeltaPctPerDay: Double,
)

/**
 * 行動ログ再生(Golden Replay・ENG-18 第9節 / ENG-21)。
 * 候補パックを過去ログのトリガー列に対して模擬実行し、介入予算超過や回帰がないかを検証する。
 */
data class ReplayTrigger(
    val trigger: String,
    val epochDay: Long,
    val timestampMs: Long,
    val isQuiet: Boolean = false,
)

data class GoldenReplayResult(
    val passed: Boolean,
    val totalTriggers: Int,
    val executedRoutines: Int,
    val suppressedByBudget: Int,
    val maxInterventionsInAnyDay: Int,
    val issues: List<String>,
)

object GoldenReplay {
    fun simulate(playbook: Playbook, triggers: List<ReplayTrigger>): GoldenReplayResult {
        var budgetState = DailyBudgetState()
        val perDayCount = HashMap<Long, Int>()
        var executed = 0
        var suppressed = 0
        val issues = mutableListOf<String>()

        for (ev in triggers.sortedBy { it.timestampMs }) {
            val matching = playbook.routines.filter { it.trigger == ev.trigger }.sortedByDescending { it.priority }
            for (r in matching) {
                val isA2 = r.steps.any { it.level == AutonomyLevel.A2 }
                val (nextBudget, decision) = InterventionBudget.evaluate(
                    state = budgetState,
                    budget = playbook.budget,
                    todayEpochDay = ev.epochDay,
                    nowMs = ev.timestampMs,
                    isEmergency = ev.trigger == "low_battery",
                    isA2Approval = isA2,
                    isQuietHours = ev.isQuiet,
                    benefitScore = r.benefitScore,
                    interruptCost = r.interruptCost,
                    repromptKey = r.id,
                )
                budgetState = nextBudget
                when (decision) {
                    BudgetDecision.Allow -> {
                        executed++
                        if (ev.trigger != "low_battery") {
                            perDayCount[ev.epochDay] = (perDayCount[ev.epochDay] ?: 0) + 1
                        }
                    }
                    is BudgetDecision.Suppress -> suppressed++
                }
            }
        }

        val maxDay = perDayCount.values.maxOrNull() ?: 0
        if (maxDay > PlaybookValidator.HARD_MAX_INTERVENTIONS + PlaybookValidator.HARD_MAX_A2_APPROVALS) {
            issues += "1日の実行数がハード上限を超過($maxDay)"
        }
        return GoldenReplayResult(
            passed = issues.isEmpty(),
            totalTriggers = triggers.size,
            executedRoutines = executed,
            suppressedByBudget = suppressed,
            maxInterventionsInAnyDay = maxDay,
            issues = issues,
        )
    }
}
