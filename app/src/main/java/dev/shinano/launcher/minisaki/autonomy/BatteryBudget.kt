package dev.shinano.launcher.minisaki.autonomy

import kotlinx.serialization.Serializable

/**
 * M11 バッテリー効率の縮退段階(ENG-24)。
 * - NORMAL: 充電中または残量 21% 以上
 * - SAVER: 非充電かつ残量 11〜20% (計測間隔 3 倍・非緊急送信停止・低優先ルーチン保留)
 * - CRITICAL: 非充電かつ残量 10% 以下 (緊急通知/アラート以外すべて停止)
 */
@Serializable
enum class PowerMode(val label: String, val intervalMultiplier: Int) {
    NORMAL("通常", 1),
    SAVER("省電力(20%以下)", 3),
    CRITICAL("緊急のみ(10%以下)", 10);
}

/** 1 日あたりのバッテリー・送信自己実測状態(D0 自己実測・ENG-24)。 */
@Serializable
data class BatteryBudgetState(
    val epochDay: Long = 0L,
    val syncBatchesToday: Int = 0,
    val syncBytesToday: Long = 0L,
    val wakeupsToday: Int = 0,
    val lastSyncMs: Long = 0L,
    val lastTickMs: Long = 0L,
)

data class SyncGateDecision(
    val allowed: Boolean,
    val reason: String,
)

object BatteryEfficiencyGuard {
    const val SAVER_THRESHOLD_PCT = 20
    const val CRITICAL_THRESHOLD_PCT = 10
    const val BASE_TICK_DEBOUNCE_MS = 5L * 60 * 1000
    const val MAX_WAKEUPS_PER_DAY = 48

    fun powerMode(batteryPct: Int, charging: Boolean): PowerMode = when {
        charging -> PowerMode.NORMAL
        batteryPct <= CRITICAL_THRESHOLD_PCT -> PowerMode.CRITICAL
        batteryPct <= SAVER_THRESHOLD_PCT -> PowerMode.SAVER
        else -> PowerMode.NORMAL
    }

    /** 画面 ON 相乗りチェックを実行してよいか(ポーリング廃止・デバウンス＋低電池間隔延長)。 */
    fun shouldRunTick(
        state: BatteryBudgetState,
        mode: PowerMode,
        nowMs: Long,
        isEmergency: Boolean = false,
    ): Boolean {
        if (isEmergency) return true
        if (mode == PowerMode.CRITICAL) return false
        val minGap = BASE_TICK_DEBOUNCE_MS * mode.intervalMultiplier
        return nowMs - state.lastTickMs >= minGap
    }

    /** ルーチンが現在の省電力モードで実行許可されるか。 */
    fun allowsRoutine(mode: PowerMode, priority: Int, isEmergency: Boolean): Boolean = when (mode) {
        PowerMode.NORMAL -> true
        PowerMode.SAVER -> isEmergency || priority >= 80
        PowerMode.CRITICAL -> isEmergency
    }

    /**
     * 送信バッチ許可ゲート(ENG-24: 1 日最大 4 回、充電中＋Wi-Fi 優先、低電池 20% 以下は自動送信停止)。
     * @param manual ユーザーが明示的に「今すぐ更新」を押した場合は条件を緩和する
     */
    fun canSyncBatch(
        state: BatteryBudgetState,
        budget: PlaybookBudget,
        todayEpochDay: Long,
        batteryPct: Int,
        charging: Boolean,
        onWifi: Boolean,
        manual: Boolean = false,
    ): SyncGateDecision {
        if (manual) return SyncGateDecision(true, "手動同期")
        val mode = powerMode(batteryPct, charging)
        if (mode != PowerMode.NORMAL) return SyncGateDecision(false, "${mode.label}のため自動送信を停止中")
        val used = if (state.epochDay == todayEpochDay) state.syncBatchesToday else 0
        if (used >= budget.maxSyncBatchesPerDay) {
            return SyncGateDecision(false, "本日の送信バッチ上限(${budget.maxSyncBatchesPerDay}回)到達")
        }
        // 充電中＋Wi-Fi を最優先。非充電でも Wi-Fi かつバッチ残数に余裕がある日次初回のみ許容。
        if (!onWifi) return SyncGateDecision(false, "Wi-Fi 接続待ち")
        if (!charging && used >= 1) return SyncGateDecision(false, "充電中バッチを待機")
        return SyncGateDecision(true, "条件満たす(Wi-Fi/バッチ内)")
    }

    fun recordSync(state: BatteryBudgetState, todayEpochDay: Long, bytes: Long, nowMs: Long): BatteryBudgetState {
        val base = if (state.epochDay == todayEpochDay) state else BatteryBudgetState(epochDay = todayEpochDay)
        return base.copy(
            syncBatchesToday = base.syncBatchesToday + 1,
            syncBytesToday = base.syncBytesToday + bytes.coerceAtLeast(0L),
            lastSyncMs = nowMs,
        )
    }

    fun recordWakeup(state: BatteryBudgetState, todayEpochDay: Long, nowMs: Long): BatteryBudgetState {
        val base = if (state.epochDay == todayEpochDay) state else BatteryBudgetState(epochDay = todayEpochDay)
        return base.copy(wakeupsToday = base.wakeupsToday + 1, lastTickMs = nowMs)
    }

    /** D0 自己実測から 1 日の増分消費(% 概算)を推定し、予算超過(>= 1.0%)時に縮退提案を返す。 */
    fun estimateDailyDrainPct(wakeups: Int, syncBatches: Int, syncBytesKb: Int): Double {
        // 1 wakeup ≈ 0.008%, 1 sync batch ≈ 0.03%, 100KB ≈ 0.01% の保守的見積もり
        return wakeups * 0.008 + syncBatches * 0.03 + (syncBytesKb / 100.0) * 0.01
    }

    fun checkBudgetExcess(d0: D0Metrics, targetPct: Double = 1.0): String? {
        val est = estimateDailyDrainPct(d0.wakeupCount, d0.syncBatches, d0.syncBytesKb)
        return when {
            est >= targetPct -> "推定消費 ${"%.2f".format(est)}%/日 が予算(${targetPct}%)を超過: 間隔延長と低優先ルーチン降格を推奨"
            d0.wakeupCount > MAX_WAKEUPS_PER_DAY -> "起床回数(${d0.wakeupCount}回/日)が上限を超過: デバウンス延長を推奨"
            else -> null
        }
    }
}

/**
 * 通知リスナーの軽量ハッシュ重複排除(ENG-24: 変化のない再投稿の再処理を防止)。
 */
class NotifDedupCache(private val maxEntries: Int = 128) {
    private val map = LinkedHashMap<String, Int>(maxEntries, 0.75f, true)

    /** 新規または内容変化ありなら true、直前と同一ハッシュなら false。 */
    @Synchronized
    fun shouldProcess(key: String, contentHash: Int): Boolean {
        val prev = map[key]
        if (prev == contentHash) return false
        map[key] = contentHash
        if (map.size > maxEntries) {
            val oldest = map.keys.firstOrNull()
            if (oldest != null) map.remove(oldest)
        }
        return true
    }

    @Synchronized
    fun remove(key: String) {
        map.remove(key)
    }

    @Synchronized
    fun clear() {
        map.clear()
    }
}
