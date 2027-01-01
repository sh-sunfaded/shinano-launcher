package dev.shinano.launcher.minisaki.domain

import dev.shinano.launcher.minisaki.autonomy.AutonomyLevel
import dev.shinano.launcher.minisaki.autonomy.EveningInventoryDraft
import dev.shinano.launcher.minisaki.autonomy.MeasurementPolicy
import dev.shinano.launcher.minisaki.autonomy.PowerMode
import dev.shinano.launcher.minisaki.autonomy.RejectionMemory
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 時刻帯(ENG-12 2.1)。起床/就寝状態と時刻から決定的に決める。 */
@Serializable
enum class TimeBand(val label: String) {
    WAKE_UP("起床"),
    MORNING("午前"),
    NOON("昼"),
    AFTERNOON("午後"),
    EVENING("夕方"),
    PRE_SLEEP("就寝前"),
    SLEEPING("就寝中");

    companion object {
        fun fromHour(hour: Int, justWokeUp: Boolean = false, sleeping: Boolean = false): TimeBand = when {
            sleeping -> SLEEPING
            justWokeUp && hour in 4..10 -> WAKE_UP
            hour in 4..9 -> MORNING
            hour in 10..12 -> NOON
            hour in 13..16 -> AFTERNOON
            hour in 17..20 -> EVENING
            hour in 21..23 -> PRE_SLEEP
            else -> SLEEPING
        }
    }
}

/** 自宅か外出か(ENG-12 2.1)。二値のみ。生座標は保持・送信しない。 */
@Serializable
enum class LocationMode(val label: String) {
    UNKNOWN("不明"),
    HOME("自宅"),
    AWAY("外出"),
}

/** 活動フェーズ(ENG-12 2.1 / M4 NFCフェーズ切替)。強制・遮断はせず、表情・台詞・通知レーンに反映する。 */
@Serializable
enum class FocusPhase(val key: String, val label: String) {
    NORMAL("normal", "通常"),
    FOCUS("focus", "集中"),
    COMMUTE("commute", "移動"),
    WIND_DOWN("wind_down", "リラックス"),
    SLEEP("sleep", "就寝");

    companion object {
        fun fromKey(key: String): FocusPhase? = entries.firstOrNull { it.key.equals(key.trim(), ignoreCase = true) }
    }
}

/** 表情差分 8 種(ENG-17)。ファイル名は `expressions/{key}.png`。 */
@Serializable
enum class Expression(val key: String, val label: String) {
    @SerialName("normal") NORMAL("normal", "通常"),
    @SerialName("victory") VICTORY("victory", "勝利"),
    @SerialName("competitive") COMPETITIVE("competitive", "勝負"),
    @SerialName("sleepy") SLEEPY("sleepy", "眠い"),
    @SerialName("shy") SHY("shy", "照れ"),
    @SerialName("smug") SMUG("smug", "ドヤ"),
    @SerialName("frustrated") FRUSTRATED("frustrated", "ぐぬぬ"),
    @SerialName("scold") SCOLD("scold", "叱り");

    companion object {
        fun fromKey(key: String): Expression? = entries.firstOrNull { it.key == key }
    }
}

/** 台詞スロット 13 種(ENG-17)。各スロット 8 本以上。 */
@Serializable
enum class DialogueSlot(val key: String, val label: String) {
    @SerialName("wake_up") WAKE_UP("wake_up", "起床"),
    @SerialName("morning") MORNING("morning", "午前"),
    @SerialName("noon") NOON("noon", "昼"),
    @SerialName("afternoon") AFTERNOON("afternoon", "午後"),
    @SerialName("evening") EVENING("evening", "夕方"),
    @SerialName("sleep") SLEEP("sleep", "就寝"),
    @SerialName("charging") CHARGING("charging", "充電"),
    @SerialName("notif_pile") NOTIF_PILE("notif_pile", "通知の山"),
    @SerialName("focus") FOCUS("focus", "集中"),
    @SerialName("praise") PRAISE("praise", "褒め"),
    @SerialName("gentle_scold") GENTLE_SCOLD("gentle_scold", "優しい叱り"),
    @SerialName("depart") DEPART("depart", "出発"),
    @SerialName("homecoming") HOMECOMING("homecoming", "帰宅");

    companion object {
        fun fromKey(key: String): DialogueSlot? = entries.firstOrNull { it.key == key }
    }
}

/** 本体へのイベント集計に使う種別(ENG-12 4 / M3)。生データは一切含まない。 */
@Serializable
enum class MiniSakiEventType(val code: String) {
    WAKE_UP("WAKE_UP"),
    SLEEP("SLEEP"),
    HOMECOMING("HOMECOMING"),
    DEPARTURE("DEPARTURE"),
    NOTIF_PILE("NOTIF_PILE"),
    BATTERY_LOW("BATTERY_LOW"),
    VIP_OVERDUE("VIP_OVERDUE"),
    CALL_CAPTURE("CALL_CAPTURE"),
    SCREENSHOT_SAVED("SCREENSHOT_SAVED"),
    SCREENSHOT_REVIEW("SCREENSHOT_REVIEW"),
    SCREENSHOT_DISMISSED("SCREENSHOT_DISMISSED"),
    SHARE_CAPTURE("SHARE_CAPTURE"),
    PREFLIGHT("PREFLIGHT"),
    DEPARTURE_REMIND("DEPARTURE_REMIND"),
    NFC_PHASE("NFC_PHASE"),
    STREAK_CHECKIN("STREAK_CHECKIN"),
    REVIEW_DONE("REVIEW_DONE"),
    OVERUSE_BREAK("OVERUSE_BREAK"),
    DORMANT_AUDIT("DORMANT_AUDIT"),
}

/** 今日の勝負どころ(最大 3 件。ENG-12 2.1 / M4)。 */
@Serializable
data class FocusGoal(
    val id: String,
    val title: String,
    val done: Boolean = false,
)

/** 状態機械の入力イベント(純粋・決定的)。 */
sealed interface MiniSakiEvent {
    data class ClockTick(val hour: Int) : MiniSakiEvent
    data class ChargingChanged(val charging: Boolean, val batteryPct: Int) : MiniSakiEvent
    data class ScreenChanged(val screenOn: Boolean) : MiniSakiEvent
    data class WakeUpDetected(val hour: Int) : MiniSakiEvent
    data class SleepDetected(val hour: Int) : MiniSakiEvent
    data class LocationChanged(val mode: LocationMode) : MiniSakiEvent
    data class PhaseChanged(val phase: FocusPhase) : MiniSakiEvent
    data class NotifWaitingChanged(val waitingCount: Int, val pileThreshold: Int = 5) : MiniSakiEvent
    data class BatteryAlert(val batteryPct: Int) : MiniSakiEvent
    data class VipOverdue(val count: Int) : MiniSakiEvent
    data class PreflightAlert(val title: String, val minutesUntil: Int) : MiniSakiEvent
    data class DepartureAlert(val title: String, val minutesUntilLeave: Int) : MiniSakiEvent
    data class OveruseAlert(val score: Int) : MiniSakiEvent
    data class Praise(val reason: String = "") : MiniSakiEvent
    data class MarkWrong(val eventType: MiniSakiEventType) : MiniSakiEvent
}

/** 状態機械の純粋な状態(端末が正本。ENG-12 2.1)。 */
data class MiniSakiState(
    val timeBand: TimeBand = TimeBand.MORNING,
    val charging: Boolean = false,
    val batteryPct: Int = 100,
    val screenOn: Boolean = true,
    val locationMode: LocationMode = LocationMode.UNKNOWN,
    val focusPhase: FocusPhase = FocusPhase.NORMAL,
    val waitingNotifs: Int = 0,
    val vipOverdueCount: Int = 0,
    val overuseScore: Int = 0,
    val activeSlot: DialogueSlot = DialogueSlot.MORNING,
    val expression: Expression = Expression.NORMAL,
    val badgeText: String? = null,
    val lastEventType: MiniSakiEventType? = null,
    /** イベント種別ごとのクールダウン解除時刻(epoch millis)。 */
    val cooldownUntil: Map<String, Long> = emptyMap(),
)

data class StateTransition(
    val state: MiniSakiState,
    val slotChanged: Boolean,
    val recordedEvent: MiniSakiEventType? = null,
)

/**
 * ミニ咲季の決定的状態機械(ENG-12 2.1・2.2 / M1)。
 * 反射のみを担当し、判断や外部通信は一切行わない。
 */
object MiniSakiStateMachine {
    const val COOLDOWN_WAKE_MS = 6L * 60 * 60 * 1000
    const val COOLDOWN_SLEEP_MS = 4L * 60 * 60 * 1000
    const val COOLDOWN_LOCATION_MS = 15L * 60 * 1000
    const val COOLDOWN_NOTIF_PILE_MS = 30L * 60 * 1000
    const val COOLDOWN_ALERT_MS = 20L * 60 * 1000
    const val COOLDOWN_CHARGING_MS = 10L * 60 * 1000

    fun reduce(current: MiniSakiState, event: MiniSakiEvent, nowMs: Long): StateTransition {
        val activeCooldowns = current.cooldownUntil.filterValues { it > nowMs }
        fun onCooldown(key: String) = (activeCooldowns[key] ?: 0L) > nowMs
        fun withCooldown(key: String, durationMs: Long) = activeCooldowns + (key to (nowMs + durationMs))

        return when (event) {
            is MiniSakiEvent.ClockTick -> {
                val band = TimeBand.fromHour(
                    hour = event.hour,
                    justWokeUp = current.timeBand == TimeBand.WAKE_UP,
                    sleeping = current.focusPhase == FocusPhase.SLEEP,
                )
                val slot = defaultSlot(band, current.focusPhase, current.waitingNotifs)
                val next = current.copy(
                    timeBand = band,
                    activeSlot = slot,
                    expression = defaultExpression(slot),
                    cooldownUntil = activeCooldowns,
                )
                StateTransition(next, slotChanged = next.activeSlot != current.activeSlot || next.timeBand != current.timeBand)
            }

            is MiniSakiEvent.ChargingChanged -> {
                val becameCharging = event.charging && !current.charging
                val triggerCharging = becameCharging && !onCooldown("charging")
                val slot = if (triggerCharging) DialogueSlot.CHARGING else current.activeSlot
                val next = current.copy(
                    charging = event.charging,
                    batteryPct = event.batteryPct.coerceIn(0, 100),
                    activeSlot = slot,
                    expression = if (triggerCharging) Expression.SMUG else current.expression,
                    cooldownUntil = if (triggerCharging) withCooldown("charging", COOLDOWN_CHARGING_MS) else activeCooldowns,
                )
                StateTransition(next, slotChanged = triggerCharging)
            }

            is MiniSakiEvent.ScreenChanged -> {
                StateTransition(current.copy(screenOn = event.screenOn, cooldownUntil = activeCooldowns), slotChanged = false)
            }

            is MiniSakiEvent.WakeUpDetected -> {
                if (onCooldown("wake_up")) {
                    StateTransition(current.copy(cooldownUntil = activeCooldowns), slotChanged = false)
                } else {
                    val next = current.copy(
                        timeBand = TimeBand.WAKE_UP,
                        focusPhase = if (current.focusPhase == FocusPhase.SLEEP) FocusPhase.NORMAL else current.focusPhase,
                        activeSlot = DialogueSlot.WAKE_UP,
                        expression = Expression.COMPETITIVE,
                        badgeText = "起床検知",
                        lastEventType = MiniSakiEventType.WAKE_UP,
                        cooldownUntil = withCooldown("wake_up", COOLDOWN_WAKE_MS),
                    )
                    StateTransition(next, slotChanged = true, recordedEvent = MiniSakiEventType.WAKE_UP)
                }
            }

            is MiniSakiEvent.SleepDetected -> {
                if (onCooldown("sleep")) {
                    StateTransition(current.copy(cooldownUntil = activeCooldowns), slotChanged = false)
                } else {
                    val next = current.copy(
                        timeBand = TimeBand.SLEEPING,
                        focusPhase = FocusPhase.SLEEP,
                        activeSlot = DialogueSlot.SLEEP,
                        expression = Expression.SLEEPY,
                        badgeText = "おやすみモード",
                        lastEventType = MiniSakiEventType.SLEEP,
                        cooldownUntil = withCooldown("sleep", COOLDOWN_SLEEP_MS),
                    )
                    StateTransition(next, slotChanged = true, recordedEvent = MiniSakiEventType.SLEEP)
                }
            }

            is MiniSakiEvent.LocationChanged -> {
                if (event.mode == current.locationMode || event.mode == LocationMode.UNKNOWN) {
                    StateTransition(current.copy(locationMode = event.mode, cooldownUntil = activeCooldowns), slotChanged = false)
                } else {
                    val key = "loc:${event.mode.name}"
                    if (onCooldown(key)) {
                        StateTransition(current.copy(locationMode = event.mode, cooldownUntil = activeCooldowns), slotChanged = false)
                    } else {
                        val isHome = event.mode == LocationMode.HOME
                        val slot = if (isHome) DialogueSlot.HOMECOMING else DialogueSlot.DEPART
                        val ev = if (isHome) MiniSakiEventType.HOMECOMING else MiniSakiEventType.DEPARTURE
                        val next = current.copy(
                            locationMode = event.mode,
                            activeSlot = slot,
                            expression = if (isHome) Expression.VICTORY else Expression.COMPETITIVE,
                            badgeText = if (isHome) "おかえり" else "外出中",
                            lastEventType = ev,
                            cooldownUntil = withCooldown(key, COOLDOWN_LOCATION_MS),
                        )
                        StateTransition(next, slotChanged = true, recordedEvent = ev)
                    }
                }
            }

            is MiniSakiEvent.PhaseChanged -> {
                val slot = when (event.phase) {
                    FocusPhase.FOCUS -> DialogueSlot.FOCUS
                    FocusPhase.SLEEP -> DialogueSlot.SLEEP
                    FocusPhase.COMMUTE -> DialogueSlot.DEPART
                    FocusPhase.WIND_DOWN -> DialogueSlot.EVENING
                    FocusPhase.NORMAL -> defaultSlot(current.timeBand, FocusPhase.NORMAL, current.waitingNotifs)
                }
                val next = current.copy(
                    focusPhase = event.phase,
                    activeSlot = slot,
                    expression = defaultExpression(slot),
                    badgeText = if (event.phase == FocusPhase.NORMAL) null else "${event.phase.label}フェーズ",
                    lastEventType = MiniSakiEventType.NFC_PHASE,
                    cooldownUntil = activeCooldowns,
                )
                StateTransition(next, slotChanged = true, recordedEvent = MiniSakiEventType.NFC_PHASE)
            }

            is MiniSakiEvent.NotifWaitingChanged -> {
                val pile = event.waitingCount >= event.pileThreshold && !onCooldown("notif_pile")
                val next = current.copy(
                    waitingNotifs = event.waitingCount.coerceAtLeast(0),
                    activeSlot = if (pile) DialogueSlot.NOTIF_PILE else current.activeSlot,
                    expression = if (pile) Expression.FRUSTRATED else current.expression,
                    badgeText = if (pile) "未配信 ${event.waitingCount} 件" else current.badgeText,
                    lastEventType = if (pile) MiniSakiEventType.NOTIF_PILE else current.lastEventType,
                    cooldownUntil = if (pile) withCooldown("notif_pile", COOLDOWN_NOTIF_PILE_MS) else activeCooldowns,
                )
                StateTransition(next, slotChanged = pile, recordedEvent = if (pile) MiniSakiEventType.NOTIF_PILE else null)
            }

            is MiniSakiEvent.BatteryAlert -> {
                if (onCooldown("battery")) {
                    StateTransition(current.copy(batteryPct = event.batteryPct, cooldownUntil = activeCooldowns), slotChanged = false)
                } else {
                    val next = current.copy(
                        batteryPct = event.batteryPct.coerceIn(0, 100),
                        activeSlot = DialogueSlot.GENTLE_SCOLD,
                        expression = Expression.SCOLD,
                        badgeText = "残量 ${event.batteryPct}%・充電推奨",
                        lastEventType = MiniSakiEventType.BATTERY_LOW,
                        cooldownUntil = withCooldown("battery", COOLDOWN_ALERT_MS),
                    )
                    StateTransition(next, slotChanged = true, recordedEvent = MiniSakiEventType.BATTERY_LOW)
                }
            }

            is MiniSakiEvent.VipOverdue -> {
                val trigger = event.count > 0 && !onCooldown("vip")
                val next = current.copy(
                    vipOverdueCount = event.count.coerceAtLeast(0),
                    activeSlot = if (trigger) DialogueSlot.GENTLE_SCOLD else current.activeSlot,
                    expression = if (trigger) Expression.FRUSTRATED else current.expression,
                    badgeText = if (event.count > 0) "VIP 未返信 ${event.count} 件" else null,
                    lastEventType = if (trigger) MiniSakiEventType.VIP_OVERDUE else current.lastEventType,
                    cooldownUntil = if (trigger) withCooldown("vip", COOLDOWN_ALERT_MS) else activeCooldowns,
                )
                StateTransition(next, slotChanged = trigger, recordedEvent = if (trigger) MiniSakiEventType.VIP_OVERDUE else null)
            }

            is MiniSakiEvent.PreflightAlert -> {
                val next = current.copy(
                    activeSlot = DialogueSlot.FOCUS,
                    expression = Expression.COMPETITIVE,
                    badgeText = "${event.minutesUntil}分後: ${event.title.take(18)}",
                    lastEventType = MiniSakiEventType.PREFLIGHT,
                    cooldownUntil = activeCooldowns,
                )
                StateTransition(next, slotChanged = true, recordedEvent = MiniSakiEventType.PREFLIGHT)
            }

            is MiniSakiEvent.DepartureAlert -> {
                val next = current.copy(
                    activeSlot = DialogueSlot.DEPART,
                    expression = Expression.COMPETITIVE,
                    badgeText = if (event.minutesUntilLeave <= 0) "出発時間: ${event.title.take(16)}" else "あと${event.minutesUntilLeave}分で出発",
                    lastEventType = MiniSakiEventType.DEPARTURE_REMIND,
                    cooldownUntil = activeCooldowns,
                )
                StateTransition(next, slotChanged = true, recordedEvent = MiniSakiEventType.DEPARTURE_REMIND)
            }

            is MiniSakiEvent.OveruseAlert -> {
                if (onCooldown("overuse")) {
                    StateTransition(current.copy(overuseScore = event.score, cooldownUntil = activeCooldowns), slotChanged = false)
                } else {
                    val next = current.copy(
                        overuseScore = event.score.coerceIn(0, 100),
                        activeSlot = DialogueSlot.GENTLE_SCOLD,
                        expression = Expression.SLEEPY,
                        badgeText = "酷使スコア ${event.score}・小休止提案",
                        lastEventType = MiniSakiEventType.OVERUSE_BREAK,
                        cooldownUntil = withCooldown("overuse", COOLDOWN_ALERT_MS),
                    )
                    StateTransition(next, slotChanged = true, recordedEvent = MiniSakiEventType.OVERUSE_BREAK)
                }
            }

            is MiniSakiEvent.Praise -> {
                val next = current.copy(
                    activeSlot = DialogueSlot.PRAISE,
                    expression = Expression.VICTORY,
                    badgeText = event.reason.ifBlank { null },
                    lastEventType = MiniSakiEventType.STREAK_CHECKIN,
                    cooldownUntil = activeCooldowns,
                )
                StateTransition(next, slotChanged = true, recordedEvent = MiniSakiEventType.STREAK_CHECKIN)
            }

            is MiniSakiEvent.MarkWrong -> {
                val next = current.copy(
                    expression = Expression.SHY,
                    badgeText = "誤検知を記録しました",
                    cooldownUntil = activeCooldowns,
                )
                StateTransition(next, slotChanged = false)
            }
        }
    }

    fun defaultSlot(band: TimeBand, phase: FocusPhase, waitingNotifs: Int, pileThreshold: Int = 5): DialogueSlot = when {
        phase == FocusPhase.FOCUS -> DialogueSlot.FOCUS
        phase == FocusPhase.SLEEP -> DialogueSlot.SLEEP
        waitingNotifs >= pileThreshold -> DialogueSlot.NOTIF_PILE
        else -> when (band) {
            TimeBand.WAKE_UP -> DialogueSlot.WAKE_UP
            TimeBand.MORNING -> DialogueSlot.MORNING
            TimeBand.NOON -> DialogueSlot.NOON
            TimeBand.AFTERNOON -> DialogueSlot.AFTERNOON
            TimeBand.EVENING -> DialogueSlot.EVENING
            TimeBand.PRE_SLEEP, TimeBand.SLEEPING -> DialogueSlot.SLEEP
        }
    }

    fun defaultExpression(slot: DialogueSlot): Expression = when (slot) {
        DialogueSlot.WAKE_UP -> Expression.COMPETITIVE
        DialogueSlot.MORNING -> Expression.NORMAL
        DialogueSlot.NOON -> Expression.SMUG
        DialogueSlot.AFTERNOON -> Expression.NORMAL
        DialogueSlot.EVENING -> Expression.NORMAL
        DialogueSlot.SLEEP -> Expression.SLEEPY
        DialogueSlot.CHARGING -> Expression.SMUG
        DialogueSlot.NOTIF_PILE -> Expression.FRUSTRATED
        DialogueSlot.FOCUS -> Expression.COMPETITIVE
        DialogueSlot.PRAISE -> Expression.VICTORY
        DialogueSlot.GENTLE_SCOLD -> Expression.SCOLD
        DialogueSlot.DEPART -> Expression.COMPETITIVE
        DialogueSlot.HOMECOMING -> Expression.VICTORY
    }
}

/** UI に渡す不変スナップショット(ENG-12 7: イミュータブルな StateFlow のみ公開)。 */
data class MiniSakiUiState(
    val enabled: Boolean = false,
    val safeMode: Boolean = false,
    val expression: Expression = Expression.NORMAL,
    val slot: DialogueSlot = DialogueSlot.MORNING,
    val line: String = "",
    val badge: String? = null,
    val focusPhase: FocusPhase = FocusPhase.NORMAL,
    val locationMode: LocationMode = LocationMode.UNKNOWN,
    val timeBand: TimeBand = TimeBand.MORNING,
    val streakDays: Int = 0,
    val focusGoals: List<FocusGoal> = emptyList(),
    val dueReviews: Int = 0,
    val lastEventType: MiniSakiEventType? = null,
    val packVersion: Int = 0,
    val hasPendingPack: Boolean = false,
    val pendingScreenshot: PendingScreenshot? = null,
    val activePreflight: PreflightSummary? = null,
    // M5〜M11 自律化拡張
    val playbookVersion: Int = 0,
    val hasPendingPlaybook: Boolean = false,
    val routineResultLine: String? = null,
    val routineReasonLine: String? = null,
    val pendingA2Count: Int = 0,
    val pendingApprovalCount: Int = 0,
    val urgentApprovalCount: Int = 0,
    val approvalChipLabel: String? = null,
    val vipDraftCount: Int = 0,
    val eveningInventory: EveningInventoryDraft? = null,
    val powerMode: PowerMode = PowerMode.NORMAL,
    val syncBatchesToday: Int = 0,
    val wakeupsToday: Int = 0,
    val estimatedBatteryPct: Double = 0.0,
    val needsMeasurementConsent: Boolean = false,
)

data class PendingScreenshot(
    val uriString: String,
    val displayName: String,
    val capturedAt: Long,
)

data class PreflightSummary(
    val eventId: Long,
    val title: String,
    val startMs: Long,
    val location: String?,
    val checklist: List<String>,
)

/** VIP 送信者(M3: 返信漏れ追跡 & 夜間 DND 貫通)。 */
@Serializable
data class VipContact(
    val packageName: String,
    val sender: String,
)

/** ミニ咲季の設定正本(DataStore に JSON 保存)。 */
@Serializable
data class MiniSakiConfig(
    /** キルスイッチ(M1)。既定オフ。 */
    val enabled: Boolean = false,
    /** M2: 起床/就寝・帰宅/外出トリガー。 */
    val triggersEnabled: Boolean = true,
    /** 自宅ネットワーク判定用の疎通先(例: `192.168.1.1:80` や `http://home.local`)。Wi-Fi SSID・位置情報は使わない。 */
    val homeEndpoint: String = "",
    /** M2: 通話終了直後のクイックキャプチャ案内。 */
    val callEndCaptureEnabled: Boolean = false,
    /** M2: スクショ仕分けバブル。 */
    val screenshotBubbleEnabled: Boolean = false,
    /** M3: バッテリー保証アラート。 */
    val batteryGuaranteeEnabled: Boolean = true,
    val batteryMinPct: Int = 20,
    val batteryPreSleepPct: Int = 40,
    /** M3: VIP 返信漏れ追跡(分)。 */
    val vipTrackingEnabled: Boolean = true,
    val vipOverdueMinutes: Int = 30,
    val vipContacts: List<VipContact> = emptyList(),
    /** M3: 夜間 DND + VIP 貫通。 */
    val nightDndEnabled: Boolean = false,
    /** M4: 予定 5 分前プレフライト & 出発デッドライン催促(単発測位)。 */
    val preflightEnabled: Boolean = false,
    val preflightLeadMinutes: Int = 5,
    val departureAdvisorEnabled: Boolean = false,
    val defaultCommuteMinutes: Int = 30,
    /** M4: NFC タグ ID → フェーズ割り当て。 */
    val nfcTagPhases: Map<String, FocusPhase> = emptyMap(),
    /** M4: 端末酷使スコア休憩提案。 */
    val overuseAlertEnabled: Boolean = true,
    val overuseThreshold: Int = 70,
    /** M4: 休眠アプリ監査の日数しきい値 & 除外リスト。 */
    val dormantDays: Int = 30,
    val dormantIgnoredPackages: Set<String> = emptySet(),
    /** 今日の勝負どころ(最大 3 件)。 */
    val focusGoals: List<FocusGoal> = emptyList(),
    val weeklyChallengeTitle: String = "",
    /** 適用中・前回・承認待ちの台詞パック(ENG-15・ENG-17)。 */
    val appliedPackVersion: Int = 0,
    val appliedPackNote: String = "",
    val previousPackVersion: Int? = null,
    val pendingPackVersion: Int? = null,
    val pendingPackNote: String = "",
    val declinedPacks: Map<Int, String> = emptyMap(),
    // M5〜M11 自律化設定正本
    val appliedPlaybookVersion: Int = 0,
    val appliedPlaybookNote: String = "",
    val previousPlaybookVersion: Int? = null,
    val pendingPlaybookVersion: Int? = null,
    val pendingPlaybookNote: String = "",
    val pendingPlaybookHash: String? = null,
    val routineTrustLevels: Map<String, AutonomyLevel> = emptyMap(),
    val rejectionMemory: RejectionMemory = RejectionMemory(),
    val measurementPolicy: MeasurementPolicy = MeasurementPolicy(),
    val measurementConsentAcked: Boolean = false,
    val pendingMeasurementPolicy: MeasurementPolicy? = null,
    val processedMemoIds: Set<String> = emptySet(),
) {
    fun withDeclinedPack(version: Int, code: String): MiniSakiConfig =
        copy(declinedPacks = (declinedPacks + (version to code)).toSortedMap().entries.toList().takeLast(20).associate { it.key to it.value })
}

object MiniSakiConfigCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    fun encode(config: MiniSakiConfig): String = json.encodeToString(MiniSakiConfig.serializer(), config)
    fun decode(text: String?): MiniSakiConfig =
        if (text.isNullOrBlank()) MiniSakiConfig() else runCatching { json.decodeFromString(MiniSakiConfig.serializer(), text) }.getOrDefault(MiniSakiConfig())
}
