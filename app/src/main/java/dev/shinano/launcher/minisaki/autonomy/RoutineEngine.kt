package dev.shinano.launcher.minisaki.autonomy

import kotlinx.serialization.Serializable

/**
 * 介入予算(ENG-18 第9節 / ENG-19)。
 * - 表に出る介入: 1 日最大 5 回(緊急を除く)
 * - A2 承認: 1 日最大 3 回まで束ねる
 * - 期待利益 − 割り込みコスト >= 0、再提示クールダウン、静かな時間を強制
 */
@Serializable
data class DailyBudgetState(
    val epochDay: Long = 0L,
    val interventionsUsed: Int = 0,
    val a2ApprovalsUsed: Int = 0,
    val lastInterventionMs: Long = 0L,
    val lastRepromptByKey: Map<String, Long> = emptyMap(),
)

sealed interface BudgetDecision {
    data object Allow : BudgetDecision
    data class Suppress(val reason: String) : BudgetDecision
}

object InterventionBudget {
    fun evaluate(
        state: DailyBudgetState,
        budget: PlaybookBudget,
        todayEpochDay: Long,
        nowMs: Long,
        isEmergency: Boolean,
        isA2Approval: Boolean,
        isQuietHours: Boolean,
        benefitScore: Int,
        interruptCost: Int,
        repromptKey: String? = null,
    ): Pair<DailyBudgetState, BudgetDecision> {
        val current = if (state.epochDay == todayEpochDay) state else DailyBudgetState(epochDay = todayEpochDay)
        if (isEmergency) return current to BudgetDecision.Allow
        if (isQuietHours) return current to BudgetDecision.Suppress("静かな時間のため待機")
        if (benefitScore - interruptCost < 0) return current to BudgetDecision.Suppress("割り込みコストが利益を上回るため抑制")
        if (repromptKey != null) {
            val prev = current.lastRepromptByKey[repromptKey] ?: 0L
            if (prev > 0L && nowMs - prev < budget.repromptCooldownMinutes * 60_000L) {
                return current to BudgetDecision.Suppress("再提示クールダウン中")
            }
        }
        if (isA2Approval && current.a2ApprovalsUsed >= budget.maxA2ApprovalsPerDay) {
            return current to BudgetDecision.Suppress("本日のA2承認上限(${budget.maxA2ApprovalsPerDay}回)到達")
        }
        if (!isA2Approval && current.interventionsUsed >= budget.maxInterventionsPerDay) {
            return current to BudgetDecision.Suppress("本日の介入予算(${budget.maxInterventionsPerDay}回)到達")
        }
        val next = current.copy(
            interventionsUsed = if (isA2Approval) current.interventionsUsed else current.interventionsUsed + 1,
            a2ApprovalsUsed = if (isA2Approval) current.a2ApprovalsUsed + 1 else current.a2ApprovalsUsed,
            lastInterventionMs = nowMs,
            lastRepromptByKey = if (repromptKey != null) current.lastRepromptByKey + (repromptKey to nowMs) else current.lastRepromptByKey,
        )
        return next to BudgetDecision.Allow
    }
}

/** 永続化するルーチン実行状態(ENG-19: ステップ状態の永続化と再開・冪等キー・provenance)。 */
@Serializable
enum class RoutineRunStatus { QUEUED, RUNNING, COMPLETED, RECOVERED, FAILED, ROLLED_BACK, WAITING_A2 }

@Serializable
data class RoutineRunState(
    val runId: String,
    val idempotencyKey: String,
    val routineId: String,
    val routineName: String,
    val playbookVersion: Int,
    val trigger: String,
    val currentStepIndex: Int = 0,
    val status: RoutineRunStatus = RoutineRunStatus.QUEUED,
    val retriesOnStep: Int = 0,
    val reason: String = "",
    val summaryLine: String = "",
    val startedAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

/** 行動ログ 1 件(「なんでそうしたの？」への理由 1 行＋provenance。ENG-19)。 */
@Serializable
data class ActionLogEntry(
    val id: Long = 0L,
    val routineId: String,
    val stepId: String,
    val action: String,
    val level: AutonomyLevel,
    val outcome: String,
    val provenance: String,
    val reasonLine: String,
    val createdAtMs: Long,
)

/** ステップ 1 つの実行結果。 */
sealed interface StepOutcome {
    data class Ok(val detail: String = "") : StepOutcome
    data class WaitingApproval(val reason: String) : StepOutcome
    data class Failed(val error: String) : StepOutcome
}

/**
 * ルーチン実行エンジン(純粋オーケストレーション・ENG-19)。
 * - 冪等キーで重複実行を防止
 * - 落ちたステップ(`currentStepIndex`)から再開可能
 * - 失敗時は「再試行 → ステップ/ルーチン代替行動 → 切り戻し」の順で回復
 * - 行動ログと 1 行理由("なんでそうしたの？")を生成
 */
object RoutineExecutor {
    fun idempotencyKey(routineId: String, epochDay: Long, bucket: String): String = "$routineId:$epochDay:$bucket"

    /**
     * [runState] の `currentStepIndex` から順にステップを実行する。
     * @param effectiveMaxLevel M8 信頼段階により制限された当該ルーチンの実行上限
     * @param onStepPersist ステップ進行ごとの永続化コールバック(クラッシュ後の再開用)
     * @param executeAction 許可済みアクションの実行ハンドラ
     * @param rollbackAction 切り戻しハンドラ
     */
    fun execute(
        routine: PlaybookRoutine,
        initial: RoutineRunState,
        effectiveMaxLevel: AutonomyLevel,
        nowMs: () -> Long,
        onStepPersist: (RoutineRunState) -> Unit,
        onLog: (ActionLogEntry) -> Unit,
        executeAction: (action: String, params: Map<String, String>, level: AutonomyLevel) -> StepOutcome,
        rollbackAction: (routineId: String) -> Unit = {},
    ): RoutineRunState {
        var state = initial.copy(status = RoutineRunStatus.RUNNING, updatedAtMs = nowMs())
        onStepPersist(state)
        var recoveredAny = false
        val provenance = "playbook:v${initial.playbookVersion}/${routine.id}@${routine.trigger}"

        while (state.currentStepIndex < routine.steps.size) {
            val step = routine.steps[state.currentStepIndex]
            // 端末側の最終強制ゲート: A3 や未知行動は実行時にも拒否
            if (step.level == AutonomyLevel.A3 || step.action !in AllowedActions.ALL_ALLOWED) {
                rollbackAction(routine.id)
                val failed = state.copy(
                    status = RoutineRunStatus.ROLLED_BACK,
                    reason = "許可されていない行動(${step.action})のため中止して戻したわ",
                    summaryLine = "${routine.name}を安全のため中止したわ",
                    updatedAtMs = nowMs(),
                )
                onStepPersist(failed)
                onLog(ActionLogEntry(routineId = routine.id, stepId = step.id, action = step.action, level = step.level, outcome = "BLOCKED", provenance = provenance, reasonLine = failed.reason, createdAtMs = nowMs()))
                return failed
            }

            // 信頼レベルにより A2 承認が必要になった場合は一時停止して束ね承認待ちへ
            if (step.level == AutonomyLevel.A2 || step.level.rank > effectiveMaxLevel.rank) {
                val res = executeAction(step.action, step.params, AutonomyLevel.A2)
                if (res is StepOutcome.WaitingApproval) {
                    val waiting = state.copy(
                        status = RoutineRunStatus.WAITING_A2,
                        reason = res.reason,
                        summaryLine = "${routine.name}: 確認待ちがあるわ",
                        updatedAtMs = nowMs(),
                    )
                    onStepPersist(waiting)
                    onLog(ActionLogEntry(routineId = routine.id, stepId = step.id, action = step.action, level = AutonomyLevel.A2, outcome = "WAITING_A2", provenance = provenance, reasonLine = res.reason, createdAtMs = nowMs()))
                    return waiting
                }
            }

            var attempt = state.retriesOnStep
            var stepSucceeded = false
            var lastError = ""
            while (attempt <= step.maxRetries) {
                when (val outcome = executeAction(step.action, step.params, step.level)) {
                    is StepOutcome.Ok -> {
                        stepSucceeded = true
                        onLog(
                            ActionLogEntry(
                                routineId = routine.id,
                                stepId = step.id,
                                action = step.action,
                                level = step.level,
                                outcome = if (attempt > 0) "RETRIED_OK" else "OK",
                                provenance = provenance,
                                reasonLine = outcome.detail.ifBlank { "${routine.name}のトリガー(${routine.trigger})で実行" },
                                createdAtMs = nowMs(),
                            ),
                        )
                        if (attempt > 0) recoveredAny = true
                        break
                    }
                    is StepOutcome.WaitingApproval -> {
                        val waiting = state.copy(
                            status = RoutineRunStatus.WAITING_A2,
                            reason = outcome.reason,
                            summaryLine = "${routine.name}: 確認待ちがあるわ",
                            updatedAtMs = nowMs(),
                        )
                        onStepPersist(waiting)
                        return waiting
                    }
                    is StepOutcome.Failed -> {
                        lastError = outcome.error
                        attempt++
                        state = state.copy(retriesOnStep = attempt, updatedAtMs = nowMs())
                        onStepPersist(state)
                    }
                }
            }

            if (!stepSucceeded) {
                // 代替行動を試行
                val fb = step.fallbackAction ?: routine.fallbackAction
                val fbOk = if (fb != null && fb in AllowedActions.SAFE_ACTIONS) {
                    executeAction(fb, emptyMap(), AutonomyLevel.A0) is StepOutcome.Ok
                } else {
                    false
                }
                if (fbOk) {
                    recoveredAny = true
                    onLog(
                        ActionLogEntry(
                            routineId = routine.id,
                            stepId = step.id,
                            action = fb!!,
                            level = AutonomyLevel.A0,
                            outcome = "FALLBACK_OK",
                            provenance = provenance,
                            reasonLine = "${step.action}失敗($lastError)のため代替行動($fb)で回復",
                            createdAtMs = nowMs(),
                        ),
                    )
                } else {
                    rollbackAction(routine.id)
                    val rolled = state.copy(
                        status = RoutineRunStatus.ROLLED_BACK,
                        reason = "${step.action}が失敗($lastError)したため元の状態に戻したわ",
                        summaryLine = "${routine.name}が途中で失敗して戻したわ",
                        updatedAtMs = nowMs(),
                    )
                    onStepPersist(rolled)
                    onLog(
                        ActionLogEntry(
                            routineId = routine.id,
                            stepId = step.id,
                            action = step.action,
                            level = step.level,
                            outcome = "ROLLED_BACK",
                            provenance = provenance,
                            reasonLine = rolled.reason,
                            createdAtMs = nowMs(),
                        ),
                    )
                    return rolled
                }
            }

            state = state.copy(
                currentStepIndex = state.currentStepIndex + 1,
                retriesOnStep = 0,
                updatedAtMs = nowMs(),
            )
            onStepPersist(state)
        }

        val finalStatus = if (recoveredAny) RoutineRunStatus.RECOVERED else RoutineRunStatus.COMPLETED
        val summary = routine.reportTemplate.ifBlank { "${routine.name}を済ませたわ" }
        val reason = "${routine.trigger}を検知し、行動パックv${initial.playbookVersion}の「${routine.name}」を実行したわ"
        val done = state.copy(
            status = finalStatus,
            summaryLine = summary,
            reason = reason,
            updatedAtMs = nowMs(),
        )
        onStepPersist(done)
        return done
    }
}
