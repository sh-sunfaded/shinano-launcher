package dev.shinano.launcher.minisaki.domain

import java.net.URI

/**
 * 起床/就寝の二条件 AND 判定(ENG-12 2.2・6 / ENG-14)。
 * 誤検知を防ぐため、単発のイベントでは発火せず二条件が時間窓内で揃ったときだけ発火する。
 */
data class WakeSleepState(
    val lastPowerDisconnectedMs: Long? = null,
    val charging: Boolean = false,
    val screenOffSinceMs: Long? = null,
    val sleeping: Boolean = false,
)

enum class WakeSleepSignal { NONE, WAKE_UP, SLEEP }

object WakeSleepDetector {
    /** 充電解除から初回アンロックまでの許容窓(30 分)。 */
    const val WAKE_WINDOW_MS = 30L * 60 * 1000

    /** 充電中＋画面 OFF の継続しきい値(15 分)。 */
    const val SLEEP_SUSTAIN_MS = 15L * 60 * 1000

    fun onPowerChanged(state: WakeSleepState, charging: Boolean, nowMs: Long): WakeSleepState =
        if (charging) {
            state.copy(charging = true, lastPowerDisconnectedMs = null)
        } else {
            state.copy(charging = false, lastPowerDisconnectedMs = nowMs, sleeping = false)
        }

    fun onScreenChanged(state: WakeSleepState, screenOn: Boolean, nowMs: Long): WakeSleepState =
        if (screenOn) {
            state.copy(screenOffSinceMs = null, sleeping = false)
        } else {
            state.copy(screenOffSinceMs = state.screenOffSinceMs ?: nowMs)
        }

    /** アンロック検知: 朝の時間帯(4〜11 時台)かつ充電解除から 30 分以内なら起床。 */
    fun onUserPresent(state: WakeSleepState, hour: Int, nowMs: Long): Pair<WakeSleepState, WakeSleepSignal> {
        val disconnectedAt = state.lastPowerDisconnectedMs
        val isMorning = hour in 4..11
        val withinWindow = disconnectedAt != null && (nowMs - disconnectedAt) in 0..WAKE_WINDOW_MS
        return if (!state.charging && isMorning && withinWindow) {
            state.copy(lastPowerDisconnectedMs = null, screenOffSinceMs = null, sleeping = false) to WakeSleepSignal.WAKE_UP
        } else {
            state.copy(screenOffSinceMs = null, sleeping = false) to WakeSleepSignal.NONE
        }
    }

    /** 定期/遅延チェック: 夜間(20〜4 時台)に充電中かつ画面 OFF が 15 分継続していれば就寝。 */
    fun checkSleep(state: WakeSleepState, hour: Int, nowMs: Long): Pair<WakeSleepState, WakeSleepSignal> {
        if (state.sleeping) return state to WakeSleepSignal.NONE
        val isNight = hour >= 20 || hour <= 4
        val offSince = state.screenOffSinceMs
        val sustained = offSince != null && (nowMs - offSince) >= SLEEP_SUSTAIN_MS
        return if (state.charging && isNight && sustained) {
            state.copy(sleeping = true) to WakeSleepSignal.SLEEP
        } else {
            state to WakeSleepSignal.NONE
        }
    }
}

/** 自宅ネットワーク疎通先の解析結果(Wi-Fi SSID・位置情報権限を使わない代替手段。ENG-12 7)。 */
sealed interface HomeEndpointSpec {
    data class Tcp(val host: String, val port: Int) : HomeEndpointSpec
    data class Http(val url: String) : HomeEndpointSpec
}

object HomeEndpointParser {
    private val hostPortPattern = Regex("^([A-Za-z0-9._-]+)(?::(\\d{1,5}))?$")

    fun parse(raw: String): HomeEndpointSpec? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > 256) return null
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            if (uri.host.isNullOrBlank()) return null
            return HomeEndpointSpec.Http(trimmed)
        }
        val m = hostPortPattern.matchEntire(trimmed) ?: return null
        val host = m.groupValues[1]
        val port = m.groupValues[2].ifEmpty { "80" }.toIntOrNull() ?: return null
        if (port !in 1..65535) return null
        return HomeEndpointSpec.Tcp(host, port)
    }
}

/**
 * 通話終了検知(ENG-14)。
 * 既存の NotificationListenerService に相乗りし、通話通知の出現→消去で通話終了を検知する。
 */
data class CallTrackerState(
    val activeCalls: Map<String, Long> = emptyMap(),
    val lastPromptMs: Long = 0L,
)

object CallEndLogic {
    /** 不在着信・即切りを弾く最小通話時間(5 秒)。 */
    const val MIN_CALL_DURATION_MS = 5_000L
    const val PROMPT_COOLDOWN_MS = 60_000L

    fun onCallPosted(state: CallTrackerState, key: String, nowMs: Long): CallTrackerState {
        if (key in state.activeCalls) return state
        return state.copy(activeCalls = state.activeCalls + (key to nowMs))
    }

    /** 通話通知が消えたとき、クイックキャプチャを出すべきなら true を返す。 */
    fun onCallRemoved(state: CallTrackerState, key: String, nowMs: Long): Pair<CallTrackerState, Boolean> {
        val started = state.activeCalls[key] ?: return state to false
        val remaining = state.activeCalls - key
        val duration = nowMs - started
        val cooledDown = nowMs - state.lastPromptMs >= PROMPT_COOLDOWN_MS
        val shouldPrompt = duration >= MIN_CALL_DURATION_MS && cooledDown
        return CallTrackerState(
            activeCalls = remaining,
            lastPromptMs = if (shouldPrompt) nowMs else state.lastPromptMs,
        ) to shouldPrompt
    }
}

/** スクリーンショット判定・メモ文整形(ENG-14)。 */
object ScreenshotClassifier {
    fun isScreenshot(displayName: String?, relativePath: String?): Boolean {
        val name = displayName.orEmpty().lowercase()
        val path = relativePath.orEmpty().lowercase()
        return path.contains("screenshot") || name.startsWith("screenshot") || name.contains("screen_shot") || name.contains("スクリーンショット")
    }

    fun memoText(displayName: String, note: String = ""): String {
        val extra = note.trim()
        val base = "[スクショ] ${displayName.take(120)}"
        return if (extra.isEmpty()) base else "$base\n$extra"
    }
}

/** 共有ターゲット「咲季に送る」の入力整形(ENG-14)。 */
object ShareCaptureFormatter {
    fun format(subject: String?, text: String?): String {
        val s = subject?.trim().orEmpty()
        val t = text?.trim().orEmpty()
        return when {
            s.isEmpty() -> t
            t.isEmpty() -> s
            t.contains(s) -> t
            else -> "$s\n$t"
        }.take(2000)
    }
}
