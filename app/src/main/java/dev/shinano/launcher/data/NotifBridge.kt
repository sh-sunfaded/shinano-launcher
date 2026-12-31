package dev.shinano.launcher.data

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.os.BundleCompat
import dev.shinano.launcher.domain.Mirrors
import dev.shinano.launcher.domain.NotifAction
import dev.shinano.launcher.domain.NotifRules
import dev.shinano.launcher.domain.NotifState
import dev.shinano.launcher.domain.OpenedNotifs
import dev.shinano.launcher.domain.RawNotif
import dev.shinano.launcher.domain.ReplyTarget
import dev.shinano.launcher.service.LauncherNotificationListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 通知リスナーと UI をつなぐ(SPEC 6.2)。
 * コールバックは binder スレッドから来るので Channel で受け、単一のコルーチンで処理して状態を更新する。
 * 保持するのは最新スナップショットのみ。UI が収集していない間も状態は維持する(加工は ViewModel 側)。
 */
class NotifBridge(private val context: Context, scope: CoroutineScope) {
    private sealed interface Event {
        class Post(val sbn: StatusBarNotification) : Event
        class Remove(val sbn: StatusBarNotification) : Event
        class Connected(val active: List<StatusBarNotification>) : Event
        data object Disconnected : Event
        class SettingChecked(val enabled: Boolean) : Event
        class Dismiss(val key: String) : Event
        class DismissAll(val packageName: String) : Event
        class Opened(val packageName: String, val key: String?) : Event
    }

    private val ownPackage = context.packageName
    private val events = Channel<Event>(Channel.UNLIMITED)

    private val _state = MutableStateFlow(NotifState())
    val state: StateFlow<NotifState> = _state

    /** 接続中のリスナー。通知の消去(NT7・NT8)に使う。切断されたら null。 */
    @Volatile private var service: NotificationListenerService? = null

    private val _listenerEnabled = MutableStateFlow(false)
    val listenerEnabled: StateFlow<Boolean> = _listenerEnabled

    init {
        scope.launch {
            for (event in events) {
                try {
                    handle(event)
                } catch (e: Exception) {
                    // 1 件の通知の取り込み失敗で、以降の処理を止めない。
                    Log.w(TAG, "failed to handle $event", e)
                }
            }
        }
    }

    // --- リスナーからの入口(binder スレッド。Channel に積むだけ) ---
    fun post(sbn: StatusBarNotification) { events.trySend(Event.Post(sbn)) }
    fun remove(sbn: StatusBarNotification) { events.trySend(Event.Remove(sbn)) }
    fun connected(service: NotificationListenerService, active: List<StatusBarNotification>) {
        this.service = service
        events.trySend(Event.Connected(active))
    }
    fun disconnected() {
        service = null
        events.trySend(Event.Disconnected)
    }

    /** NT7: カードの通知 1 件を消す(`cancelNotification`)。消えたことは `onNotificationRemoved` で状態に反映される。 */
    fun dismiss(key: String) { events.trySend(Event.Dismiss(key)) }

    fun isMirror(sbn: StatusBarNotification): Boolean = mirroredPackage(sbn) != null

    private fun mirroredPackage(sbn: StatusBarNotification): String? = Mirrors.originPackage(sbn.packageName, sbn.id, sbn.tag, ownPackage)

    /** ホームで、どのアプリの行に出すか。言い換えた通知は、元のアプリ(SPEC-M18 第3節)。 */
    private fun rowPackage(sbn: StatusBarNotification): String = mirroredPackage(sbn) ?: sbn.packageName

    /**
     * 言い換え・まとめで、元の通知を消す。今出ているものが [sbn] と同じときだけ(判定の間に中身が変わった・消えたときは false)。
     * 子がすべて消えたまとまりの要約も消す。
     */
    fun removeIfCurrent(sbn: StatusBarNotification): Boolean {
        val svc = service ?: return false
        val current = svc.getActiveNotifications(arrayOf(sbn.key))?.firstOrNull() ?: return false
        if (current.postTime != sbn.postTime) return false
        svc.cancelNotification(sbn.key)
        // 要約の後始末の失敗で、「消せなかった」と取り違えない。
        runCatching { removeLoneSummary(current.groupKey, except = sbn.key) }
        return true
    }

    /** まとまりに要約だけが残っていれば消す。 */
    fun removeLoneSummary(groupKey: String, except: String? = null) {
        val svc = service ?: return
        val rest = svc.activeNotifications.orEmpty().filter { it.groupKey == groupKey && it.key != except }
        if (rest.all { it.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 && it.isClearable }) rest.forEach { svc.cancelNotification(it.key) }
    }

    /** NT7・NT8: そのアプリの通知を、グループの要約も含めてすべて消す(消せないもの = ongoing などは残る)。 */
    fun dismissAll(packageName: String) { events.trySend(Event.DismissAll(packageName)) }

    /** 通知を押して開いた([key])、または通知の出ている行からアプリを開いた(null)。`autoCancel` の通知を消す([OpenedNotifs])。 */
    fun opened(packageName: String, key: String?) { events.trySend(Event.Opened(packageName, key)) }

    /**
     * 設定上の通知アクセスの有効状態を再評価する(F10。Home が前面に戻るたびに呼ぶ)。
     * 無効なら古い通知を残さないよう状態もクリアする。
     */
    fun refreshEnabled() {
        events.trySend(Event.SettingChecked(isAccessGranted()))
    }

    private fun isAccessGranted(): Boolean =
        ownPackage in NotificationManagerCompat.getEnabledListenerPackages(context)

    private fun handle(event: Event) {
        when (event) {
            is Event.Post -> _state.value = NotifRules.post(_state.value, event.sbn.toRaw(), ownPackage)
            is Event.Remove -> _state.value = NotifRules.remove(_state.value, event.sbn.key, rowPackage(event.sbn))
            is Event.Connected -> {
                _state.value = NotifRules.replaceAll(event.active.map { it.toRaw() }, ownPackage)
                _listenerEnabled.value = true
            }
            Event.Disconnected -> {
                _state.value = NotifState()
                _listenerEnabled.value = false
                // 通知アクセスがまだ有効なのに切断された場合は再接続を要求する。
                if (isAccessGranted()) {
                    NotificationListenerService.requestRebind(ComponentName(context, LauncherNotificationListener::class.java))
                }
            }
            is Event.Dismiss -> service?.cancelNotification(event.key)
            is Event.DismissAll -> service?.let { svc ->
                val keys = svc.activeNotifications.orEmpty().filter { rowPackage(it) == event.packageName && it.isClearable }.map { it.key }
                if (keys.isNotEmpty()) svc.cancelNotifications(keys.toTypedArray())
            }
            is Event.Opened -> service?.let { svc ->
                val active = svc.activeNotifications.orEmpty().filter { rowPackage(it) == event.packageName }.map {
                    OpenedNotifs.Active(
                        key = it.key,
                        groupKey = it.groupKey,
                        isGroupSummary = it.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
                        autoCancel = it.notification.flags and Notification.FLAG_AUTO_CANCEL != 0,
                        clearable = it.isClearable,
                    )
                }
                val keys = OpenedNotifs.keysToClear(active, event.key)
                if (keys.isNotEmpty()) svc.cancelNotifications(keys.toTypedArray())
            }
            is Event.SettingChecked -> {
                _listenerEnabled.value = event.enabled
                if (!event.enabled) _state.value = NotifState()
            }
        }
        // 本文・件名は記録しない(件数のみ)。
        Log.d(TAG, "state: packages=${_state.value.snapshots.size} bodies=${_state.value.snapshots.values.sumOf { it.size }} active=${_state.value.activeKeys.values.sumOf { it.size }} enabled=${_listenerEnabled.value}")
    }

    /** 6.4 の本文の取り方に沿って、StatusBarNotification から必要な値だけを取り出す。 */
    private fun StatusBarNotification.toRaw(): RawNotif {
        val n = notification
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.takeIf { it.isNotBlank() }
            ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val lines = extras.getString(PersonaNotifier.EXTRA_LINES)?.takeIf { isMirror(this) }
        val text = lines ?: NotifRules.pickText(
            bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            latestMessage = latestMessage(n),
        )
        return RawNotif(
            key = key,
            packageName = rowPackage(this),
            postedAt = if (isMirror(this) && n.`when` > 0) n.`when` else postTime,
            isGroupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            isOngoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0,
            title = title,
            text = text,
            contentIntent = n.contentIntent,
            replyTarget = replyTargetOf(n),
            isConversation = extras.containsKey(Notification.EXTRA_MESSAGES),
            largeIcon = n.getLargeIcon(),
            actions = actionsOf(n),
            original = extras.getString(PersonaNotifier.EXTRA_ORIGINAL)?.takeIf { isMirror(this) },
            isRewritten = isMirror(this),
        )
    }

    /** NT6: カードのボタンにする Action。返信用(自由入力の RemoteInput を持つもの)は `isReply`、それ以外の RemoteInput つきは出さない。 */
    private fun actionsOf(n: Notification): List<NotifAction> {
        val actions = n.actions ?: return emptyList()
        val replyIndex = ReplyTarget.pickIndex(
            actions.map { ReplyTarget.ActionInfo(it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY, it.remoteInputs?.any { r -> r.allowFreeFormInput } == true) },
        )
        return actions.withIndex().mapNotNull { (i, a) ->
            val title = a.title?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            when {
                i == replyIndex -> NotifAction(title, null, isReply = true)
                a.remoteInputs.isNullOrEmpty() -> NotifAction(title, a.actionIntent)
                else -> null
            }
        }
    }

    /** 6.3 の 1: 返信に使う Action を選び、PendingIntent と RemoteInput を [ReplyTarget] にする。 */
    private fun replyTargetOf(n: Notification): ReplyTarget? {
        val actions = n.actions ?: return null
        val infos = actions.map { action ->
            ReplyTarget.ActionInfo(
                isReplySemantic = action.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY,
                hasFreeFormInput = action.remoteInputs?.any { it.allowFreeFormInput } == true,
            )
        }
        val action = ReplyTarget.pickIndex(infos)?.let { actions[it] } ?: return null
        val pendingIntent = action.actionIntent ?: return null
        val inputs = action.remoteInputs ?: return null
        val freeForm = inputs.firstOrNull { it.allowFreeFormInput } ?: return null
        return ReplyTarget(pendingIntent, inputs, freeForm.resultKey)
    }

    /**
     * 6.3 の 2〜3: 入力文字を RemoteInput の結果として積み、通知の PendingIntent を介して OS に送信を委ねる。
     * 送信そのもの(相手アプリでの処理)の成否は分からないので、PendingIntent を送れたかを返す。
     * 入力文字はログに出さない。
     *
     * @return 送れたら true。取り消し済みの PendingIntent などで送れなければ false
     */
    fun sendReply(target: ReplyTarget, text: String): Boolean {
        return try {
            val replyIntent = Intent()
            val results = Bundle().apply { putCharSequence(target.resultKey, text) }
            RemoteInput.addResultsToIntent(target.remoteInputs, replyIntent, results)
            RemoteInput.setResultsSource(replyIntent, RemoteInput.SOURCE_FREE_FORM_INPUT)
            target.actionIntent.send(context, 0, replyIntent)
            true
        } catch (e: PendingIntent.CanceledException) {
            Log.w(TAG, "reply failed: pending intent canceled", e)
            false
        } catch (e: RuntimeException) {
            Log.w(TAG, "reply failed", e)
            false
        }
    }

    /** MessagingStyle(EXTRA_MESSAGES がある)の最新メッセージを (送信者, 本文) で返す。 */
    private fun latestMessage(n: Notification): Pair<String?, String?>? {
        // `getMessagesFromBundleArray` は API 30 から。API 29 は androidx の互換実装で読む。
        if (Build.VERSION.SDK_INT < 30) {
            val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) ?: return null
            val latest = style.messages.maxByOrNull { it.timestamp } ?: return null
            return latest.person?.name?.toString() to latest.text?.toString()
        }
        val extras = n.extras
        val raw = BundleCompat.getParcelableArray(extras, Notification.EXTRA_MESSAGES, Parcelable::class.java)
            ?: return null
        val latest = Notification.MessagingStyle.Message.getMessagesFromBundleArray(raw).maxByOrNull { it.timestamp }
            ?: return null
        val sender = latest.senderPerson?.name?.toString() ?: latest.sender?.toString()
        return sender to latest.text?.toString()
    }

    private companion object {
        const val TAG = "NotifBridge"
    }
}
