package dev.shinano.launcher.minisaki

import dev.shinano.launcher.domain.CaptureIntentHint
import dev.shinano.launcher.domain.Captures
import dev.shinano.launcher.minisaki.autonomy.ApprovalBundler
import dev.shinano.launcher.minisaki.autonomy.ApprovalDecisionPayload
import dev.shinano.launcher.minisaki.autonomy.ApprovalQueueCodec
import dev.shinano.launcher.minisaki.autonomy.ApprovalQueueItem
import dev.shinano.launcher.minisaki.autonomy.TriageDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/**
 * 咲季に投げる箱 M27a / M27b / M27c (ENG-25〜ENG-27) の純粋ロジック単体テスト。
 */
class SakiInboxTest {

    // ---- M27a (ENG-25): 共有シート入口（テキスト/URL）＋意図チップ ----

    @Test
    fun m27a_detectKindDistinguishesUrlAndText() {
        assertEquals(Captures.KIND_URL, Captures.detectKind("https://example.com/path?a=1"))
        assertEquals(Captures.KIND_URL, Captures.detectKind("  http://shinano.dev  "))
        // Firefox/Chrome 等のページ共有(タイトル + 改行 + URL)も url として扱う(ENG-28)
        assertEquals(Captures.KIND_URL, Captures.detectKind("Example Domain\nhttps://example.com/"))
        assertEquals(Captures.KIND_TEXT, Captures.detectKind("これ見て https://example.com"))
        assertEquals(Captures.KIND_TEXT, Captures.detectKind("1行目\n2行目\nhttps://example.com/"))
        assertEquals(Captures.KIND_TEXT, Captures.detectKind("牛乳を買う"))
        assertEquals(Captures.KIND_TEXT, Captures.detectKind("https://"))
    }

    @Test
    fun m27a_captureEnvelopeIncludesKindAndIntentHintWithoutSource() {
        val id = UUID(0, 42).toString()
        val cap = Captures.create(
            text = "https://example.com/article",
            now = 1_798_700_000_000L,
            id = id,
            kind = Captures.KIND_URL,
            intentHint = CaptureIntentHint.REMEMBER,
            fromShare = true,
        )!!
        val json = Captures.encode(listOf(cap)).decodeToString()
        assertTrue(json, json.contains("\"kind\":\"url\""))
        assertTrue(json, json.contains("\"intent_hint\":\"remember\""))
        // source やローカル専用フラグは一切送信しない
        assertFalse(json, json.contains("source"))
        assertFalse(json, json.contains("fromShare"))
        assertFalse(json, json.contains("localImagePath"))
        assertFalse(cap.toString().contains("example.com"))
    }

    @Test
    fun m27a_intentHintIsOptionalAndNullIsNotSerialized() {
        val cap = Captures.create("あとで読む", 100L, id = UUID(0, 7).toString(), fromShare = true)!!
        val json = Captures.encode(listOf(cap)).decodeToString()
        assertFalse(json, json.contains("intent_hint"))
        assertFalse(json, json.contains("null"))
    }

    // ---- M27c (ENG-27): 明示共有画像 ----

    @Test
    fun m27c_imageCaptureAllowsEmptyNoteAndIsolatesBatch() {
        val id = UUID(0, 99).toString()
        val sha = "a".repeat(64)
        val img = Captures.createImage(
            note = "",
            now = 1_798_700_000_000L,
            imageMime = "image/jpeg",
            imageSha256 = sha,
            localImagePath = "/tmp/fake.jpg",
            intentHint = CaptureIntentHint.LATER,
            id = id,
        )!!
        assertEquals(Captures.KIND_IMAGE, img.kind)
        assertEquals("", img.text)
        assertTrue(img.fromShare)

        val textA = Captures.create("メモ1", 100L, id = UUID(0, 1).toString())!!
        val textB = Captures.create("メモ2", 200L, id = UUID(0, 2).toString())!!
        val batches = Captures.batches(listOf(textA, img.copy(imageB64 = "AAAA"), textB))
        assertEquals(3, batches.size)
        assertEquals(listOf(textA.id), batches[0].map { it.id })
        assertEquals(listOf(id), batches[1].map { it.id })
        assertEquals(listOf(textB.id), batches[2].map { it.id })

        val encodedImg = Captures.encode(listOf(img.copy(imageB64 = "/9j/4AAQSkZJRgAB"))).decodeToString()
        assertTrue(encodedImg, encodedImg.contains("\"kind\":\"image\""))
        assertTrue(encodedImg, encodedImg.contains("\"image_mime\":\"image/jpeg\""))
        assertTrue(encodedImg, encodedImg.contains("\"image_sha256\":\"$sha\""))
        assertFalse(encodedImg, encodedImg.contains("localImagePath"))
    }

    // ---- M27b (ENG-26): 承認キューのコーデック・介入予算・束ね制御 ----

    @Test
    fun m27b_approvalQueueCodecRoundTripAndNoExplicitNulls() {
        val serverJson = """
            {
              "approvals": [
                {
                  "id": "apr_00000000-0000-0000-0000-000000000010",
                  "capture_id": "00000000-0000-0000-0000-000000000010",
                  "state": "awaiting_approval",
                  "destination": "linear",
                  "card_prompt": "Linear に登録していい？",
                  "title": "通知バグの調査",
                  "draft_body": "詳細メモ [capture_id:00000000-0000-0000-0000-000000000010]",
                  "expression": "competitive",
                  "saki_line": "これ、課題に起こしておくわね？",
                  "urgent": false,
                  "requires_explicit_confirm": true,
                  "idempotency_tag": "[capture_id:00000000-0000-0000-0000-000000000010]",
                  "created_at": 1798700000000,
                  "updated_at": 1798700001000
                }
              ]
            }
        """.trimIndent()
        val parsed = ApprovalQueueCodec.decodeApprovals(serverJson)
        assertNotNull(parsed)
        assertEquals(1, parsed!!.size)
        val item = parsed.first()
        assertEquals(TriageDestination.LINEAR, item.destinationEnum)
        assertTrue(item.needsExplicitConfirm)
        assertEquals("competitive", item.expression)

        // 決定 JSON に null が出ないこと(Zod .optional() 互換)
        val dec = ApprovalDecisionPayload(
            approvalId = item.id,
            decision = "approve",
            wrong = false,
            decidedAt = 1_798_700_005_000L,
        )
        val body = ApprovalQueueCodec.encodeDecisionsBatch(listOf(dec)).decodeToString()
        assertFalse(body, body.contains("null"))
        assertFalse(body, body.contains("edited_title"))
        assertEquals(setOf(item.id), ApprovalQueueCodec.decodeAccepted("""{"accepted":["${item.id}","other"]}""", listOf(dec)))
    }

    @Test
    fun m27b_bundlerBundlesNormalCardsUntilEveningAndRespectsDailyBudget() {
        val normal1 = ApprovalQueueItem("a1", "c1", destination = "task", cardPrompt = "タスクにする？", title = "牛乳", urgent = false, createdAt = 1L)
        val normal2 = ApprovalQueueItem("a2", "c2", destination = "note", cardPrompt = "控えにする？", title = "本", urgent = false, createdAt = 2L)
        val urgent1 = ApprovalQueueItem("a3", "c3", destination = "reply_draft", cardPrompt = "返信の下書き、こうでいい？", title = "連絡", urgent = true, createdAt = 3L)

        // 日中(14時): 急ぎだけ即時表出、通常は夜に束ね
        val daytime = ApprovalBundler.surfaceableNow(listOf(normal1, normal2, urgent1), hour = 14, surfacedToday = 0)
        assertEquals(listOf("a3"), daytime.map { it.id })
        assertEquals("急ぎ承認 1 件", ApprovalBundler.chipLabel(listOf(normal1, urgent1), hour = 14))
        assertEquals("夜の承認 2 件", ApprovalBundler.chipLabel(listOf(normal1, normal2), hour = 14))

        // 夜(20時): 通常も束ねて表出(急ぎ優先・1日最大3件)
        val evening = ApprovalBundler.surfaceableNow(listOf(normal1, normal2, urgent1), hour = 20, surfacedToday = 0)
        assertEquals(listOf("a3", "a1", "a2"), evening.map { it.id })
        assertEquals("承認待ち 2 件", ApprovalBundler.chipLabel(listOf(normal1, normal2), hour = 20))

        // 介入予算上限(3件到達)ならこれ以上表出しない
        val exhausted = ApprovalBundler.surfaceableNow(listOf(normal1, urgent1), hour = 20, surfacedToday = 3)
        assertTrue(exhausted.isEmpty())
        assertNull(ApprovalBundler.chipLabel(emptyList(), hour = 20))
    }

    @Test
    fun m27b_explicitConfirmForcedForLinearCalendarAndReply() {
        assertTrue(TriageDestination.LINEAR.alwaysConfirm)
        assertTrue(TriageDestination.CALENDAR_DRAFT.alwaysConfirm)
        assertTrue(TriageDestination.REPLY_DRAFT.alwaysConfirm)
        assertFalse(TriageDestination.TASK.alwaysConfirm)
        assertFalse(TriageDestination.NOTE.alwaysConfirm)
    }
}
