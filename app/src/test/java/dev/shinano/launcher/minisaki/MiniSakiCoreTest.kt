package dev.shinano.launcher.minisaki

import dev.shinano.launcher.minisaki.domain.BuiltInDialoguePack
import dev.shinano.launcher.minisaki.domain.DialogueLine
import dev.shinano.launcher.minisaki.domain.DialoguePack
import dev.shinano.launcher.minisaki.domain.DialoguePackDiff
import dev.shinano.launcher.minisaki.domain.DialoguePackValidator
import dev.shinano.launcher.minisaki.domain.DialogueSelector
import dev.shinano.launcher.minisaki.domain.DialogueSlot
import dev.shinano.launcher.minisaki.domain.Expression
import dev.shinano.launcher.minisaki.domain.FocusPhase
import dev.shinano.launcher.minisaki.domain.LocationMode
import dev.shinano.launcher.minisaki.domain.MiniSakiEvent
import dev.shinano.launcher.minisaki.domain.MiniSakiEventType
import dev.shinano.launcher.minisaki.domain.MiniSakiState
import dev.shinano.launcher.minisaki.domain.MiniSakiStateMachine
import dev.shinano.launcher.minisaki.domain.PackCheckResult
import dev.shinano.launcher.minisaki.domain.PackManifest
import dev.shinano.launcher.minisaki.domain.SafeModeLogic
import dev.shinano.launcher.minisaki.domain.SafeModeStatus
import dev.shinano.launcher.minisaki.domain.TimeBand
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MiniSakiCoreTest {
    private val json = Json { encodeDefaults = true }

    @Test
    fun builtInPackPassesStrictValidationWith104Lines() {
        val pack = BuiltInDialoguePack.pack
        assertEquals(13, pack.slots.size)
        assertEquals(104, pack.slots.values.sumOf { it.size })
        val raw = json.encodeToString(DialoguePack.serializer(), pack)
        val manifest = PackManifest(
            schema = DialoguePackValidator.SCHEMA_V1,
            version = pack.version,
            packSha256 = DialoguePackValidator.sha256Hex(raw),
            expressions = mapOf("normal" to DialoguePackValidator.sha256Hex("fake-png")),
        )
        val manifestRaw = json.encodeToString(PackManifest.serializer(), manifest)
        val ok = DialoguePackValidator.validate(raw, manifestRaw, mapOf("normal" to DialoguePackValidator.sha256Hex("fake-png")))
        assertTrue("expected Ok, got $ok", ok is PackCheckResult.Ok)
    }

    @Test
    fun packValidatorRejectsBrokenPacksAndTamperedHashes() {
        val valid = BuiltInDialoguePack.pack
        val raw = json.encodeToString(DialoguePack.serializer(), valid)

        // スロット不足
        val missingSlot = valid.copy(slots = valid.slots - "wake_up")
        assertTrue(DialoguePackValidator.validate(json.encodeToString(DialoguePack.serializer(), missingSlot)) is PackCheckResult.Rejected)

        // スロット下限(8 本)未満
        val tooFew = valid.copy(slots = valid.slots + ("wake_up" to valid.slots.getValue("wake_up").take(7)))
        val tooFewRes = DialoguePackValidator.validate(json.encodeToString(DialoguePack.serializer(), tooFew))
        assertTrue(tooFewRes is PackCheckResult.Rejected && tooFewRes.code == "TOO_FEW_LINES")

        // URL 混入
        val withUrl = valid.copy(
            slots = valid.slots + (
                "wake_up" to valid.slots.getValue("wake_up").mapIndexed { i, l ->
                    if (i == 0) l.copy(text = "ここを見て https://example.com") else l
                }
            ),
        )
        val urlRes = DialoguePackValidator.validate(json.encodeToString(DialoguePack.serializer(), withUrl))
        assertTrue(urlRes is PackCheckResult.Rejected && urlRes.code == "INVALID_LINE_TEXT")

        // マニフェストの SHA-256 不一致
        val badManifest = json.encodeToString(
            PackManifest.serializer(),
            PackManifest(version = 1, packSha256 = "0".repeat(64)),
        )
        val hashRes = DialoguePackValidator.validate(raw, badManifest)
        assertTrue(hashRes is PackCheckResult.Rejected && hashRes.code == "PACK_HASH_MISMATCH")

        // 表情ハッシュ不一致
        val exprManifest = json.encodeToString(
            PackManifest.serializer(),
            PackManifest(version = 1, packSha256 = DialoguePackValidator.sha256Hex(raw), expressions = mapOf("normal" to "a".repeat(64))),
        )
        val exprRes = DialoguePackValidator.validate(raw, exprManifest, mapOf("normal" to "b".repeat(64)))
        assertTrue(exprRes is PackCheckResult.Rejected && exprRes.code == "EXPRESSION_HASH_MISMATCH")
    }

    @Test
    fun dialogueSelectorRespectsCooldownAndFallsBackToOldest() {
        val pack = BuiltInDialoguePack.pack
        val now = 1_000_000_000L
        val lines = pack.slots.getValue("morning")
        // 7 本を直近使用済みにすると、残る 1 本だけが選ばれる。
        val used = lines.drop(1).associate { it.id to (now - 1_000L) }
        val picked = DialogueSelector.pick(pack, DialogueSlot.MORNING, used, now, Random(42))
        assertEquals(lines.first().id, picked?.id)

        // 全 8 本がクールダウン中でも、最も古い 1 本にフォールバックする。
        val allUsed = lines.mapIndexed { idx, l -> l.id to (now - (idx + 1) * 1_000L) }.toMap()
        val fallback = DialogueSelector.pick(pack, DialogueSlot.MORNING, allUsed, now, Random(42))
        assertEquals(lines.last().id, fallback?.id)
    }

    @Test
    fun dialoguePackDiffReportsChangedSlot() {
        val old = BuiltInDialoguePack.pack
        val modified = old.copy(
            version = 2,
            slots = old.slots + (
                "morning" to old.slots.getValue("morning").mapIndexed { i, l ->
                    if (i == 0) l.copy(text = "新しい朝の台詞よ！") else l
                } + DialogueLine("morning_9", "追加の台詞よ！", Expression.VICTORY)
            ),
        )
        val diffs = DialoguePackDiff.between(old, modified)
        assertEquals(1, diffs.size)
        assertEquals("morning", diffs.first().slotKey)
        assertEquals(1, diffs.first().added)
        assertEquals(1, diffs.first().changed)
        assertEquals(0, diffs.first().removed)
    }

    @Test
    fun safeModeEngagesAfterThreeConsecutiveCrashStarts() {
        var s = SafeModeStatus()
        val (s1, ok1) = SafeModeLogic.onStartAttempt(s)
        assertTrue(ok1); assertEquals(1, s1.consecutiveFailures); assertFalse(s1.safeModeActive)
        val (s2, ok2) = SafeModeLogic.onStartAttempt(s1)
        assertTrue(ok2); assertEquals(2, s2.consecutiveFailures); assertFalse(s2.safeModeActive)
        val (s3, ok3) = SafeModeLogic.onStartAttempt(s2)
        assertFalse(ok3); assertTrue(s3.safeModeActive)

        // 正常完了または手動リセットで解除
        val healthy = SafeModeLogic.onHealthy()
        assertEquals(0, healthy.consecutiveFailures)
        assertFalse(healthy.safeModeActive)
        val reset = SafeModeLogic.reset()
        assertFalse(reset.safeModeActive)
    }

    @Test
    fun stateMachineHandlesEventsAndCooldownsDeterministically() {
        val t0 = 10_000_000L
        var state = MiniSakiState()

        val wake1 = MiniSakiStateMachine.reduce(state, MiniSakiEvent.WakeUpDetected(7), t0)
        assertTrue(wake1.slotChanged)
        assertEquals(DialogueSlot.WAKE_UP, wake1.state.activeSlot)
        assertEquals(TimeBand.WAKE_UP, wake1.state.timeBand)
        assertEquals(MiniSakiEventType.WAKE_UP, wake1.recordedEvent)
        state = wake1.state

        // クールダウン中は再発火しない
        val wake2 = MiniSakiStateMachine.reduce(state, MiniSakiEvent.WakeUpDetected(7), t0 + 60_000L)
        assertFalse(wake2.slotChanged)
        assertNull(wake2.recordedEvent)

        // 帰宅トリガー
        val home = MiniSakiStateMachine.reduce(state, MiniSakiEvent.LocationChanged(LocationMode.HOME), t0 + 120_000L)
        assertTrue(home.slotChanged)
        assertEquals(DialogueSlot.HOMECOMING, home.state.activeSlot)
        assertEquals(MiniSakiEventType.HOMECOMING, home.recordedEvent)

        // フェーズ切替
        val focus = MiniSakiStateMachine.reduce(home.state, MiniSakiEvent.PhaseChanged(FocusPhase.FOCUS), t0 + 180_000L)
        assertEquals(FocusPhase.FOCUS, focus.state.focusPhase)
        assertEquals(DialogueSlot.FOCUS, focus.state.activeSlot)

        // 誤検知 wrong 印
        val wrong = MiniSakiStateMachine.reduce(focus.state, MiniSakiEvent.MarkWrong(MiniSakiEventType.HOMECOMING), t0 + 200_000L)
        assertEquals(Expression.SHY, wrong.state.expression)
        assertNotNull(wrong.state.badgeText)
    }

    @Test
    fun personaEventReportAlwaysSerializesRequiredSchemaFields() {
        val raw = dev.shinano.launcher.minisaki.data.PersonaEventReport(generatedAt = "2027-01-01T00:00:00Z").toJson()
        assertTrue(raw.contains("\"schema_version\":1"))
        assertTrue(raw.contains("\"period_days\":7"))
        assertTrue(raw.contains("\"applied_pack_version\":0"))
        assertTrue(raw.contains("\"counts\":{}"))
        assertTrue(raw.contains("\"wrong_counts\":{}"))
    }
}
