package dev.shinano.launcher.domain

import android.app.PendingIntent
import android.app.RemoteInput

/**
 * インライン返信の宛先(SPEC 6.3)。通知の返信 Action の PendingIntent と RemoteInput を保持する。
 * framework の型を持ってよいのは domain ではこの型だけ(6.1)。保持するだけで呼び出しはしない(JVM テスト可能)。
 *
 * @property resultKey 入力文字を積む自由入力可の RemoteInput の resultKey
 */
class ReplyTarget(
    val actionIntent: PendingIntent,
    val remoteInputs: Array<RemoteInput>,
    val resultKey: String,
) {
    /** Action を選ぶための、framework に依存しない要約。 */
    data class ActionInfo(val isReplySemantic: Boolean, val hasFreeFormInput: Boolean)

    companion object {
        /**
         * 返信に使う Action の位置を選ぶ(6.3 の 1)。
         * 文字を送れる(自由入力可の RemoteInput を持つ)Action のうち、`SEMANTIC_ACTION_REPLY` のものを優先し、
         * なければ最初のもの。なければ null(返信不可)。
         */
        fun pickIndex(actions: List<ActionInfo>): Int? {
            val sendable = actions.withIndex().filter { it.value.hasFreeFormInput }
            return (sendable.firstOrNull { it.value.isReplySemantic } ?: sendable.firstOrNull())?.index
        }
    }
}

/** 返信の送信状態(通知の key ごと)。 */
sealed interface ReplyStatus {
    /** 送信できた。[postedAt] はそのときの通知の投稿時刻。 */
    data class Sent(val postedAt: Long) : ReplyStatus

    /** 送れなかった。入力文字は残したまま。 */
    data object Failed : ReplyStatus

    companion object {
        /**
         * 表示に使う実効状態。送信後に通知が更新されて投稿時刻が変わっていたら「送信済み」は解除する
         * (新しいメッセージに返せるようにするため)。
         */
        fun effective(status: ReplyStatus?, currentPostedAt: Long): ReplyStatus? =
            if (status is Sent && status.postedAt != currentPostedAt) null else status
    }
}
