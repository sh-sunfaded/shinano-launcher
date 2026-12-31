package dev.shinano.launcher.domain

import android.app.PendingIntent
import android.graphics.drawable.Icon
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 通知が持つアクションのボタン(SPEC-v0.2 NT6)。[isReply] は返信用の Action(NT9 で `Reply` ボタンになる)。
 * [intent] は framework の型だが、domain には保持だけで呼び出しはしない(JVM テスト可能)。
 */
data class NotifAction(val title: String, val intent: PendingIntent?, val isReply: Boolean = false)

/**
 * 埋め込み通知の 1 件(SPEC 6.6、SPEC-v0.2 NT1〜NT10)。返信可能な Action があれば [replyTarget] を作る。
 * [contentIntent]・[largeIcon] は framework の型だが、domain には保持だけで呼び出しはしない(JVM テスト可能)。
 *
 * @property isConversation 会話形式(MessagingStyle)。ホームの行で本文を最大 3 行にする(NT2)
 * @property largeIcon カードに出す大きい画像(送信者の画像など)。なければアプリのアイコンを使う
 * @property actions カードのボタンにする Action(返信用を含む。NT6)
 * @property original 言い換えた通知の原文(カードに出す)。[isRewritten] は言い換えた通知か(SPEC-M18 第3節)
 */
data class NotifSnapshot(
    val key: String,
    val packageName: String,
    val title: String?,
    val text: String?,
    val postedAt: Long,
    val replyTarget: ReplyTarget? = null,
    val contentIntent: PendingIntent? = null,
    val isConversation: Boolean = false,
    val largeIcon: Icon? = null,
    val actions: List<NotifAction> = emptyList(),
    val original: String? = null,
    val isRewritten: Boolean = false,
)

/** StatusBarNotification から必要な値だけを取り出したもの。取り出しは data 層(NotifBridge)の責務。 */
data class RawNotif(
    val key: String,
    val packageName: String,
    val postedAt: Long,
    val isGroupSummary: Boolean,
    val isOngoing: Boolean,
    val title: String?,
    val text: String?,
    val contentIntent: PendingIntent? = null,
    val replyTarget: ReplyTarget? = null,
    val isConversation: Boolean = false,
    val largeIcon: Icon? = null,
    val actions: List<NotifAction> = emptyList(),
    val original: String? = null,
    val isRewritten: Boolean = false,
)

/**
 * 通知の保持状態。
 * [snapshots]: package → 新しい順の本文付き通知(package あたり最大 10 件、全体で最大 100 件)。
 * [activeKeys]: package → フィルタ後のアクティブ通知 key の集合。件数バッジはこの大きさで数え、
 * 本文の保持上限の影響を受けない(6.4)。
 */
data class NotifState(
    val snapshots: Map<String, List<NotifSnapshot>> = emptyMap(),
    val activeKeys: Map<String, Set<String>> = emptyMap(),
) {
    val countByPackage: Map<String, Int> get() = activeKeys.mapValues { it.value.size }
}

/** 6.4 の取り込み規則。すべて純粋関数。 */
object NotifRules {
    /** 本文を持つ通知の保持上限(package あたり)。カードに出す件数の上限(NT6。10 件)と同じ。v0.3 の 3 件から、本人の指示(M15 の後)で上げた。 */
    const val MAX_PER_PACKAGE = 10
    const val MAX_TOTAL = 100

    /** 対象外(捨てる)の判定: 自アプリ、グループ要約、継続中(メディア再生・FGS)、タイトルも本文も空。 */
    fun accepts(raw: RawNotif, ownPackage: String): Boolean =
        raw.packageName != ownPackage &&
            !raw.isGroupSummary &&
            !raw.isOngoing &&
            !(raw.title.isNullOrBlank() && raw.text.isNullOrBlank())

    /**
     * 本文の取り方: MessagingStyle(最新メッセージがある)なら「送信者: 本文」、
     * そうでなければ BIG_TEXT、なければ TEXT。
     */
    fun pickText(bigText: String?, text: String?, latestMessage: Pair<String?, String?>?): String? {
        if (latestMessage != null) {
            val (sender, body) = latestMessage
            if (!body.isNullOrBlank()) return if (sender.isNullOrBlank()) body else "$sender: $body"
        }
        return bigText?.takeIf { it.isNotBlank() } ?: text
    }

    /**
     * 通知の追加・更新。同一 key は置換し、更新後に対象外になったなら取り除く。
     * 本文は package あたり最新 10 件、全体で 100 件まで(超えたら古いものから捨てる)。
     */
    fun post(state: NotifState, raw: RawNotif, ownPackage: String): NotifState {
        val cleared = remove(state, raw.key, raw.packageName)
        if (!accepts(raw, ownPackage)) return cleared
        val snap = NotifSnapshot(
            key = raw.key,
            packageName = raw.packageName,
            title = raw.title,
            text = raw.text,
            postedAt = raw.postedAt,
            replyTarget = raw.replyTarget,
            contentIntent = raw.contentIntent,
            isConversation = raw.isConversation,
            largeIcon = raw.largeIcon,
            actions = raw.actions,
            original = raw.original,
            isRewritten = raw.isRewritten,
        )

        // 新しい通知を先頭に置いてから投稿時刻の降順に並べる(安定ソートなので同時刻は新着が先)。
        val ofPackage = (listOf(snap) + cleared.snapshots[raw.packageName].orEmpty())
            .sortedByDescending { it.postedAt }
            .take(MAX_PER_PACKAGE)
        val merged = cleared.snapshots + (raw.packageName to ofPackage)

        val all = merged.values.flatten().sortedByDescending { it.postedAt }
        val kept = if (all.size > MAX_TOTAL) all.take(MAX_TOTAL) else all

        return NotifState(
            snapshots = kept.groupBy { it.packageName },
            activeKeys = cleared.activeKeys + (raw.packageName to (cleared.activeKeys[raw.packageName].orEmpty() + raw.key)),
        )
    }

    /** OS 側で通知が消えたとき。本文・件数の両方から取り除く。 */
    fun remove(state: NotifState, key: String, packageName: String): NotifState {
        val remaining = state.snapshots[packageName].orEmpty().filterNot { it.key == key }
        val keys = state.activeKeys[packageName].orEmpty() - key
        return NotifState(
            snapshots = if (remaining.isEmpty()) state.snapshots - packageName else state.snapshots + (packageName to remaining),
            activeKeys = if (keys.isEmpty()) state.activeKeys - packageName else state.activeKeys + (packageName to keys),
        )
    }

    /** `getActiveNotifications` からの初期同期。 */
    fun replaceAll(raws: List<RawNotif>, ownPackage: String): NotifState =
        raws.sortedBy { it.postedAt }.fold(NotifState()) { s, r -> post(s, r, ownPackage) }
}

/** 通知カードの時刻表記。当日は `HH:mm`、それ以外は `M/d HH:mm`(24 時間表記)。 */
object NotifFormat {
    private val timeOnly = DateTimeFormatter.ofPattern("HH:mm")
    private val withDate = DateTimeFormatter.ofPattern("M/d HH:mm")

    fun postedAt(postedAt: Long, now: Long, zone: ZoneId): String {
        val posted = Instant.ofEpochMilli(postedAt).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return if (posted.toLocalDate() == today) timeOnly.format(posted) else withDate.format(posted)
    }

    /**
     * 経過時間の短い形(NT3): 1 分未満は `now`、`30m`、`2h`、24 時間以上は `1d`(待。観察は `21h` まで)。区切りの「 · 」は呼び出し側で付ける。
     */
    fun age(postedAt: Long, now: Long): String {
        val minutes = ((now - postedAt).coerceAtLeast(0L)) / 60_000L
        return when {
            minutes < 1 -> "now"
            minutes < 60 -> "${minutes}m"
            minutes < 24 * 60 -> "${minutes / 60}h"
            else -> "${minutes / (24 * 60)}d"
        }
    }
}

/** NT7: カード内の通知を左右にスワイプして消す距離。観察は「40 dp では戻り 80 dp で消える」(待。暫定は 60 dp)。 */
object NotifSwipe {
    const val DISMISS_DP = 60f

    /** 離した位置が、左右どちらかにしきい値以上なら消す。 */
    fun shouldDismiss(offsetDp: Float): Boolean = kotlin.math.abs(offsetDp) >= DISMISS_DP
}
