package dev.shinano.launcher.data

import android.app.Notification
import android.content.Context
import android.os.Parcelable
import android.os.SystemClock
import android.provider.Settings.Global
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.content.edit
import androidx.core.os.BundleCompat
import dev.shinano.launcher.domain.DigestSchedule
import dev.shinano.launcher.domain.DigestState
import dev.shinano.launcher.domain.EditorConfig
import dev.shinano.launcher.domain.EditorReport
import dev.shinano.launcher.domain.EditorRules
import dev.shinano.launcher.domain.Expression
import dev.shinano.launcher.domain.Lane
import dev.shinano.launcher.domain.NotifFacts
import dev.shinano.launcher.domain.NotifMode
import dev.shinano.launcher.domain.NotifRecord
import dev.shinano.launcher.domain.NotifRules
import dev.shinano.launcher.domain.PersonaText
import dev.shinano.launcher.domain.Records
import dev.shinano.launcher.domain.SafeSwap
import dev.shinano.launcher.domain.Verdict
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZonedDateTime

/** ホームのペルソナカード(SPEC-M18 M23)。[expression] は、表情を変えないときは null(SPEC-M27)。 */
data class PersonaCardState(val name: String, val line: String, val waiting: Int, val expression: Expression? = null)

/**
 * 通知の編集長(SPEC-M18)。通知を判定して控え、モードが許すときだけ、言い換え・まとめ・記録だけを実行する。
 * 元の通知を消すのは、代わりの通知が出た(または控えに書けた)ことを確認したあとだけ([SafeSwap])。
 * モードがオフなら、通知の中身を読まない。本文はログに出さない。
 */
class NotifEditor(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val configs: EditorConfigRepository,
    private val store: NotifRecordStore,
    private val notifier: PersonaNotifier,
    private val bridge: NotifBridge,
    private val alarm: DigestAlarm,
    private val labelOf: (String) -> String,
    mood: StateFlow<MiniPersona.Shown?>,
    scope: CoroutineScope,
) {
    private sealed interface Event {
        class Posted(val sbn: StatusBarNotification, val importance: Int?, val at: Long) : Event
        class MirrorRemoved(val key: String) : Event
        data object Connected : Event
        class Digest(val done: () -> Unit) : Event
    }

    private val ownPackage = context.packageName
    private val queue = Channel<Event>(Channel.UNLIMITED)
    private val state = context.getSharedPreferences("notif_editor_state", Context.MODE_PRIVATE)

    /** 子の通知を消したまとまり → 消した時刻。あとから届く要約だけが残るのを防ぐ。 */
    private val clearedGroups = HashMap<String, Long>()
    private val clock = MutableStateFlow(ZonedDateTime.now())

    val changes: StateFlow<Int> get() = store.changes

    val card: StateFlow<PersonaCardState?> = combine(configs.config, store.changes.map { store.waiting().size }, clock, mood) { c, waiting, now, mood ->
        if (!c.showCard) return@combine null
        if (mood != null) return@combine PersonaCardState(c.persona.name, mood.text, waiting, mood.expression)
        val greeting = PersonaText.greeting(c.policy?.content?.persona?.greetings.orEmpty(), now.hour, now.toLocalDate())
        PersonaCardState(c.persona.name, greeting ?: "お知らせは、わたしが見ておくわ。", waiting)
    }.flowOn(Dispatchers.IO).stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        scope.launch(Dispatchers.IO) {
            for (event in queue) {
                try {
                    when (event) {
                        is Event.Posted -> judge(event)
                        is Event.MirrorRemoved -> store.markSeen(event.key)
                        Event.Connected -> onConnected()
                        is Event.Digest -> try { deliver() } finally { event.done() }
                    }
                } catch (e: Exception) {
                    // 例外の文に通知の中身が入ることがあるので、種類だけを記録する。
                    Log.w(TAG, "failed: ${event.javaClass.simpleName} ${e.javaClass.simpleName}")
                }
            }
        }
        scope.launch {
            configs.read()
            configs.config.map { it.digestTimes }.distinctUntilChanged().collect(alarm::schedule)
        }
    }

    // ---- 入口(積むだけ) ----

    fun post(sbn: StatusBarNotification, importance: Int?) {
        if (sbn.packageName != ownPackage) queue.trySend(Event.Posted(sbn, importance, SystemClock.elapsedRealtime()))
    }

    /** 鏡像を本人が開いた・消したら、控えを確認済みにする(取り下げ・置き換えは含めない)。 */
    fun removed(sbn: StatusBarNotification, reason: Int) {
        if (reason in userReasons && bridge.isMirror(sbn)) sbn.tag?.let { queue.trySend(Event.MirrorRemoved(it)) }
    }

    fun connected() { queue.trySend(Event.Connected) }

    fun deliverDigest(done: () -> Unit) { queue.trySend(Event.Digest(done)) }

    /** ホームに戻ったとき: ペルソナカードの一言を、今の時間帯のものにする。 */
    fun refreshCard() { clock.value = ZonedDateTime.now() }

    // ---- 判定と実行 ----

    private suspend fun judge(posted: Event.Posted) {
        val sbn = posted.sbn
        val settings = settingsRepository.read()
        // どの出口でも、元の通知が今出ているなら、同じ通知の古い鏡像は残さない。
        if (settings.notifMode == NotifMode.OFF || sbn.packageName in settings.notifProtectedApps) return notifier.withdraw(sbn.key)
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return clearLateSummary(sbn)

        val facts = sbn.toFacts(posted.importance)
        // ミニ咲季へ感知イベントを渡す(通知本文は渡さない)。
        if (dev.shinano.launcher.AppContainer.isInitialized) {
            dev.shinano.launcher.AppContainer.miniSaki.onNotificationPosted(sbn, facts.isConversation, facts.title, store.waiting().size)
        }
        if (facts.isConversation && facts.title != null && senderKey(sbn.packageName, facts.title) in settings.notifProtectedSenders) {
            return notifier.withdraw(sbn.key)
        }
        val config = configs.read()
        val now = System.currentTimeMillis()
        val channel = sbn.notification.channelId
        val same = store.countSame(sbn.packageName, EditorRules.signature(facts.title, facts.text), now - Records.REPEAT_WINDOW_MS)
        val verdict = EditorRules.judge(facts, same, channel, config.rules, config.policyRules)
        val persona = personaChannel(facts, config)
        val execute = settings.notifMode.executes(verdict.lane) && when (verdict.lane) {
            Lane.PASS -> false
            Lane.REPLACE -> notifier.canPost(persona)
            Lane.DIGEST -> notifier.canPost(PersonaNotifier.ChannelId.DIGEST)
            Lane.DROP_LOG -> true
        }
        val record = Records.create(facts, verdict, sbn.key, channel, sbn.postTime)
        val last = store.lastOf(sbn.key)
        // 中身の変わらない再投稿は、控えを増やさない。ただし、消した通知の再投稿は、時間が空いていれば新しい出来事として控える。
        val repeat = last != null && Records.isSameAsLast(last, record) && last.lane == record.lane && last.applied == execute &&
            (!execute || now - last.createdAt < Records.REPOST_WINDOW_MS)

        if (!repeat) store.markSeen(sbn.key)
        val applied = execute && when (verdict.lane) {
            Lane.REPLACE -> replace(posted, facts, verdict, config, persona, repeat)
            else -> store.withRecord(if (repeat) null else record.copy(applied = true, digest = if (verdict.lane == Lane.DIGEST) DigestState.WAITING else DigestState.NONE), now) {
                removeOriginal(sbn)
            }
        }
        if (!(applied && verdict.lane == Lane.REPLACE)) notifier.withdraw(sbn.key)
        if (!repeat && (verdict.lane == Lane.REPLACE || !execute)) {
            store.insert(record.copy(applied = applied), now)
        }
        Log.d(TAG, "judged: package=${record.packageName} lane=${verdict.lane} reason=${verdict.reason} applied=$applied")
    }

    private fun personaChannel(facts: NotifFacts, config: EditorConfig): PersonaNotifier.ChannelId {
        val now = ZonedDateTime.now()
        val isQuiet = DigestSchedule.isSleeping(now.hour * 60 + now.minute, config) || notifier.isDoNotDisturb()
        // M3: 夜間 DND + VIP 貫通(ENG-15)。おやすみ中でも VIP 会話なら URGENT で貫通させる。
        if (isQuiet && dev.shinano.launcher.AppContainer.isInitialized &&
            dev.shinano.launcher.AppContainer.miniSaki.shouldBypassQuietForVip(facts.packageName, facts.title, facts.isConversation, isQuiet)
        ) {
            return PersonaNotifier.ChannelId.URGENT
        }
        return when {
            isQuiet -> PersonaNotifier.ChannelId.SILENT
            PersonaText.isUrgent(facts.title, facts.text) -> PersonaNotifier.ChannelId.URGENT
            else -> PersonaNotifier.ChannelId.NORMAL
        }
    }

    private suspend fun replace(
        posted: Event.Posted, facts: NotifFacts, verdict: Verdict, config: EditorConfig, channel: PersonaNotifier.ChannelId, unchanged: Boolean,
    ): Boolean {
        val sbn = posted.sbn
        return SafeSwap.run(
            post = {
                val variants = config.variantsFor(verdict.rule, facts, sbn.notification.channelId)
                val seed = (facts.title to facts.text).hashCode()
                val label = labelOf(sbn.packageName)
                val rendered = PersonaText.render(facts.title, facts.text, label, config.persona, variants, seed)
                notifier.postMirror(sbn, label, rendered, config.persona, channel, unchanged)
                    .also { Log.d(TAG, "mirror: shown=$it elapsed=${SystemClock.elapsedRealtime() - posted.at}ms") }
            },
            removeOriginal = { removeOriginal(sbn) },
            withdraw = { notifier.withdraw(sbn.key) },
        )
    }

    private fun removeOriginal(sbn: StatusBarNotification): Boolean {
        val removed = bridge.removeIfCurrent(sbn)
        if (removed) {
            val now = SystemClock.elapsedRealtime()
            clearedGroups.values.removeAll { now - it > SUMMARY_WINDOW_MS }
            clearedGroups[sbn.groupKey] = now
        }
        return removed
    }

    private fun clearLateSummary(sbn: StatusBarNotification) {
        val at = clearedGroups[sbn.groupKey] ?: return
        if (SystemClock.elapsedRealtime() - at <= SUMMARY_WINDOW_MS) bridge.removeLoneSummary(sbn.groupKey)
    }

    // ---- ダイジェストと復元 ----

    /** 待っている分を配信する。出せなければ待ちのまま(次の時刻にもう一度。履歴では見られる)。モードによらない(5.1)。 */
    private suspend fun deliver() {
        val config = configs.read()
        val waiting = store.waiting()
        if (waiting.isNotEmpty() && notifier.canPost(PersonaNotifier.ChannelId.DIGEST) &&
            notifier.postDigest(PersonaText.digest(waiting, config.persona, labelOf), config.persona, System.currentTimeMillis())
        ) {
            store.markDelivered(waiting.map { it.id })
        }
        alarm.schedule(config.digestTimes)
    }

    private suspend fun onConnected() {
        val config = configs.read()
        // 電源が切れていて逃した時刻があれば、今配信する。
        val lastSlot = DigestSchedule.last(ZonedDateTime.now(), config.digestTimes)?.toInstant()?.toEpochMilli()
        if (lastSlot != null && store.waiting().any { it.createdAt < lastSlot }) deliver() else alarm.schedule(config.digestTimes)
        restoreAfterReboot(config)
    }

    /** 端末を再起動すると通知はすべて消えるので、まだ見ていない鏡像を控えから出し直す。 */
    private suspend fun restoreAfterReboot(config: EditorConfig) {
        val boot = Global.getInt(context.contentResolver, Global.BOOT_COUNT, 0)
        val known = state.getInt(KEY_BOOT, boot)
        state.edit { putInt(KEY_BOOT, boot) }
        if (boot == known) return
        val active = notifier.activeMirrors()
        store.unseenMirrors(System.currentTimeMillis() - RESTORE_MS, RESTORE_MAX).filter { it.key !in active }.forEach { r ->
            val label = labelOf(r.packageName)
            notifier.restoreMirror(r, label, PersonaText.render(r.title, r.text, label, config.persona, emptyList(), 0), config.persona)
        }
    }

    // ---- 画面から ----

    suspend fun records(): List<NotifRecord> = withContext(Dispatchers.IO) {
        store.prune(System.currentTimeMillis())
        store.all()
    }

    suspend fun report(): EditorReport {
        val hidden = settingsRepository.read().notifProtectedApps
        return EditorReport.create(records().filter { it.packageName !in hidden }, configs.read(), System.currentTimeMillis())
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
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() }.orEmpty()
        // 複数行の通知(InboxStyle)は、消したときに中身を失わないよう、全行を本文とする。
        val text = messages.lastOrNull()
            ?: NotifRules.pickText(string(Notification.EXTRA_BIG_TEXT) ?: lines.joinToString("\n"), string(Notification.EXTRA_TEXT), null)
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
        ) + lines + messages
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
        private const val KEY_BOOT = "boot_count"
        private const val SUMMARY_WINDOW_MS = 10_000L
        private const val RESTORE_MS = 3L * 24 * 60 * 60 * 1000
        private const val RESTORE_MAX = 20

        private val userReasons = setOf(
            NotificationListenerService.REASON_CLICK,
            NotificationListenerService.REASON_CANCEL,
            NotificationListenerService.REASON_CANCEL_ALL,
            NotificationListenerService.REASON_LISTENER_CANCEL,
            NotificationListenerService.REASON_LISTENER_CANCEL_ALL,
        )

        fun senderKey(packageName: String, sender: String): String = "$packageName\n$sender"
    }
}
