package dev.shinano.launcher.minisaki

import dev.shinano.launcher.domain.Capture
import dev.shinano.launcher.minisaki.autonomy.AutonomyLevel
import dev.shinano.launcher.minisaki.autonomy.BatteryBudgetState
import dev.shinano.launcher.minisaki.autonomy.BatteryEfficiencyGuard
import dev.shinano.launcher.minisaki.autonomy.BudgetDecision
import dev.shinano.launcher.minisaki.autonomy.BuiltInPlaybook
import dev.shinano.launcher.minisaki.autonomy.CaptureTriagePlanner
import dev.shinano.launcher.minisaki.autonomy.D0Metrics
import dev.shinano.launcher.minisaki.autonomy.DailyBudgetState
import dev.shinano.launcher.minisaki.autonomy.EveningInventoryBuilder
import dev.shinano.launcher.minisaki.autonomy.GoldenReplay
import dev.shinano.launcher.minisaki.autonomy.InterventionBudget
import dev.shinano.launcher.minisaki.autonomy.MeasurementCategory
import dev.shinano.launcher.minisaki.autonomy.MeasurementCheckResult
import dev.shinano.launcher.minisaki.autonomy.MeasurementPayload
import dev.shinano.launcher.minisaki.autonomy.MeasurementPolicy
import dev.shinano.launcher.minisaki.autonomy.MeasurementValidator
import dev.shinano.launcher.minisaki.autonomy.NotifDedupCache
import dev.shinano.launcher.minisaki.autonomy.Playbook
import dev.shinano.launcher.minisaki.autonomy.PlaybookBudget
import dev.shinano.launcher.minisaki.autonomy.PlaybookChange
import dev.shinano.launcher.minisaki.autonomy.PlaybookCheckResult
import dev.shinano.launcher.minisaki.autonomy.PlaybookManifest
import dev.shinano.launcher.minisaki.autonomy.PlaybookRoutine
import dev.shinano.launcher.minisaki.autonomy.PlaybookStep
import dev.shinano.launcher.minisaki.autonomy.PlaybookValidator
import dev.shinano.launcher.minisaki.autonomy.PowerMode
import dev.shinano.launcher.minisaki.autonomy.RejectionMemory
import dev.shinano.launcher.minisaki.autonomy.ReplayTrigger
import dev.shinano.launcher.minisaki.autonomy.RoutineExecutor
import dev.shinano.launcher.minisaki.autonomy.RoutineOutcomeStats
import dev.shinano.launcher.minisaki.autonomy.RoutineRunState
import dev.shinano.launcher.minisaki.autonomy.RoutineRunStatus
import dev.shinano.launcher.minisaki.autonomy.StepOutcome
import dev.shinano.launcher.minisaki.autonomy.ThresholdAdvisor
import dev.shinano.launcher.minisaki.autonomy.TriageDisposition
import dev.shinano.launcher.minisaki.autonomy.TrustEngine
import dev.shinano.launcher.minisaki.autonomy.VipReplyDraftBuilder
import dev.shinano.launcher.minisaki.domain.DialoguePackValidator
import dev.shinano.launcher.minisaki.domain.FocusGoal
import dev.shinano.launcher.minisaki.domain.PendingVipReply
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniSakiAutonomyTest {
    private val json = Json { encodeDefaults = true }

    // ---- M5 (ENG-18): 行動パック基盤 ----

    @Test
    fun builtInPlaybookValidatesWith7RoutinesAnd25Steps() {
        val pb = BuiltInPlaybook.playbook
        assertEquals(7, pb.routines.size)
        assertEquals(25, pb.routines.sumOf { it.steps.size })
        val raw = json.encodeToString(Playbook.serializer(), pb)
        val mf = json.encodeToString(
            PlaybookManifest.serializer(),
            PlaybookManifest(version = pb.version, playbookSha256 = DialoguePackValidator.sha256Hex(raw)),
        )
        val checked = PlaybookValidator.validate(raw, mf)
        assertTrue("expected Ok, got $checked", checked is PlaybookCheckResult.Ok)
    }

    @Test
    fun playbookValidatorRejectsA3ActionsPollingBudgetExcessAndBadHash() {
        val base = BuiltInPlaybook.playbook

        // A3 行動混入(send_message)はレベルを A1 と偽っても拒否
        val withA3 = base.copy(
            routines = listOf(
                PlaybookRoutine("bad", "不正", "manual", maxLevel = AutonomyLevel.A1, steps = listOf(PlaybookStep("s1", "send_message", AutonomyLevel.A1))),
            ),
        )
        val a3Res = PlaybookValidator.validate(json.encodeToString(Playbook.serializer(), withA3))
        assertTrue(a3Res is PlaybookCheckResult.Rejected && a3Res.code == "A3_FORBIDDEN")

        // 未知行動拒否
        val unknown = base.copy(
            routines = listOf(
                PlaybookRoutine("u", "未知", "manual", steps = listOf(PlaybookStep("s1", "run_arbitrary_script", AutonomyLevel.A0))),
            ),
        )
        val uRes = PlaybookValidator.validate(json.encodeToString(Playbook.serializer(), unknown))
        assertTrue(uRes is PlaybookCheckResult.Rejected && uRes.code == "UNKNOWN_ACTION")

        // ポーリング許可拒否
        val polling = base.copy(budget = base.budget.copy(pollingAllowed = true))
        val pRes = PlaybookValidator.validate(json.encodeToString(Playbook.serializer(), polling))
        assertTrue(pRes is PlaybookCheckResult.Rejected && pRes.code == "POLLING_FORBIDDEN")

        // 介入予算超過(6 > 5)拒否
        val overBudget = base.copy(budget = base.budget.copy(maxInterventionsPerDay = 6))
        val bRes = PlaybookValidator.validate(json.encodeToString(Playbook.serializer(), overBudget))
        assertTrue(bRes is PlaybookCheckResult.Rejected && bRes.code == "BUDGET_EXCEEDED")

        // SHA-256 不一致拒否
        val raw = json.encodeToString(Playbook.serializer(), base)
        val badMf = json.encodeToString(PlaybookManifest.serializer(), PlaybookManifest(version = 1, playbookSha256 = "0".repeat(64)))
        val hRes = PlaybookValidator.validate(raw, badMf)
        assertTrue(hRes is PlaybookCheckResult.Rejected && hRes.code == "HASH_MISMATCH")

        // 日本語差分生成
        val changed = base.copy(budget = base.budget.copy(maxInterventionsPerDay = 4))
        assertTrue(PlaybookChange.between(base, changed).any { it.title == "予算上限" })
    }

    // ---- M6 (ENG-19): 介入予算・ステップ再開・失敗回復 ----

    @Test
    fun interventionBudgetCapsVisibleAt5AndA2At3() {
        var state = DailyBudgetState(epochDay = 100L)
        val budget = PlaybookBudget(maxInterventionsPerDay = 5, maxA2ApprovalsPerDay = 3, repromptCooldownMinutes = 30)
        var t = 10_000_000L

        repeat(5) { idx ->
            val (next, dec) = InterventionBudget.evaluate(state, budget, 100L, t, false, false, false, 70, 20, "r$idx")
            assertEquals(BudgetDecision.Allow, dec)
            state = next
            t += 1_000L
        }
        // 6 回目は抑制
        val (_, sixth) = InterventionBudget.evaluate(state, budget, 100L, t, false, false, false, 70, 20, "r6")
        assertTrue(sixth is BudgetDecision.Suppress)

        // 緊急は予算超過でも許可
        val (_, emerg) = InterventionBudget.evaluate(state, budget, 100L, t, isEmergency = true, isA2Approval = false, isQuietHours = true, 90, 10)
        assertEquals(BudgetDecision.Allow, emerg)

        // A2 承認は 3 回まで
        repeat(3) { idx ->
            val (next, dec) = InterventionBudget.evaluate(state, budget, 100L, t, false, isA2Approval = true, false, 70, 20, "a$idx")
            assertEquals(BudgetDecision.Allow, dec)
            state = next
        }
        val (_, fourthA2) = InterventionBudget.evaluate(state, budget, 100L, t, false, isA2Approval = true, false, 70, 20, "a4")
        assertTrue(fourthA2 is BudgetDecision.Suppress)
    }

    @Test
    fun routineExecutorResumesFromCrashedStepAndRecoversViaFallback() {
        val routine = PlaybookRoutine(
            id = "test_r",
            name = "テストルーチン",
            trigger = "manual",
            maxLevel = AutonomyLevel.A1,
            steps = listOf(
                PlaybookStep("s1", "check_battery", AutonomyLevel.A0),
                PlaybookStep("s2", "pick_dialogue", AutonomyLevel.A1, maxRetries = 1, fallbackAction = "collect_measurement"),
                PlaybookStep("s3", "record_streak", AutonomyLevel.A0),
            ),
        )
        // ステップ 1 が終わってステップ 2(index=1)で落ちた状態から再開
        val persisted = mutableListOf<RoutineRunState>()
        val executed = mutableListOf<String>()
        val resumed = RoutineExecutor.execute(
            routine = routine,
            initial = RoutineRunState("run1", "k1", "test_r", "テスト", 1, "manual", currentStepIndex = 1),
            effectiveMaxLevel = AutonomyLevel.A1,
            nowMs = { 1000L },
            onStepPersist = { persisted += it },
            onLog = { },
            executeAction = { action, _, _ ->
                executed += action
                if (action == "pick_dialogue") StepOutcome.Failed("transient") else StepOutcome.Ok()
            },
        )
        // s1 は再実行されず、s2 がリトライ後に fallback(collect_measurement)で回復し s3 まで完了する
        assertFalse("check_battery" in executed)
        assertTrue("collect_measurement" in executed)
        assertTrue("record_streak" in executed)
        assertEquals(RoutineRunStatus.RECOVERED, resumed.status)
        assertEquals(3, resumed.currentStepIndex)
        assertTrue(persisted.isNotEmpty())
    }

    // ---- M7 (ENG-20): 仕分け下書き・二重作成防止・返信下書き・夜棚卸し ----

    @Test
    fun triageDraftsRespectProcessedIdsAndBuildVipAndEveningDrafts() {
        val captures = listOf(
            Capture("memo-1", "Linearにバグ修正タスクを起票する", 1000L),
            Capture("memo-2", "明日牛乳を買う", 2000L),
        )
        // memo-1 は処理済みなら二重作成しない
        val drafts = CaptureTriagePlanner.draftTriage(captures, processedMemoIds = setOf("memo-1"), nowMs = 5000L)
        assertEquals(1, drafts.size)
        assertEquals("memo-2", drafts.first().memoId)
        assertEquals(TriageDisposition.TASK, drafts.first().disposition)
        assertEquals(TriageDisposition.LINEAR, CaptureTriagePlanner.classify("Linear の修正 PR を出す"))

        val vipDrafts = VipReplyDraftBuilder.build(listOf(PendingVipReply("k1", "jp.naver.line.android", "佑芽", 1000L)), isBusy = true, nowMs = 5000L)
        assertEquals(1, vipDrafts.size)
        assertTrue(vipDrafts.first().suggestions.isNotEmpty())

        val evening = EveningInventoryBuilder.build(
            "2027-01-01",
            listOf(FocusGoal("g1", "設計完了", done = true), FocusGoal("g2", "レビュー", done = false)),
            pendingCaptures = 2,
            streakDays = 4,
        )
        assertEquals(1, evening.completedGoalsCount)
        assertTrue(evening.tomorrowCandidates.any { it.contains("レビュー") })
    }

    // ---- M8 (ENG-21): 信頼昇降格・却下の記憶・Golden Replay ----

    @Test
    fun trustEnginePromotesDemotesNeverReachesA3AndGoldenReplayChecksBudget() {
        val goodStats = RoutineOutcomeStats("r1", success = 6, approved = 5, rejected = 0, wrong = 0)
        assertEquals(AutonomyLevel.A1, TrustEngine.evaluateLevel(AutonomyLevel.A0, AutonomyLevel.A2, goodStats))
        assertEquals(AutonomyLevel.A2, TrustEngine.evaluateLevel(AutonomyLevel.A1, AutonomyLevel.A2, goodStats))
        // A3 へは絶対に昇格しない
        assertEquals(AutonomyLevel.A2, TrustEngine.evaluateLevel(AutonomyLevel.A2, AutonomyLevel.A3, goodStats))

        val badStats = RoutineOutcomeStats("r1", success = 2, failed = 0, wrong = 2, approved = 1, rejected = 3)
        assertEquals(AutonomyLevel.A0, TrustEngine.evaluateLevel(AutonomyLevel.A1, AutonomyLevel.A2, badStats))
        assertTrue(ThresholdAdvisor.suggest(mapOf("r1" to badStats)).isNotEmpty())

        val mem = RejectionMemory().rememberRejectedPlaybook(3, "abc").disableMeasurementCategory("D2")
        assertTrue(mem.isPlaybookRejected(3, null))
        assertTrue(mem.isPlaybookRejected(99, "abc"))
        assertFalse(MeasurementPolicy().respectDisabled(mem.disabledMeasurementCategories).d2Enabled)

        val replay = GoldenReplay.simulate(
            BuiltInPlaybook.playbook,
            listOf(
                ReplayTrigger("wake_up", 10L, 1_000L),
                ReplayTrigger("departure", 10L, 3_600_000L),
                ReplayTrigger("homecoming", 10L, 7_200_000L),
            ),
        )
        assertTrue(replay.passed)
        assertEquals(3, replay.executedRoutines)
    }

    // ---- M9 (ENG-22): 実測回収スキーマ・D3 拒否 ----

    @Test
    fun measurementPolicyDefaultsD0D1D2OnAndValidatorRejectsD3AndCoords() {
        val initial = MeasurementPolicy()
        assertTrue(initial.d0Enabled && initial.d1Enabled && initial.d2Enabled)

        val valid = MeasurementPayload(
            idempotencyKey = MeasurementValidator.idempotencyKey("2027-01-01", MeasurementCategory.D0, 1),
            date = "2027-01-01",
            category = MeasurementCategory.D0,
            policyVersion = 1,
            generatedAt = "2027-01-01T12:00:00Z",
            d0 = D0Metrics(routineSuccess = 3, wakeupCount = 5),
        )
        val validJson = valid.toJson()
        assertFalse("null sibling category blocks must be omitted for server schema compatibility", validJson.contains("\"d1\":null"))
        assertFalse(validJson.contains("\"d2\":null"))
        assertTrue(MeasurementValidator.validate(validJson) is MeasurementCheckResult.Ok)

        // D3 項目混入は即拒否
        val withD3 = """{"schema":"mini_saki_measurement_v1","idempotency_key":"2027-01-01:D0:1","date":"2027-01-01","category":"D0","policy_version":1,"generated_at":"2027-01-01T12:00:00Z","notification_body":"秘密"}"""
        val d3Res = MeasurementValidator.validate(withD3)
        assertTrue(d3Res is MeasurementCheckResult.Rejected && d3Res.code == "D3_FORBIDDEN")

        // 座標混入も拒否
        val withCoords = """{"schema":"mini_saki_measurement_v1","idempotency_key":"2027-01-01:D0:1","date":"2027-01-01","category":"D0","policy_version":1,"generated_at":"2027-01-01T12:00:00Z","d0":{"routine_latency_band":"35.6812,139.7671"}}"""
        val cRes = MeasurementValidator.validate(withCoords)
        assertTrue(cRes is MeasurementCheckResult.Rejected && cRes.code == "COORDINATES_FORBIDDEN")
    }

    // ---- M11 (ENG-24): バッテリー効率・低電池縮退・通知重複排除 ----

    @Test
    fun batteryGuardDegradesAt20And10AndEnforcesSyncBatchLimit() {
        assertEquals(PowerMode.NORMAL, BatteryEfficiencyGuard.powerMode(50, charging = false))
        assertEquals(PowerMode.SAVER, BatteryEfficiencyGuard.powerMode(20, charging = false))
        assertEquals(PowerMode.CRITICAL, BatteryEfficiencyGuard.powerMode(10, charging = false))
        assertEquals(PowerMode.NORMAL, BatteryEfficiencyGuard.powerMode(8, charging = true))

        assertTrue(BatteryEfficiencyGuard.allowsRoutine(PowerMode.SAVER, priority = 90, isEmergency = false))
        assertFalse(BatteryEfficiencyGuard.allowsRoutine(PowerMode.SAVER, priority = 40, isEmergency = false))
        assertFalse(BatteryEfficiencyGuard.allowsRoutine(PowerMode.CRITICAL, priority = 95, isEmergency = false))
        assertTrue(BatteryEfficiencyGuard.allowsRoutine(PowerMode.CRITICAL, priority = 10, isEmergency = true))

        val budget = PlaybookBudget(maxSyncBatchesPerDay = 4)
        assertFalse(BatteryEfficiencyGuard.canSyncBatch(BatteryBudgetState(epochDay = 1L), budget, 1L, batteryPct = 18, charging = false, onWifi = true).allowed)
        assertTrue(BatteryEfficiencyGuard.canSyncBatch(BatteryBudgetState(epochDay = 1L), budget, 1L, batteryPct = 80, charging = true, onWifi = true).allowed)
        assertFalse(BatteryEfficiencyGuard.canSyncBatch(BatteryBudgetState(epochDay = 1L, syncBatchesToday = 4), budget, 1L, batteryPct = 80, charging = true, onWifi = true).allowed)
        assertNotNull(BatteryEfficiencyGuard.checkBudgetExcess(D0Metrics(wakeupCount = 120, syncBatches = 10, syncBytesKb = 500)))

        val dedup = NotifDedupCache()
        assertTrue(dedup.shouldProcess("k1", 123))
        assertFalse(dedup.shouldProcess("k1", 123))
        assertTrue(dedup.shouldProcess("k1", 456))
    }
}
