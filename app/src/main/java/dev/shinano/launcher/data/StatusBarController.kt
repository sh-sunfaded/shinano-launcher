package dev.shinano.launcher.data

import android.content.Context
import android.util.Log

/**
 * ホームの下スワイプで、通知シェードを開く(SPEC-v0.2 GS3)。`StatusBarManager.expandNotificationsPanel()` を呼ぶ。
 * 権限は `EXPAND_STATUS_BAR`(通常権限。インストール時に自動付与。マニフェストで宣言)。
 * `StatusBarManager` は公開 SDK のクラスではないので、リフレクションで呼ぶ。失敗したら、記録して何もしない。
 */
object StatusBarController {
    private const val TAG = "StatusBarController"

    /** 通知シェードを開く。開けたら true。 */
    fun expandNotifications(context: Context): Boolean = try {
        val service = context.getSystemService("statusbar") ?: error("no statusbar service")
        Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(service)
        true
    } catch (e: Exception) {
        Log.w(TAG, "expandNotificationsPanel failed", e)
        false
    }
}
