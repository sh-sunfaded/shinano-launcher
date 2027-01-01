package dev.shinano.launcher.minisaki.domain

import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.UsageData
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ---- 1. 予定 5 分前プレフライト(ENG-16) ----

data class CalendarEvent(
    val id: Long,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val location: String? = null,
    val allDay: Boolean = false,
)

object PreflightPlanner {
    fun findDueEvent(
        events: List<CalendarEvent>,
        nowMs: Long,
        leadMinutes: Int,
        alreadyNotifiedIds: Set<Long>,
    ): PreflightSummary? {
        val leadMs = leadMinutes.coerceIn(1, 30) * 60_000L
        val candidate = events
            .filter { !it.allDay && it.id !in alreadyNotifiedIds }
            .filter { it.startMs in (nowMs - 60_000L)..(nowMs + leadMs) }
            .minByOrNull { it.startMs }
            ?: return null
        return PreflightSummary(
            eventId = candidate.id,
            title = candidate.title.ifBlank { "予定" },
            startMs = candidate.startMs,
            location = candidate.location?.takeIf { it.isNotBlank() },
            checklist = checklistFor(candidate),
        )
    }

    fun checklistFor(event: CalendarEvent): List<String> {
        val combined = "${event.title} ${event.location.orEmpty()}".lowercase()
        val items = mutableListOf<String>()
        val isOnline = listOf("meet", "zoom", "teams", "webex", "オンライン", "mtg", "ミーティング", "会議").any { combined.contains(it) }
        if (isOnline) {
            items += "イヤホン・マイク確認"
            items += "資料・参加リンク確認"
        } else if (!event.location.isNullOrBlank()) {
            items += "持ち物・交通IC確認"
            items += "現地ルート確認"
        }
        items += "メモの準備"
        return items.take(3)
    }
}

// ---- 2. 出発デッドライン催促(単発測位。ENG-12 8 / ENG-16) ----

enum class DepartureUrgency { NONE, LEAVE_SOON, LEAVE_NOW }

data class DepartureAdvice(
    val eventId: Long,
    val title: String,
    val minutesUntilLeave: Int,
    val urgency: DepartureUrgency,
)

object DeparturePlanner {
    const val PREP_BUFFER_MINUTES = 5
    const val SOON_WINDOW_MINUTES = 15

    /**
     * 予定の開始時刻・推定移動時間から出発デッドラインを算出する。
     * 生座標は保持・送信せず、推定移動分数だけを使う。
     */
    fun evaluate(
        events: List<CalendarEvent>,
        nowMs: Long,
        estimatedTravelMinutes: Int,
        alreadyNotifiedIds: Set<Long>,
    ): DepartureAdvice? {
        val travelMin = estimatedTravelMinutes.coerceIn(5, 180)
        val lookaheadMs = (travelMin + PREP_BUFFER_MINUTES + SOON_WINDOW_MINUTES) * 60_000L
        val target = events
            .filter { !it.allDay && !it.location.isNullOrBlank() && it.id !in alreadyNotifiedIds }
            .filter { it.startMs in nowMs..(nowMs + lookaheadMs) }
            .minByOrNull { it.startMs }
            ?: return null

        val leaveAtMs = target.startMs - (travelMin + PREP_BUFFER_MINUTES) * 60_000L
        val minsLeft = ((leaveAtMs - nowMs) / 60_000.0).roundToInt()
        val urgency = when {
            minsLeft <= 3 -> DepartureUrgency.LEAVE_NOW
            minsLeft <= SOON_WINDOW_MINUTES -> DepartureUrgency.LEAVE_SOON
            else -> DepartureUrgency.NONE
        }
        if (urgency == DepartureUrgency.NONE) return null
        return DepartureAdvice(target.id, target.title.ifBlank { "外出予定" }, minsLeft, urgency)
    }

    /** 2 点の緯度経度から概算移動分数(時速 24 km 想定の公共交通/市街地移動モデル)を算出。 */
    fun estimateTravelMinutes(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double, minMinutes: Int = 10): Int {
        val earthRadiusKm = 6371.0
        val dLat = Math.toRadians(toLat - fromLat)
        val dLon = Math.toRadians(toLon - fromLon)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(fromLat)) * cos(Math.toRadians(toLat)) * sin(dLon / 2) * sin(dLon / 2)
        val distanceKm = earthRadiusKm * 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
        val estimated = (distanceKm / 24.0 * 60.0 + 5.0).roundToInt()
        return estimated.coerceIn(minMinutes, 180)
    }

    /** `35.6812, 139.7671` のような座標表記が location に含まれていれば抽出する。 */
    fun parseCoordinates(location: String?): Pair<Double, Double>? {
        if (location.isNullOrBlank()) return null
        val match = Regex("(-?\\d{1,2}\\.\\d{3,})\\s*,\\s*(-?\\d{1,3}\\.\\d{3,})").find(location) ?: return null
        val lat = match.groupValues[1].toDoubleOrNull() ?: return null
        val lon = match.groupValues[2].toDoubleOrNull() ?: return null
        return if (lat in -90.0..90.0 && lon in -180.0..180.0) lat to lon else null
    }
}

// ---- 3. NFC フェーズ切替(ENG-16) ----

object NfcPhaseRules {
    private val prefixes = listOf("shinano:phase:", "shinano://phase/")

    fun resolve(tagUidHex: String?, ndefPayloads: List<String>, configuredTags: Map<String, FocusPhase>): FocusPhase? {
        for (raw in ndefPayloads) {
            val cleaned = raw.trim()
            for (prefix in prefixes) {
                val idx = cleaned.indexOf(prefix, ignoreCase = true)
                if (idx >= 0) {
                    val key = cleaned.substring(idx + prefix.length).takeWhile { !it.isWhitespace() && it != '/' && it != '?' }
                    FocusPhase.fromKey(key)?.let { return it }
                }
            }
        }
        val uid = tagUidHex?.trim()?.uppercase()
        if (!uid.isNullOrEmpty()) {
            configuredTags[uid]?.let { return it }
        }
        return null
    }
}

// ---- 4. 週の勝負・ストリーク(ENG-16) ----

@Serializable
data class StreakData(
    val earlyWakeDays: Int = 0,
    val earlyWakeLastEpochDay: Long? = null,
    val earlySleepDays: Int = 0,
    val earlySleepLastEpochDay: Long? = null,
    val focusDays: Int = 0,
    val focusLastEpochDay: Long? = null,
    val totalFocusCompleted: Int = 0,
) {
    val bestActiveStreak: Int get() = maxOf(earlyWakeDays, earlySleepDays, focusDays)

    fun toMap(): Map<String, Int> = linkedMapOf(
        "early_wake" to earlyWakeDays,
        "early_sleep" to earlySleepDays,
        "focus" to focusDays,
    )
}

object StreakEngine {
    fun recordEarlyWake(data: StreakData, date: LocalDate): StreakData {
        val (days, last) = bump(data.earlyWakeDays, data.earlyWakeLastEpochDay, date.toEpochDay())
        return data.copy(earlyWakeDays = days, earlyWakeLastEpochDay = last)
    }

    fun recordEarlySleep(data: StreakData, date: LocalDate): StreakData {
        val (days, last) = bump(data.earlySleepDays, data.earlySleepLastEpochDay, date.toEpochDay())
        return data.copy(earlySleepDays = days, earlySleepLastEpochDay = last)
    }

    fun recordFocusCheckIn(data: StreakData, date: LocalDate): StreakData {
        val (days, last) = bump(data.focusDays, data.focusLastEpochDay, date.toEpochDay())
        return data.copy(focusDays = days, focusLastEpochDay = last, totalFocusCompleted = data.totalFocusCompleted + 1)
    }

    private fun bump(currentDays: Int, lastDay: Long?, today: Long): Pair<Int, Long> = when {
        lastDay == null -> 1 to today
        today == lastDay -> currentDays.coerceAtLeast(1) to today
        today == lastDay + 1 -> (currentDays + 1) to today
        today < lastDay -> currentDays to lastDay
        else -> 1 to today
    }
}

// ---- 5. 復習カード(間隔反復・ENG-16) ----

@Serializable
data class ReviewCard(
    val id: String,
    val front: String,
    val back: String,
    val box: Int = 0,
    val nextDueMs: Long = 0L,
    val reviewCount: Int = 0,
)

enum class ReviewGrade { AGAIN, GOOD, EASY }

object ReviewScheduler {
    private val INTERVAL_DAYS = longArrayOf(1, 3, 7, 14, 30, 60)
    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val AGAIN_MS = 10L * 60 * 1000

    fun due(cards: List<ReviewCard>, nowMs: Long): List<ReviewCard> =
        cards.filter { it.nextDueMs <= nowMs }.sortedBy { it.nextDueMs }

    fun grade(card: ReviewCard, grade: ReviewGrade, nowMs: Long): ReviewCard = when (grade) {
        ReviewGrade.AGAIN -> card.copy(box = 0, nextDueMs = nowMs + AGAIN_MS, reviewCount = card.reviewCount + 1)
        ReviewGrade.GOOD -> {
            val nextBox = (card.box + 1).coerceAtMost(INTERVAL_DAYS.lastIndex)
            card.copy(box = nextBox, nextDueMs = nowMs + INTERVAL_DAYS[card.box.coerceIn(0, INTERVAL_DAYS.lastIndex)] * DAY_MS, reviewCount = card.reviewCount + 1)
        }
        ReviewGrade.EASY -> {
            val nextBox = (card.box + 2).coerceAtMost(INTERVAL_DAYS.lastIndex)
            val days = INTERVAL_DAYS[card.box.coerceIn(0, INTERVAL_DAYS.lastIndex)] * 2
            card.copy(box = nextBox, nextDueMs = nowMs + days * DAY_MS, reviewCount = card.reviewCount + 1)
        }
    }

    /** Muse ブリーフィングのカードを取り込む(既存 ID の復習進捗は保持する)。 */
    fun mergeSynced(existing: List<ReviewCard>, incoming: List<ReviewCard>, nowMs: Long): List<ReviewCard> {
        val byId = existing.associateBy { it.id }.toMutableMap()
        for (card in incoming) {
            val cur = byId[card.id]
            byId[card.id] = if (cur == null) {
                card.copy(nextDueMs = if (card.nextDueMs == 0L) nowMs else card.nextDueMs)
            } else {
                cur.copy(front = card.front, back = card.back)
            }
        }
        return byId.values.take(100)
    }
}

// ---- 6. 端末酷使スコア休憩提案(非強制・ENG-16) ----

object OveruseScorer {
    /**
     * 画面連続点灯・アンロック頻度・深夜時間帯・任意アプリ偏りから 0..100 の酷使スコアを算出する。
     * 強制遮断はせず、休憩提案のトリガーにのみ使う。
     */
    fun score(
        continuousScreenMinutes: Int,
        unlocksLastHour: Int,
        hour: Int,
        topAppMinutesLastHour: Int = 0,
    ): Int {
        val screenPts = (continuousScreenMinutes.coerceAtLeast(0) * 60 / 90).coerceAtMost(60)
        val unlockPts = (unlocksLastHour.coerceAtLeast(0) * 20 / 25).coerceAtMost(20)
        val nightPts = if (hour >= 23 || hour <= 4) 15 else 0
        val singleAppPts = if (topAppMinutesLastHour >= 45) 15 else if (topAppMinutesLastHour >= 30) 8 else 0
        return (screenPts + unlockPts + nightPts + singleAppPts).coerceIn(0, 100)
    }
}

// ---- 7. 休眠アプリ監査(ENG-16) ----

data class DormantAppItem(
    val app: AppEntry,
    val lastUsedMs: Long?,
    val unusedDays: Int?,
)

object DormantAppAuditor {
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /**
     * [apps] (`LauncherApps` で列挙したアプリ一覧)から、システム・お気に入り・除外リストを除き、
     * [dormantDays] 日以上使われていない休眠候補を返す。
     */
    fun findDormant(
        apps: List<AppEntry>,
        favorites: Set<String>,
        ignored: Set<String>,
        usage: UsageData,
        systemLastUsedMs: Map<String, Long>,
        nowMs: Long,
        dormantDays: Int = 30,
    ): List<DormantAppItem> {
        val cutoffMs = nowMs - dormantDays.coerceAtLeast(7) * DAY_MS
        return apps
            .asSequence()
            .filter { !it.isSystem && it.packageName !in favorites && it.packageName !in ignored }
            .mapNotNull { app ->
                val launcherLast = maxOf(
                    usage.home[app.packageName]?.at ?: 0L,
                    usage.search[app.packageName]?.at ?: 0L,
                )
                val sysLast = systemLastUsedMs[app.packageName] ?: 0L
                val lastUsed = maxOf(launcherLast, sysLast)
                when {
                    lastUsed == 0L -> DormantAppItem(app, null, null)
                    lastUsed < cutoffMs -> DormantAppItem(app, lastUsed, ((nowMs - lastUsed) / DAY_MS).toInt())
                    else -> null
                }
            }
            .sortedWith(compareBy<DormantAppItem> { it.lastUsedMs ?: Long.MIN_VALUE }.thenBy { it.app.label.lowercase() })
            .toList()
    }
}

/** ライフスタイル状態(ストリーク＋復習カード)の永続化モデル。 */
@Serializable
data class LifestyleSnapshot(
    val streaks: StreakData = StreakData(),
    val reviewCards: List<ReviewCard> = emptyList(),
)

object LifestyleCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    fun encode(snapshot: LifestyleSnapshot): String = json.encodeToString(LifestyleSnapshot.serializer(), snapshot)
    fun decode(text: String?): LifestyleSnapshot =
        if (text.isNullOrBlank()) LifestyleSnapshot() else runCatching { json.decodeFromString(LifestyleSnapshot.serializer(), text) }.getOrDefault(LifestyleSnapshot())
}
