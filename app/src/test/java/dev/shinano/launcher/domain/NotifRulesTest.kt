package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class NotifRulesTest {
    private val own = "dev.shinano.launcher"

    private fun raw(
        key: String,
        pkg: String = "com.mail",
        at: Long = 1_000,
        summary: Boolean = false,
        ongoing: Boolean = false,
        title: String? = "t",
        text: String? = "x",
    ) = RawNotif(key, pkg, at, summary, ongoing, title, text)

    private fun NotifState.keys(pkg: String) = snapshots[pkg].orEmpty().map { it.key }

    // --- 対象外 ---
    @Test fun accepts_normal() = assertTrue(NotifRules.accepts(raw("a"), own))
    @Test fun rejects_ownPackage() = assertFalse(NotifRules.accepts(raw("a", pkg = own), own))
    @Test fun rejects_groupSummary() = assertFalse(NotifRules.accepts(raw("a", summary = true), own))
    @Test fun rejects_ongoing() = assertFalse(NotifRules.accepts(raw("a", ongoing = true), own))

    @Test fun rejects_emptyTitleAndText() {
        assertFalse(NotifRules.accepts(raw("a", title = null, text = null), own))
        assertFalse(NotifRules.accepts(raw("a", title = " ", text = ""), own))
    }

    @Test fun accepts_titleOnly_orTextOnly() {
        assertTrue(NotifRules.accepts(raw("a", title = "t", text = null), own))
        assertTrue(NotifRules.accepts(raw("a", title = null, text = "x"), own))
    }

    @Test fun post_rejected_leavesStateUnchanged() {
        val s = NotifRules.post(NotifState(), raw("a", ongoing = true), own)
        assertEquals(NotifState(), s)
    }

    // --- 本文の取り方 ---
    @Test fun pickText_bigTextWinsOverText() = assertEquals("big", NotifRules.pickText("big", "small", null))
    @Test fun pickText_fallsBackToText() {
        assertEquals("small", NotifRules.pickText(null, "small", null))
        assertEquals("small", NotifRules.pickText(" ", "small", null))
    }

    @Test fun pickText_messagingStyle_isSenderColonBody() =
        assertEquals("Ann: hi", NotifRules.pickText("big", "small", "Ann" to "hi"))

    @Test fun pickText_messagingStyle_withoutSender_isBodyOnly() =
        assertEquals("hi", NotifRules.pickText(null, null, null to "hi"))

    @Test fun pickText_messagingStyle_blankBody_fallsBack() =
        assertEquals("small", NotifRules.pickText(null, "small", "Ann" to " "))

    @Test fun pickText_nothing_isNull() = assertNull(NotifRules.pickText(null, null, null))

    // --- 置換・並び ---
    @Test fun post_sameKey_replaces() {
        var s = NotifRules.post(NotifState(), raw("a", text = "old"), own)
        s = NotifRules.post(s, raw("a", text = "new", at = 2_000), own)
        assertEquals(1, s.snapshots.getValue("com.mail").size)
        assertEquals("new", s.snapshots.getValue("com.mail")[0].text)
        assertEquals(1, s.countByPackage["com.mail"])
    }

    @Test fun post_ordersNewestFirst() {
        var s = NotifState()
        s = NotifRules.post(s, raw("a", at = 100), own)
        s = NotifRules.post(s, raw("c", at = 300), own)
        s = NotifRules.post(s, raw("b", at = 200), own)
        assertEquals(listOf("c", "b", "a"), s.keys("com.mail"))
    }

    @Test fun post_updatedBecomesOngoing_isRemoved() {
        var s = NotifRules.post(NotifState(), raw("a"), own)
        s = NotifRules.post(s, raw("a", ongoing = true), own)
        assertTrue(s.snapshots.isEmpty())
        assertTrue(s.countByPackage.isEmpty())
    }

    // --- 保持上限 ---
    @Test fun perPackage_keepsNewest10_butCountsAll() {
        var s = NotifState()
        for (i in 1..12) s = NotifRules.post(s, raw("k$i", at = i * 100L), own)
        assertEquals((12 downTo 3).map { "k$it" }, s.keys("com.mail"))
        assertEquals(12, s.countByPackage["com.mail"]) // 件数は本文の上限 10 件の影響を受けない
    }

    @Test fun total_cappedAt100_dropsOldest() {
        var s = NotifState()
        // 40 パッケージ × 3 件 = 120 件。古い 20 件が落ちる。
        var t = 0L
        for (p in 1..40) for (n in 1..3) { t += 10; s = NotifRules.post(s, raw("p$p-$n", pkg = "pkg$p", at = t), own) }
        assertEquals(NotifRules.MAX_TOTAL, s.snapshots.values.sumOf { it.size })
        assertFalse(s.snapshots.values.flatten().any { it.postedAt <= 200 }) // 最古の 20 件(t=10..200)は無い
        assertTrue(s.snapshots.values.flatten().any { it.postedAt == t })
        assertEquals(120, s.countByPackage.values.sum()) // 件数は影響を受けない
    }

    // --- 削除・同期 ---
    @Test fun remove_dropsBodyAndCount() {
        var s = NotifRules.post(NotifState(), raw("a"), own)
        s = NotifRules.post(s, raw("b", at = 2_000), own)
        s = NotifRules.remove(s, "a", "com.mail")
        assertEquals(listOf("b"), s.keys("com.mail"))
        assertEquals(1, s.countByPackage["com.mail"])
        s = NotifRules.remove(s, "b", "com.mail")
        assertEquals(NotifState(), s)
    }

    @Test fun remove_unknownKey_isNoOp() {
        val s = NotifRules.post(NotifState(), raw("a"), own)
        assertEquals(s, NotifRules.remove(s, "zzz", "com.mail"))
        assertEquals(s, NotifRules.remove(s, "a", "other.pkg"))
    }

    @Test fun remove_afterCapDrop_stillCountsRemaining() {
        var s = NotifState()
        for (i in 1..12) s = NotifRules.post(s, raw("k$i", at = i * 100L), own)
        s = NotifRules.remove(s, "k1", "com.mail") // k1 は本文を落とされていたが件数には入っていた
        assertEquals(11, s.countByPackage["com.mail"])
        assertEquals((12 downTo 3).map { "k$it" }, s.keys("com.mail"))
    }

    @Test fun replaceAll_filtersAndSorts() {
        val s = NotifRules.replaceAll(
            listOf(raw("a", at = 100), raw("b", at = 300), raw("c", ongoing = true), raw("d", pkg = own)),
            own,
        )
        assertEquals(listOf("b", "a"), s.keys("com.mail"))
        assertEquals(setOf("com.mail"), s.snapshots.keys)
    }

    // --- 表示の整形 ---
    private val zone = ZoneId.of("Asia/Tokyo")
    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        ZonedDateTime.of(y, mo, d, h, mi, 0, 0, zone).toInstant().toEpochMilli()

    @Test fun postedAt_sameDay_isHHmm() =
        assertEquals("09:31", NotifFormat.postedAt(ms(2026, 11, 25, 9, 31), ms(2026, 11, 25, 22, 0), zone))

    @Test fun postedAt_otherDay_hasDate_and24h() =
        assertEquals("11/24 21:05", NotifFormat.postedAt(ms(2026, 11, 24, 21, 5), ms(2026, 11, 25, 8, 0), zone))

    // --- 経過時間(NT3) ---
    private val t0 = 1_000_000_000L
    private fun ago(minutes: Long) = NotifFormat.age(t0 - minutes * 60_000L, t0)

    @Test fun age_underAMinute_isNow() {
        assertEquals("now", NotifFormat.age(t0, t0))
        assertEquals("now", NotifFormat.age(t0 - 59_000L, t0))
    }

    @Test fun age_minutes_hours_days() {
        assertEquals("1m", ago(1))
        assertEquals("30m", ago(30))
        assertEquals("59m", ago(59))
        assertEquals("1h", ago(60))
        assertEquals("2h", ago(125))
        assertEquals("13h", ago(13 * 60L))
        assertEquals("23h", ago(23 * 60L + 59))
        assertEquals("1d", ago(24 * 60L))
        assertEquals("2d", ago(50 * 60L))
    }

    @Test fun age_futureTimestamp_isNow() = assertEquals("now", NotifFormat.age(t0 + 5 * 60_000L, t0))

    // --- 消去のスワイプ(NT7) ---
    @Test fun swipe_belowThreshold_returns_atOrAbove_dismisses_bothDirections() {
        assertFalse(NotifSwipe.shouldDismiss(0f))
        assertFalse(NotifSwipe.shouldDismiss(40f))
        assertFalse(NotifSwipe.shouldDismiss(-59.9f))
        assertTrue(NotifSwipe.shouldDismiss(60f))
        assertTrue(NotifSwipe.shouldDismiss(80f))
        assertTrue(NotifSwipe.shouldDismiss(-80f))
    }

    // --- 新しい項目は取り込みで保たれる ---
    @Test fun post_keepsConversationFlagAndActions() {
        val actions = listOf(NotifAction("Mute chat", null), NotifAction("Reply", null, isReply = true))
        val s = NotifRules.post(NotifState(), raw("a").copy(isConversation = true, actions = actions), own)
        val snap = s.snapshots.getValue("com.mail").single()
        assertTrue(snap.isConversation)
        assertEquals(actions, snap.actions)
    }
}
