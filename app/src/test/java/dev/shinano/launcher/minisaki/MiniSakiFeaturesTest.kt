package dev.shinano.launcher.minisaki

import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.UsageData
import dev.shinano.launcher.domain.UsageEntry
import dev.shinano.launcher.minisaki.domain.BatteryAlertKind
import dev.shinano.launcher.minisaki.domain.BatteryGuarantee
import dev.shinano.launcher.minisaki.domain.CalendarEvent
import dev.shinano.launcher.minisaki.domain.CallEndLogic
import dev.shinano.launcher.minisaki.domain.CallTrackerState
import dev.shinano.launcher.minisaki.domain.DeparturePlanner
import dev.shinano.launcher.minisaki.domain.DepartureUrgency
import dev.shinano.launcher.minisaki.domain.DormantAppAuditor
import dev.shinano.launcher.minisaki.domain.FocusPhase
import dev.shinano.launcher.minisaki.domain.HomeEndpointParser
import dev.shinano.launcher.minisaki.domain.HomeEndpointSpec
import dev.shinano.launcher.minisaki.domain.NfcPhaseRules
import dev.shinano.launcher.minisaki.domain.NightDndRules
import dev.shinano.launcher.minisaki.domain.OveruseScorer
import dev.shinano.launcher.minisaki.domain.PreflightPlanner
import dev.shinano.launcher.minisaki.domain.ReviewCard
import dev.shinano.launcher.minisaki.domain.ReviewGrade
import dev.shinano.launcher.minisaki.domain.ReviewScheduler
import dev.shinano.launcher.minisaki.domain.ScreenshotClassifier
import dev.shinano.launcher.minisaki.domain.ShareCaptureFormatter
import dev.shinano.launcher.minisaki.domain.StreakData
import dev.shinano.launcher.minisaki.domain.StreakEngine
import dev.shinano.launcher.minisaki.domain.VipContact
import dev.shinano.launcher.minisaki.domain.VipReplyTracker
import dev.shinano.launcher.minisaki.domain.VipTrackerState
import dev.shinano.launcher.minisaki.domain.WakeSleepDetector
import dev.shinano.launcher.minisaki.domain.WakeSleepSignal
import dev.shinano.launcher.minisaki.domain.WakeSleepState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MiniSakiFeaturesTest {
    // ---- M2: 感知と入力 ----

    @Test
    fun wakeSleepRequiresTwoConditionAnd() {
        var ws = WakeSleepState(charging = true)
        val t0 = 1_000_000_000L

        // 充電中のアンロックだけでは起床にならない
        val (_, sig0) = WakeSleepDetector.onUserPresent(ws, hour = 7, nowMs = t0)
        assertEquals(WakeSleepSignal.NONE, sig0)

        // 充電解除 → 10 分後にアンロック → 起床検知
        ws = WakeSleepDetector.onPowerChanged(ws, charging = false, nowMs = t0)
        val (wsWake, sig1) = WakeSleepDetector.onUserPresent(ws, hour = 7, nowMs = t0 + 10 * 60_000L)
        assertEquals(WakeSleepSignal.WAKE_UP, sig1)

        // 充電開始＋画面 OFF 10 分ではまだ就寝ではない、15 分で就寝
        var wsNight = WakeSleepDetector.onPowerChanged(wsWake, charging = true, nowMs = t0 + 3600_000L)
        wsNight = WakeSleepDetector.onScreenChanged(wsNight, screenOn = false, nowMs = t0 + 3600_000L)
        val (_, sleepTooEarly) = WakeSleepDetector.checkSleep(wsNight, hour = 23, nowMs = t0 + 3600_000L + 10 * 60_000L)
        assertEquals(WakeSleepSignal.NONE, sleepTooEarly)
        val (_, sleepOk) = WakeSleepDetector.checkSleep(wsNight, hour = 23, nowMs = t0 + 3600_000L + 15 * 60_000L)
        assertEquals(WakeSleepSignal.SLEEP, sleepOk)
    }

    @Test
    fun homeEndpointParserSupportsTcpAndHttpWithoutLocation() {
        assertEquals(HomeEndpointSpec.Tcp("192.168.1.1", 80), HomeEndpointParser.parse("192.168.1.1"))
        assertEquals(HomeEndpointSpec.Tcp("nas.local", 8080), HomeEndpointParser.parse("nas.local:8080"))
        assertEquals(HomeEndpointSpec.Http("http://home.local/ping"), HomeEndpointParser.parse("http://home.local/ping"))
        assertNull(HomeEndpointParser.parse(""))
        assertNull(HomeEndpointParser.parse("bad host:99999"))
    }

    @Test
    fun callEndDetectorRequiresMinimumDurationAndCooldown() {
        var calls = CallTrackerState()
        val t0 = 5_000_000L
        calls = CallEndLogic.onCallPosted(calls, "call1", t0)
        // 2 秒で切れた場合は出さない
        val (cShort, promptShort) = CallEndLogic.onCallRemoved(calls, "call1", t0 + 2_000L)
        assertFalse(promptShort)

        // 15 秒通話して終了 → 出す
        calls = CallEndLogic.onCallPosted(cShort, "call2", t0 + 10_000L)
        val (cOk, promptOk) = CallEndLogic.onCallRemoved(calls, "call2", t0 + 25_000L)
        assertTrue(promptOk)

        // クールダウン中の連続終了は抑制
        calls = CallEndLogic.onCallPosted(cOk, "call3", t0 + 30_000L)
        val (_, promptCd) = CallEndLogic.onCallRemoved(calls, "call3", t0 + 40_000L)
        assertFalse(promptCd)
    }

    @Test
    fun screenshotAndShareHelpersFormatCleanly() {
        assertTrue(ScreenshotClassifier.isScreenshot("Screenshot_20270101.png", "Pictures/Screenshots/"))
        assertFalse(ScreenshotClassifier.isScreenshot("IMG_001.jpg", "DCIM/Camera/"))
        assertEquals("件名\nhttps://example.com", ShareCaptureFormatter.format("件名", "https://example.com"))
        assertEquals("同じ文", ShareCaptureFormatter.format("同じ文", "同じ文"))
    }

    // ---- M3: 見張り ----

    @Test
    fun batteryGuaranteeEvaluatesLowAndPreSleep() {
        assertEquals(BatteryAlertKind.NONE, BatteryGuarantee.evaluate(10, charging = true, hour = 14, upcomingDeparture = false, minPct = 20, preSleepPct = 40))
        assertEquals(BatteryAlertKind.LOW, BatteryGuarantee.evaluate(18, charging = false, hour = 14, upcomingDeparture = false, minPct = 20, preSleepPct = 40))
        assertEquals(BatteryAlertKind.PRE_SLEEP_OR_DEPART, BatteryGuarantee.evaluate(35, charging = false, hour = 22, upcomingDeparture = false, minPct = 20, preSleepPct = 40))
        assertEquals(BatteryAlertKind.NONE, BatteryGuarantee.evaluate(35, charging = false, hour = 14, upcomingDeparture = false, minPct = 20, preSleepPct = 40))
    }

    @Test
    fun vipTrackerAndNightDndBypass() {
        val vips = listOf(VipContact("jp.naver.line.android", "花海 佑芽"))
        val t0 = 10_000_000L
        var tracker = VipTrackerState()

        tracker = VipReplyTracker.onIncoming(tracker, "k1", "jp.naver.line.android", "花海 佑芽", true, vips, t0)
        tracker = VipReplyTracker.onIncoming(tracker, "k2", "jp.naver.line.android", "一般の人", true, vips, t0)
        assertEquals(1, tracker.pending.size)

        val (after10, due10) = VipReplyTracker.checkOverdue(tracker, 30, t0 + 10 * 60_000L)
        assertTrue(due10.isEmpty())

        val (after35, due35) = VipReplyTracker.checkOverdue(after10, 30, t0 + 35 * 60_000L)
        assertEquals(1, due35.size)
        // 二度目のチェックでは重複通知しない
        val (_, due40) = VipReplyTracker.checkOverdue(after35, 30, t0 + 40 * 60_000L)
        assertTrue(due40.isEmpty())

        // アプリを開いたら解消
        val cleared = VipReplyTracker.onAppOpened(after35, "jp.naver.line.android")
        assertTrue(cleared.pending.isEmpty())

        // 夜間 DND + VIP 貫通
        assertTrue(NightDndRules.shouldBypassQuiet(true, true, "jp.naver.line.android", "花海 佑芽", true, vips))
        assertFalse(NightDndRules.shouldBypassQuiet(true, true, "jp.naver.line.android", "一般の人", true, vips))
        assertFalse(NightDndRules.shouldBypassQuiet(false, true, "jp.naver.line.android", "花海 佑芽", true, vips))
    }

    // ---- M4: 先回りと密着 ----

    @Test
    fun preflightAndDeparturePlannerWorkCorrectly() {
        val now = 2_000_000_000L
        val online = CalendarEvent(1L, "定例オンラインMTG", now + 4 * 60_000L, now + 60 * 60_000L, location = "Google Meet")
        val pf = PreflightPlanner.findDueEvent(listOf(online), now, leadMinutes = 5, alreadyNotifiedIds = emptySet())
        assertNotNull(pf)
        assertTrue(pf!!.checklist.any { it.contains("イヤホン") })
        assertNull(PreflightPlanner.findDueEvent(listOf(online), now, leadMinutes = 5, alreadyNotifiedIds = setOf(1L)))

        val outing = CalendarEvent(2L, "スタジオ集合", now + 40 * 60_000L, now + 100 * 60_000L, location = "35.6812, 139.7671")
        val coords = DeparturePlanner.parseCoordinates(outing.location)
        assertNotNull(coords)
        val travel = DeparturePlanner.estimateTravelMinutes(35.6580, 139.7016, coords!!.first, coords.second)
        assertTrue(travel in 10..60)
        val advice = DeparturePlanner.evaluate(listOf(outing), now, estimatedTravelMinutes = 30, alreadyNotifiedIds = emptySet())
        assertNotNull(advice)
        assertEquals(DepartureUrgency.LEAVE_SOON, advice!!.urgency)
    }

    @Test
    fun nfcPhaseRulesResolveUriTextAndUid() {
        assertEquals(FocusPhase.FOCUS, NfcPhaseRules.resolve(null, listOf("shinano://phase/focus"), emptyMap()))
        assertEquals(FocusPhase.SLEEP, NfcPhaseRules.resolve(null, listOf("shinano:phase:sleep"), emptyMap()))
        assertEquals(FocusPhase.COMMUTE, NfcPhaseRules.resolve("04AABBCC", emptyList(), mapOf("04AABBCC" to FocusPhase.COMMUTE)))
        assertNull(NfcPhaseRules.resolve("UNKNOWN", listOf("hello"), emptyMap()))
    }

    @Test
    fun streakAndReviewSchedulerAndOveruseAndDormantAudit() {
        val d1 = LocalDate.of(2027, 1, 1)
        var st = StreakData()
        st = StreakEngine.recordEarlyWake(st, d1)
        st = StreakEngine.recordEarlyWake(st, d1) // 同日は重複加算しない
        assertEquals(1, st.earlyWakeDays)
        st = StreakEngine.recordEarlyWake(st, d1.plusDays(1))
        assertEquals(2, st.earlyWakeDays)
        st = StreakEngine.recordEarlyWake(st, d1.plusDays(4)) // 連続切れでリセット
        assertEquals(1, st.earlyWakeDays)

        // 復習カード
        val now = 3_000_000_000L
        val card = ReviewCard("c1", "質問", "答え", nextDueMs = now)
        assertEquals(1, ReviewScheduler.due(listOf(card), now).size)
        val graded = ReviewScheduler.grade(card, ReviewGrade.GOOD, now)
        assertEquals(1, graded.box)
        assertTrue(graded.nextDueMs > now)
        val merged = ReviewScheduler.mergeSynced(listOf(graded), listOf(ReviewCard("c1", "質問改", "答え改")), now)
        assertEquals(1, merged.first().box)
        assertEquals("質問改", merged.first().front)

        // 酷使スコア
        val lowScore = OveruseScorer.score(continuousScreenMinutes = 10, unlocksLastHour = 2, hour = 14)
        val highScore = OveruseScorer.score(continuousScreenMinutes = 90, unlocksLastHour = 20, hour = 1, topAppMinutesLastHour = 50)
        assertTrue(lowScore < 30)
        assertTrue(highScore >= 85)

        // 休眠アプリ監査
        val dayMs = 24L * 60 * 60 * 1000
        val apps = listOf(
            AppEntry("com.active.app", "Active", 'A', isSystem = false),
            AppEntry("com.dormant.app", "Dormant", 'D', isSystem = false),
            AppEntry("com.fav.app", "Fav", 'F', isSystem = false),
            AppEntry("com.sys.app", "Sys", 'S', isSystem = true),
        )
        val usage = UsageData(
            home = mapOf(
                "com.active.app" to UsageEntry(score = 5.0, at = now - 2 * dayMs),
                "com.dormant.app" to UsageEntry(score = 1.0, at = now - 45 * dayMs),
            ),
        )
        val dormant = DormantAppAuditor.findDormant(apps, favorites = setOf("com.fav.app"), ignored = emptySet(), usage = usage, systemLastUsedMs = emptyMap(), nowMs = now, dormantDays = 30)
        assertEquals(listOf("com.dormant.app"), dormant.map { it.app.packageName })
    }
}
