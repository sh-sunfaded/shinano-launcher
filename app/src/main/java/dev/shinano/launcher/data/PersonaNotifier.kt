package dev.shinano.launcher.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import dev.shinano.launcher.MainActivity
import dev.shinano.launcher.R
import dev.shinano.launcher.domain.Mirrors
import dev.shinano.launcher.domain.NotifRecord
import dev.shinano.launcher.domain.PersonaSettings
import dev.shinano.launcher.domain.Rendered
import dev.shinano.launcher.settings.SettingsActivity
import kotlinx.coroutines.delay

/** ペルソナの通知を出す(SPEC-M18 M19・M20)。出したあと、自分の通知一覧で確認する(C3)。 */
class PersonaNotifier(private val context: Context, private val avatar: PersonaAvatar) {
    enum class ChannelId(val id: String, val title: String, val importance: Int, val muted: Boolean = false) {
        URGENT("persona_urgent", "重要な通知", NotificationManager.IMPORTANCE_HIGH),

        /** ポップアップは HIGH でしか出ない。元の通知はすぐ消えるので、代わりにこちらが出す。 */
        NORMAL("persona_popup", "通常の通知", NotificationManager.IMPORTANCE_HIGH),
        DIGEST("persona_digest", "まとめて通知", NotificationManager.IMPORTANCE_LOW),

        /** おやすみ時間とサイレントモードの間。音と振動だけを切り、並びは普通の通知と同じにする(元の通知は消えているため)。 */
        SILENT("persona_muted", "サイレント通知", NotificationManager.IMPORTANCE_DEFAULT, muted = true),
    }

    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        manager.createNotificationChannels(
            ChannelId.entries.map { c ->
                NotificationChannel(c.id, c.title, c.importance).apply {
                    if (c.muted) {
                        setSound(null, null)
                        enableVibration(false)
                    }
                }
            },
        )
        OLD_CHANNEL_IDS.forEach(manager::deleteNotificationChannel)
    }

    /** 通知の許可とチャンネルが有効か。切ってあると、投稿しても黙って捨てられる。 */
    fun canPost(channel: ChannelId): Boolean = manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(channel.id).let { it != null && it.importance != NotificationManager.IMPORTANCE_NONE }

    /** おやすみモード(サイレントモード)の間か。 */
    fun isDoNotDisturb(): Boolean =
        manager.currentInterruptionFilter.let { it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN }

    /** 鏡像を出し、出たことを確認できたら true。 */
    suspend fun postMirror(
        sbn: StatusBarNotification, label: String, rendered: Rendered, persona: PersonaSettings, channel: ChannelId, unchanged: Boolean,
    ): Boolean {
        val source = sbn.notification
        val b = mirror(rendered, label, persona, channel)
            .setWhen(if (source.`when` > 0) source.`when` else sbn.postTime)
            .setContentIntent(source.contentIntent)
            .setVisibility(source.visibility)
            .setTimeoutAfter(source.timeoutAfter)
            .setOnlyAlertOnce(Mirrors.updatesQuietly(unchanged, source.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0))
        source.actions.orEmpty().filter { it.actionIntent != null && !it.title.isNullOrBlank() }.take(MAX_ACTIONS).forEach { b.addAction(copy(it)) }
        return post(sbn.key, Mirrors.ID, b)
    }

    /** 端末の再起動で消えた鏡像を、控えから出し直す。元の通知の操作は残っていないので、タップはアプリを開くだけ。 */
    suspend fun restoreMirror(record: NotifRecord, label: String, rendered: Rendered, persona: PersonaSettings): Boolean {
        if (!canPost(ChannelId.SILENT)) return false
        val open = PendingIntent.getActivity(
            context, record.id.toInt(),
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_PACKAGE, record.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return post(record.key, Mirrors.ID, mirror(rendered, label, persona, ChannelId.SILENT).setWhen(record.postedAt).setContentIntent(open))
    }

    /** ダイジェスト。[lines] の 1 行目が見出し。前回の分は残す(tag を変える)。 */
    suspend fun postDigest(lines: List<String>, persona: PersonaSettings, now: Long): Boolean {
        val open = PendingIntent.getActivity(
            context, 0, SettingsActivity.historyIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val style = Notification.BigTextStyle().bigText(lines.joinToString("\n"))
        return post("digest:$now", DIGEST_ID, base(persona, ChannelId.DIGEST).setContentText(lines.first()).setStyle(style).setContentIntent(open))
    }

    /** 今出ている鏡像の、元の通知の key。 */
    fun activeMirrors(): Set<String> = manager.activeNotifications.filter { it.id == Mirrors.ID }.mapNotNullTo(HashSet()) { it.tag }

    fun withdraw(key: String) = manager.cancel(key, Mirrors.ID)

    private fun base(persona: PersonaSettings, channel: ChannelId): Notification.Builder =
        Notification.Builder(context, channel.id)
            .setSmallIcon(R.drawable.ic_persona)
            .setContentTitle(persona.name.take(MAX_TITLE))
            .setShowWhen(true)
            .setAutoCancel(true)
            .setLargeIcon(avatar.image.value?.let(Icon::createWithBitmap))

    private fun mirror(rendered: Rendered, label: String, persona: PersonaSettings, channel: ChannelId): Notification.Builder =
        base(persona, channel)
            .setContentText(rendered.summary)
            .setStyle(Notification.BigTextStyle().bigText(expanded(rendered)))
            .setSubText(label)
            .addExtras(Bundle().apply { putString(EXTRA_LINES, rendered.lines); putString(EXTRA_ORIGINAL, rendered.original) })

    /** 展開したときの本文(要望書 9.2)。件名は太字、併記する原文は少し小さくする。 */
    private fun expanded(rendered: Rendered): CharSequence {
        val m = rendered.message ?: return SpannableStringBuilder(rendered.text).apply {
            rendered.original?.let { append("\n").append("元の通知: $it", RelativeSizeSpan(0.9f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        }
        return SpannableStringBuilder().apply {
            if (m.line.isNotEmpty()) append(m.line)
            if (m.title.isNotEmpty()) {
                if (isNotEmpty()) append("\n")
                append(m.title, StyleSpan(Typeface.BOLD), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (m.body.isNotEmpty()) {
                if (isNotEmpty()) append("\n")
                append(m.body)
            }
        }
    }

    /** アイコンは元アプリの資源を指すことがあるので持ち込まない(返信の入力はそのまま持つ)。 */
    private fun copy(a: Notification.Action): Notification.Action =
        Notification.Action.Builder(null as Icon?, a.title, a.actionIntent)
            .setSemanticAction(a.semanticAction)
            .setAllowGeneratedReplies(a.allowGeneratedReplies)
            .apply {
                a.remoteInputs?.forEach { addRemoteInput(it) }
                if (Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(a.isAuthenticationRequired)
            }
            .build()

    private suspend fun post(tag: String, id: Int, builder: Notification.Builder): Boolean {
        val stamp = System.nanoTime()
        manager.notify(tag, id, builder.addExtras(Bundle().apply { putLong(EXTRA_STAMP, stamp) }).build())
        repeat(CONFIRM_TRIES) {
            if (manager.activeNotifications.any { it.id == id && it.tag == tag && it.notification.extras.getLong(EXTRA_STAMP) == stamp }) return true
            delay(CONFIRM_INTERVAL_MS)
        }
        return false
    }

    companion object {
        /** ホームの行とカードに出す文。 */
        const val EXTRA_LINES = "dev.shinano.launcher.lines"

        /** 併記する原文(ホームのカードで使う)。 */
        const val EXTRA_ORIGINAL = "dev.shinano.launcher.original"

        /** 以前の「サイレント通知」(MIN と LOW)と「通常の通知」(DEFAULT)。重要度はアプリから上げられないので、ID を変えて作り直した。 */
        internal val OLD_CHANNEL_IDS = listOf("persona_silent", "persona_quiet", "persona_normal")
        private const val EXTRA_STAMP = "dev.shinano.launcher.stamp"
        private const val DIGEST_ID = 2
        private const val MAX_ACTIONS = 3
        private const val MAX_TITLE = 60
        private const val CONFIRM_TRIES = 50
        private const val CONFIRM_INTERVAL_MS = 10L
    }
}
