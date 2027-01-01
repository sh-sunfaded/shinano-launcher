package dev.shinano.launcher.minisaki.domain

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * 連続クラッシュ自動無効化(セーフモード)の純粋ロジック(ENG-12 7 / ENG-13)。
 * 起動直後の連続失敗が [MAX_FAILURES] 回に達したら、次回はミニ咲季を自動無効化する。
 */
data class SafeModeStatus(
    val consecutiveFailures: Int = 0,
    val safeModeActive: Boolean = false,
)

object SafeModeLogic {
    const val MAX_FAILURES = 3

    /** 起動開始時に呼ぶ。既にセーフモードか、今回で上限に達すれば起動をスキップすべき。 */
    fun onStartAttempt(current: SafeModeStatus): Pair<SafeModeStatus, Boolean> {
        if (current.safeModeActive) return current to false
        val nextFailures = current.consecutiveFailures + 1
        if (nextFailures >= MAX_FAILURES) {
            return SafeModeStatus(consecutiveFailures = nextFailures, safeModeActive = true) to false
        }
        return SafeModeStatus(consecutiveFailures = nextFailures, safeModeActive = false) to true
    }

    /** 初回描画後にミニ咲季の初期化が正常完了したらリセットする。 */
    fun onHealthy(): SafeModeStatus = SafeModeStatus(consecutiveFailures = 0, safeModeActive = false)

    /** 初期化・実行中に致命的な例外を捕捉したときに呼ぶ。 */
    fun onCrash(current: SafeModeStatus): SafeModeStatus {
        val nextFailures = current.consecutiveFailures + 1
        return SafeModeStatus(
            consecutiveFailures = nextFailures,
            safeModeActive = current.safeModeActive || nextFailures >= MAX_FAILURES,
        )
    }

    /** 設定画面から手動でセーフモードを解除するときに呼ぶ。 */
    fun reset(): SafeModeStatus = SafeModeStatus(consecutiveFailures = 0, safeModeActive = false)
}

/** SharedPreferences 永続化付きのセーフモード番人(同期 commit でクラッシュ直前にも確実に残す)。 */
class SafeModeGuard(context: Context) {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun status(): SafeModeStatus = SafeModeStatus(
        consecutiveFailures = prefs.getInt(KEY_FAILURES, 0),
        safeModeActive = prefs.getBoolean(KEY_SAFE_MODE, false),
    )

    /** 起動してよいなら true。同期書き込みでクラッシュに備える。 */
    @Synchronized
    fun beginStartup(): Boolean {
        val (next, allow) = SafeModeLogic.onStartAttempt(status())
        save(next)
        return allow
    }

    @Synchronized
    fun markHealthy() {
        save(SafeModeLogic.onHealthy())
    }

    @Synchronized
    fun recordCrash(): SafeModeStatus {
        val next = SafeModeLogic.onCrash(status())
        save(next)
        return next
    }

    @Synchronized
    fun clearSafeMode() {
        save(SafeModeLogic.reset())
    }

    private fun save(s: SafeModeStatus) {
        prefs.edit(commit = true) {
            putInt(KEY_FAILURES, s.consecutiveFailures)
            putBoolean(KEY_SAFE_MODE, s.safeModeActive)
        }
    }

    private companion object {
        const val PREFS_NAME = "mini_saki_safe_mode"
        const val KEY_FAILURES = "failures"
        const val KEY_SAFE_MODE = "safe_mode"
    }
}
