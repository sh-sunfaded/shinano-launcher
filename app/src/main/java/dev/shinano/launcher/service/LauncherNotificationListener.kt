package dev.shinano.launcher.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import dev.shinano.launcher.AppContainer

/**
 * 通知アクセスで起動するリスナー。コールバックは binder スレッドから来るため、
 * 処理は NotifBridge の Channel に渡すだけにする。AppContainer は LauncherApp.onCreate で初期化済み。
 */
class LauncherNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        AppContainer.notifBridge.post(sbn)
        val ranking = Ranking()
        val importance = if (currentRanking?.getRanking(sbn.key, ranking) == true) ranking.importance else null
        AppContainer.notifEditor.post(sbn, importance)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap?, reason: Int) {
        AppContainer.notifBridge.remove(sbn)
        AppContainer.notifEditor.removed(sbn, reason)
        if (AppContainer.isInitialized) AppContainer.miniSaki.onNotificationRemoved(sbn)
    }

    override fun onListenerConnected() {
        val active = try {
            activeNotifications?.toList().orEmpty()
        } catch (e: SecurityException) {
            Log.w(TAG, "getActiveNotifications failed", e)
            emptyList()
        }
        AppContainer.notifBridge.connected(this, active)
        AppContainer.notifEditor.connected()
    }

    override fun onListenerDisconnected() {
        AppContainer.notifBridge.disconnected()
    }

    private companion object {
        const val TAG = "NotifListener"
    }
}
