package dev.shinano.launcher.domain

import dev.shinano.launcher.domain.ReplyTarget.ActionInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ReplyTargetTest {
    private fun a(reply: Boolean, free: Boolean) = ActionInfo(isReplySemantic = reply, hasFreeFormInput = free)

    @Test fun pick_noActions_isNull() = assertNull(ReplyTarget.pickIndex(emptyList()))

    @Test fun pick_noFreeFormInput_isNull() =
        assertNull(ReplyTarget.pickIndex(listOf(a(reply = false, free = false), a(reply = true, free = false))))

    @Test fun pick_prefersSemanticReply() =
        assertEquals(1, ReplyTarget.pickIndex(listOf(a(false, true), a(true, true), a(false, true))))

    @Test fun pick_withoutSemanticReply_isFirstFreeForm() =
        assertEquals(1, ReplyTarget.pickIndex(listOf(a(false, false), a(false, true), a(false, true))))

    @Test fun pick_semanticReplyWithoutFreeForm_isSkipped() =
        assertEquals(2, ReplyTarget.pickIndex(listOf(a(true, false), a(false, false), a(false, true))))

    // --- 送信状態 ---
    @Test fun effective_null_isNull() = assertNull(ReplyStatus.effective(null, 100))

    @Test fun effective_sent_sameNotification_staysSent() {
        val s = ReplyStatus.Sent(postedAt = 100)
        assertSame(s, ReplyStatus.effective(s, 100))
    }

    @Test fun effective_sent_afterNotificationUpdated_isReleased() =
        assertNull(ReplyStatus.effective(ReplyStatus.Sent(postedAt = 100), currentPostedAt = 200))

    @Test fun effective_failed_staysFailed_evenIfUpdated() =
        assertSame(ReplyStatus.Failed, ReplyStatus.effective(ReplyStatus.Failed, 999))
}
