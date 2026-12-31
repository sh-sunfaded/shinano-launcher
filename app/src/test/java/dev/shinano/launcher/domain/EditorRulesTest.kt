package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorRulesTest {
    private fun facts(title: String? = "Title", text: String? = "Body", pkg: String = "com.example.game") =
        NotifFacts(pkg, title, text, listOfNotNull(title, text))

    @Test fun sensitiveMessages_areHardPass_andNeverStored() {
        val samples = listOf(
            "認証コードは 123456 です", "ワンタイムパスワードのお知らせ", "ご利用金額 3,200円", "Your verification code is 9921",
            "G-482913 is your Google verification code", "確認コード：8841", "口座への入金がありました", "New sign-in on your account",
        )
        samples.forEach {
            val f = facts(text = it)
            val v = EditorRules.judge(f)
            assertEquals(it, Reason.SENSITIVE_TEXT, v.reason)
            val r = Records.create(f, v, "k", null, 0)
            assertNull(r.title); assertNull(r.text); assertNull(r.signature); assertEquals(0, r.contentHash)
        }
    }

    @Test fun sensitiveWordAnywhere_counts() {
        val f = NotifFacts("a.b", "Hi", "see below", listOf("Hi", "see below", "パスワードを変更しました"))
        assertEquals(Reason.SENSITIVE_TEXT, EditorRules.judge(f).reason)
    }

    @Test fun ordinaryNumbers_areNotSensitive() {
        assertFalse(EditorRules.isSensitive(listOf("残り30分でイベント終了", "最大50%OFF", "2026年のカレンダー")))
    }

    @Test fun moneyAndAuthenticatorApps_areProtected() {
        listOf("jp.co.example.bank", "com.google.android.apps.authenticator2", "jp.ne.paypay.android.app").forEach {
            assertEquals(Reason.PROTECTED_APP, EditorRules.judge(facts(pkg = it)).reason)
        }
    }

    @Test fun hardRules_winOverPromotionWords() {
        val sale = facts(text = "セール開催中")
        val cases = mapOf(
            sale.copy(category = "call") to Reason.URGENT_CATEGORY,
            sale.copy(category = "reminder") to Reason.URGENT_CATEGORY,
            sale.copy(hasFullScreenIntent = true) to Reason.FULL_SCREEN,
            sale.copy(isCallOrMedia = true) to Reason.CALL_OR_MEDIA,
            sale.copy(hasProgress = true) to Reason.PROGRESS,
            sale.copy(hasBubble = true) to Reason.BUBBLE,
            sale.copy(hasCustomView = true) to Reason.CUSTOM_LAYOUT,
            sale.copy(isOngoing = true) to Reason.ONGOING,
            sale.copy(isClearable = false) to Reason.ONGOING,
            sale.copy(isSecret = true) to Reason.HIDDEN_BY_SYSTEM,
        )
        cases.forEach { (f, reason) -> assertEquals(Verdict(Lane.PASS, reason), EditorRules.judge(f)) }
    }

    @Test fun candidates_areOnlySuggestions() {
        assertEquals(Verdict(Lane.PASS, Reason.PROMOTION, Lane.DIGEST), EditorRules.judge(facts(text = "最大50%OFF")))
        assertEquals(Verdict(Lane.PASS, Reason.GAME, Lane.REPLACE), EditorRules.judge(facts(text = "スタミナが全回復しました")))
        assertEquals(Verdict(Lane.PASS, Reason.QUIET, Lane.DIGEST), EditorRules.judge(facts().copy(importance = 2)))
        assertEquals(Verdict(Lane.PASS, Reason.DEFAULT), EditorRules.judge(facts().copy(importance = 3)))
        assertEquals(Reason.DEFAULT, EditorRules.judge(facts(), sameRecently = 1).reason)
        assertEquals(Reason.REPEATED, EditorRules.judge(facts(), sameRecently = 2).reason)
    }

    @Test fun conversation_passes_andKeepsOnlyTheSender() {
        val f = facts("Friend", "Friend: セール行く?").copy(isConversation = true)
        val v = EditorRules.judge(f)
        assertEquals(Verdict(Lane.PASS, Reason.CONVERSATION), v)
        val r = Records.create(f, v, "k", null, 0)
        assertNull(r.title); assertNull(r.text); assertEquals("Friend", r.sender)
    }

    @Test fun signature_masksNumbers() {
        assertEquals(EditorRules.signature("残り30分", "23:59まで"), EditorRules.signature("残り5分", "1:00まで"))
    }

    @Test fun sameContentRepost_isNotRecordedTwice() {
        fun rec(f: NotifFacts) = Records.create(f, EditorRules.judge(f), "k", null, 0)
        val a = rec(facts(text = "one"))
        assertTrue(Records.isSameAsLast(a, rec(facts(text = "one"))))
        assertFalse(Records.isSameAsLast(a, rec(facts(text = "two"))))
        assertFalse(Records.isSameAsLast(null, a))
        // 進捗のように本文を残さないものは、中身が変わっても 1 件。
        val p = facts(text = "10%").copy(hasProgress = true)
        assertTrue(Records.isSameAsLast(rec(p), rec(p.copy(text = "20%", allText = listOf("20%")))))
    }
}
