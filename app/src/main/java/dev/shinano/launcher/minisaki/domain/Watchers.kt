package dev.shinano.launcher.minisaki.domain

/**
 * M3 見張り機能の純粋ロジック(ENG-15):
 * 1. バッテリー保証アラート
 * 2. VIP 返信漏れ追跡
 * 3. 夜間 DND + VIP 貫通
 */
enum class BatteryAlertKind { NONE, LOW, PRE_SLEEP_OR_DEPART }

object BatteryGuarantee {
    fun evaluate(
        batteryPct: Int,
        charging: Boolean,
        hour: Int,
        upcomingDeparture: Boolean,
        minPct: Int,
        preSleepPct: Int,
    ): BatteryAlertKind {
        if (charging) return BatteryAlertKind.NONE
        val pct = batteryPct.coerceIn(0, 100)
        if (pct <= minPct) return BatteryAlertKind.LOW
        val preSleep = hour in 21..23 || hour == 0
        if ((preSleep || upcomingDeparture) && pct < preSleepPct) return BatteryAlertKind.PRE_SLEEP_OR_DEPART
        return BatteryAlertKind.NONE
    }
}

data class PendingVipReply(
    val key: String,
    val packageName: String,
    val sender: String,
    val receivedAtMs: Long,
    val alerted: Boolean = false,
)

data class VipTrackerState(
    val pending: Map<String, PendingVipReply> = emptyMap(),
)

/** VIP 送信者からの未返信会話を追跡する(通知本文は一切保持しない)。 */
object VipReplyTracker {
    fun isVip(packageName: String, sender: String?, contacts: List<VipContact>): Boolean {
        if (sender.isNullOrBlank()) return false
        return contacts.any { it.packageName == packageName && it.sender.equals(sender.trim(), ignoreCase = true) }
    }

    fun onIncoming(
        state: VipTrackerState,
        key: String,
        packageName: String,
        sender: String?,
        isConversation: Boolean,
        contacts: List<VipContact>,
        nowMs: Long,
    ): VipTrackerState {
        if (!isConversation || sender.isNullOrBlank() || !isVip(packageName, sender, contacts)) return state
        if (key in state.pending) return state
        return state.copy(
            pending = state.pending + (key to PendingVipReply(key, packageName, sender.trim(), nowMs)),
        )
    }

    /** 通知を開いた・消した・該当アプリを起動したら返信済み/確認済みとみなして解除する。 */
    fun onClearedByKey(state: VipTrackerState, key: String): VipTrackerState =
        if (key in state.pending) state.copy(pending = state.pending - key) else state

    fun onAppOpened(state: VipTrackerState, packageName: String): VipTrackerState {
        val next = state.pending.filterValues { it.packageName != packageName }
        return if (next.size == state.pending.size) state else state.copy(pending = next)
    }

    /** 期限超過の未返信 VIP を抽出し、アラート済みフラグを更新する。 */
    fun checkOverdue(
        state: VipTrackerState,
        overdueMinutes: Int,
        nowMs: Long,
    ): Pair<VipTrackerState, List<PendingVipReply>> {
        val thresholdMs = overdueMinutes.coerceAtLeast(1) * 60_000L
        val newlyOverdue = mutableListOf<PendingVipReply>()
        val updated = LinkedHashMap<String, PendingVipReply>(state.pending.size)
        for ((k, item) in state.pending) {
            // 24 時間以上前のものは自然失効させる。
            if (nowMs - item.receivedAtMs > 24L * 60 * 60 * 1000) continue
            if (!item.alerted && nowMs - item.receivedAtMs >= thresholdMs) {
                val marked = item.copy(alerted = true)
                newlyOverdue += marked
                updated[k] = marked
            } else {
                updated[k] = item
            }
        }
        return state.copy(pending = updated) to newlyOverdue
    }
}

/** 夜間 DND + VIP 貫通の判定(ENG-15)。 */
object NightDndRules {
    /**
     * 夜間静穏(DND)中でも VIP 送信者なら貫通を許可する。
     * @return true なら URGENT チャンネルで貫通させる
     */
    fun shouldBypassQuiet(
        nightDndEnabled: Boolean,
        isQuietNow: Boolean,
        packageName: String,
        sender: String?,
        isConversation: Boolean,
        vipContacts: List<VipContact>,
    ): Boolean = nightDndEnabled && isQuietNow && isConversation && VipReplyTracker.isVip(packageName, sender, vipContacts)
}
