package dev.shinano.launcher.data

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Parcelable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.os.BundleCompat
import dev.shinano.launcher.domain.NotifRules
import dev.shinano.launcher.domain.NotifState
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
    }

    private val ownPackage = context.packageName
    private val events = Channel<Event>(Channel.UNLIMITED)

    private val _state = MutableStateFlow(NotifState())
    val state: StateFlow<NotifState> = _state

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
    fun connected(active: List<StatusBarNotification>) { events.trySend(Event.Connected(active)) }
    fun disconnected() { events.trySend(Event.Disconnected) }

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
            is Event.Remove -> _state.value = NotifRules.remove(_state.value, event.sbn.key, event.sbn.packageName)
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
        val text = NotifRules.pickText(
            bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            latestMessage = latestMessage(extras),
        )
        return RawNotif(
            key = key,
            packageName = packageName,
            postedAt = postTime,
            isGroupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            isOngoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0,
            title = title,
            text = text,
            contentIntent = n.contentIntent,
            replyTarget = replyTargetOf(n),
        )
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
    private fun latestMessage(extras: Bundle): Pair<String?, String?>? {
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
