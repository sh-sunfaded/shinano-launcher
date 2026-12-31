package dev.shinano.launcher.data

import android.app.Notification
import android.os.Parcelable
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.os.BundleCompat
import dev.shinano.launcher.domain.EditorRules
import dev.shinano.launcher.domain.NotifFacts
import dev.shinano.launcher.domain.NotifMode
import dev.shinano.launcher.domain.NotifRecord
import dev.shinano.launcher.domain.NotifRules
import dev.shinano.launcher.domain.Records
import dev.shinano.launcher.domain.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 通知の編集長(SPEC-M18)。M18 は「確認だけ」: 判定して控えるだけで、**通知には一切触れない**
 * (このクラスはリスナーを持たないので、消すことができない)。モードがオフなら、通知の中身を読まない。
 * 本文はログに出さない。
 */
class NotifEditor(
    private val ownPackage: String,
    private val settings: StateFlow<Settings>,
    private val settingsRepository: SettingsRepository,
    private val store: NotifRecordStore,
    scope: CoroutineScope,
) {
    private class Posted(val sbn: StatusBarNotification, val importance: Int?)

    private val queue = Channel<Posted>(Channel.UNLIMITED)

    val changes: StateFlow<Int> get() = store.changes

    init {
        scope.launch(Dispatchers.IO) {
            for (posted in queue) {
                try {
                    record(posted)
                } catch (e: Exception) {
                    Log.w(TAG, "failed to judge a notification of ${posted.sbn.packageName}", e)
                }
            }
        }
    }

    /** リスナーから(binder・メインスレッド。積むだけ)。 */
    fun post(sbn: StatusBarNotification, importance: Int?) {
        if (settings.value.notifMode == NotifMode.OFF) return
        queue.trySend(Posted(sbn, importance))
    }

    private fun record(posted: Posted) {
        val sbn = posted.sbn
        val current = settings.value
        if (current.notifMode == NotifMode.OFF) return
        if (sbn.packageName == ownPackage || sbn.packageName in current.notifProtectedApps) return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val facts = sbn.toFacts(posted.importance)
        if (facts.isConversation && facts.title != null && senderKey(sbn.packageName, facts.title) in current.notifProtectedSenders) return

        val now = System.currentTimeMillis()
        val signature = EditorRules.signature(facts.title, facts.text)
        val same = store.countSame(sbn.packageName, signature, now - Records.REPEAT_WINDOW_MS)
        val last = store.lastOf(sbn.key)
        val record = Records.create(facts, EditorRules.judge(facts, same), sbn.key, sbn.notification.channelId, sbn.postTime)
        if (Records.isSameAsLast(last, record)) return
        store.insert(record, now)
        Log.d(TAG, "judged: package=${record.packageName} reason=${record.reason}")
    }

    suspend fun records(): List<NotifRecord> = withContext(Dispatchers.IO) {
        store.prune(System.currentTimeMillis())
        store.all()
    }

    suspend fun setWrong(id: Long, wrong: Boolean) = withContext(Dispatchers.IO) { store.setWrong(id, wrong) }

    suspend fun clear() = withContext(Dispatchers.IO) { store.clear() }

    /** このアプリは記録しない。今ある控えも消す。 */
    suspend fun protectApp(packageName: String) {
        settingsRepository.update { it.copy(notifProtectedApps = it.notifProtectedApps + packageName) }
        withContext(Dispatchers.IO) { store.deletePackage(packageName) }
    }

    /** この会話の相手は記録しない。今ある控えも消す。 */
    suspend fun protectSender(packageName: String, sender: String) {
        settingsRepository.update { it.copy(notifProtectedSenders = it.notifProtectedSenders + senderKey(packageName, sender)) }
        withContext(Dispatchers.IO) { store.deleteSender(packageName, sender) }
    }

    /** 通知から、判定に使う値だけを取り出す。 */
    private fun StatusBarNotification.toFacts(importance: Int?): NotifFacts {
        val n = notification
        val extras = n.extras
        fun string(key: String) = extras.getCharSequence(key)?.toString()
        val messages = BundleCompat.getParcelableArray(extras, Notification.EXTRA_MESSAGES, Parcelable::class.java)
            ?.mapNotNull { (it as? android.os.Bundle)?.getCharSequence("text")?.toString() }
            .orEmpty()
        val title = string(Notification.EXTRA_CONVERSATION_TITLE)?.takeIf { it.isNotBlank() } ?: string(Notification.EXTRA_TITLE)
        val text = messages.lastOrNull()
            ?: NotifRules.pickText(string(Notification.EXTRA_BIG_TEXT), string(Notification.EXTRA_TEXT), null)
        val all = listOfNotNull(
            title,
            string(Notification.EXTRA_TITLE),
            string(Notification.EXTRA_TITLE_BIG),
            string(Notification.EXTRA_TEXT),
            string(Notification.EXTRA_BIG_TEXT),
            string(Notification.EXTRA_SUB_TEXT),
            string(Notification.EXTRA_SUMMARY_TEXT),
            string(Notification.EXTRA_INFO_TEXT),
            n.tickerText?.toString(),
        ) + extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() }.orEmpty() + messages
        val template = string(Notification.EXTRA_TEMPLATE).orEmpty()
        @Suppress("DEPRECATION")
        val customView = n.contentView != null || n.bigContentView != null || n.headsUpContentView != null
        return NotifFacts(
            packageName = packageName,
            title = title,
            text = text,
            allText = all,
            category = n.category,
            isOngoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0,
            isClearable = isClearable,
            hasFullScreenIntent = n.fullScreenIntent != null,
            isCallOrMedia = template.endsWith("CallStyle") || template.endsWith("MediaStyle") ||
                template.endsWith("DecoratedMediaCustomViewStyle") || extras.containsKey(Notification.EXTRA_MEDIA_SESSION),
            hasProgress = n.category == Notification.CATEGORY_PROGRESS || extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0) > 0 ||
                extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false),
            hasBubble = n.bubbleMetadata != null,
            hasCustomView = customView,
            isConversation = extras.containsKey(Notification.EXTRA_MESSAGES),
            isSecret = n.visibility == Notification.VISIBILITY_SECRET,
            importance = importance,
        )
    }

    companion object {
        private const val TAG = "NotifEditor"

        fun senderKey(packageName: String, sender: String): String = "$packageName\n$sender"
    }
}
