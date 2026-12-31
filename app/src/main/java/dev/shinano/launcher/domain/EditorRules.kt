package dev.shinano.launcher.domain

/** 通知の扱いの区分(SPEC-M18 第4節)。M18 は「確認だけ」なので、どれに判定しても通知には触れない。 */
enum class Lane(val label: String) {
    PASS("Pass"),
    REPLACE("Rewrite"),
    DIGEST("Digest"),
    DROP_LOG("Log only"),
}

/**
 * 判定の理由。
 *
 * @property storeText 件名と本文を控えに残してよいか。ハードルール(機密を含む)と会話は残さない
 */
enum class Reason(val label: String, val storeText: Boolean) {
    PROTECTED_APP("Security or money app", false),
    SENSITIVE_TEXT("Code, money or security message", false),
    HIDDEN_BY_SYSTEM("Content hidden by Android", false),
    URGENT_CATEGORY("Call, alarm, reminder or event", false),
    FULL_SCREEN("Full-screen alert", false),
    CALL_OR_MEDIA("Call or media controls", false),
    PROGRESS("Progress", false),
    BUBBLE("Bubble conversation", false),
    CUSTOM_LAYOUT("Custom layout", false),
    ONGOING("Ongoing", false),
    CONVERSATION("Conversation", false),
    PROMOTION("Looks like a promotion", true),
    GAME("Looks like a game or fan update", true),
    REPEATED("Repeats often", true),
    QUIET("Low importance", true),
    DEFAULT("No rule matched", true),
}

/** 判定の入力。Android の型を持たない(JVM テスト可能)。[allText] は機密の判定に使う、通知中のすべての文字列。 */
data class NotifFacts(
    val packageName: String,
    val title: String? = null,
    val text: String? = null,
    val allText: List<String> = emptyList(),
    val category: String? = null,
    val isOngoing: Boolean = false,
    val isClearable: Boolean = true,
    val hasFullScreenIntent: Boolean = false,
    val isCallOrMedia: Boolean = false,
    val hasProgress: Boolean = false,
    val hasBubble: Boolean = false,
    val hasCustomView: Boolean = false,
    val isConversation: Boolean = false,
    val isSecret: Boolean = false,
    /** `NotificationManager.IMPORTANCE_*`。分からないときは null。 */
    val importance: Int? = null,
)

/**
 * 判定の結果。[lane] は実際に適用する区分(M18 は常に `PASS`)、[candidate] は見直しの画面で提案するだけの区分
 * (SPEC-M18 第4節の ④。自動では適用しない)。
 */
data class Verdict(val lane: Lane, val reason: Reason, val candidate: Lane? = null)

/** ハードルールと、候補の提示(SPEC-M18 第4節)。純粋関数。 */
object EditorRules {
    /** 同じ形の通知が、この件数(今回を含む)に達したら「まとめる」の候補にする。 */
    const val REPEAT_COUNT = 3

    private const val IMPORTANCE_LOW = 2
    private val urgentCategories = setOf("call", "alarm", "reminder", "event")
    private val protectedPackageWords = listOf("bank", "authenticator", "wallet", "paypay", "securities", ".otp")

    private val sensitive = Regex(
        "認証コード|確認コード|認証番号|確認番号|セキュリティコード|ワンタイム|暗証番号|パスワード|パスコード|二段階認証|2段階認証|" +
            "ご利用金額|ご利用のお知らせ|ご利用代金|お支払い|お引き落とし|引落|振込|振り込み|入金|出金|残高|口座|不正利用|不正アクセス|" +
            "ログインがありました|新しいログイン|新しいデバイス|" +
            "verification code|security code|one[- ]time|\\bOTP\\b|passcode|password|\\b2FA\\b|sign[- ]?in|log[- ]?in attempt|" +
            "new device|transaction|account balance",
        RegexOption.IGNORE_CASE,
    )

    /** 「コード: 123456」「code is 1234」のように、コードの語と 4〜8 桁の数字が近いもの。 */
    private val codeWithDigits = Regex(
        "(コード|番号|\\bcode\\b|\\bpin\\b)[^0-9０-９]{0,12}[0-9０-９]{4,8}|[0-9０-９]{4,8}[^0-9０-９]{0,12}(コード|\\bis your\\b.{0,20}\\bcode\\b)",
        RegexOption.IGNORE_CASE,
    )

    private val hiddenBySystem = Regex(
        "sensitive notification content hidden|通知の内容は非表示|機密性の高い通知",
        RegexOption.IGNORE_CASE,
    )

    private val promotion = Regex("セール|クーポン|キャンペーン|[0-9０-９]+\\s*[%％]\\s*(OFF|オフ)|割引|お得|ポイント\\s*[0-9]+倍|\\bsale\\b|\\bcoupon\\b|\\bdeal\\b", RegexOption.IGNORE_CASE)
    private val game = Regex("スタミナ|ログインボーナス|ガチャ|イベント|ライブ配信|配信開始|メンテナンス|\\bstamina\\b|\\blogin bonus\\b", RegexOption.IGNORE_CASE)

    fun isSensitive(texts: List<String>): Boolean = texts.any { sensitive.containsMatchIn(it) || codeWithDigits.containsMatchIn(it) }

    fun isProtectedPackage(packageName: String): Boolean = protectedPackageWords.any { packageName.contains(it, ignoreCase = true) }

    /** 数字・日時・金額を `#` に置き換えた形(重複の判定と、後のパターンルールの単位)。 */
    fun signature(title: String?, text: String?): String =
        "${title.orEmpty()}\n${text.orEmpty()}".replace(Regex("[0-9０-９]+([.,:/][0-9０-９]+)*"), "#").trim()

    /** @param sameRecently 直近 24 時間に控えた、同じアプリ・同じ形の通知の件数(今回を含まない) */
    fun judge(facts: NotifFacts, sameRecently: Int = 0): Verdict {
        hardRule(facts)?.let { return Verdict(Lane.PASS, it) }
        if (facts.isConversation) return Verdict(Lane.PASS, Reason.CONVERSATION)
        val body = "${facts.title.orEmpty()}\n${facts.text.orEmpty()}"
        return when {
            sameRecently + 1 >= REPEAT_COUNT -> Verdict(Lane.PASS, Reason.REPEATED, Lane.DIGEST)
            promotion.containsMatchIn(body) -> Verdict(Lane.PASS, Reason.PROMOTION, Lane.DIGEST)
            game.containsMatchIn(body) -> Verdict(Lane.PASS, Reason.GAME, Lane.REPLACE)
            facts.importance != null && facts.importance <= IMPORTANCE_LOW -> Verdict(Lane.PASS, Reason.QUIET, Lane.DIGEST)
            else -> Verdict(Lane.PASS, Reason.DEFAULT)
        }
    }

    private fun hardRule(f: NotifFacts): Reason? = when {
        isProtectedPackage(f.packageName) -> Reason.PROTECTED_APP
        isSensitive(f.allText) -> Reason.SENSITIVE_TEXT
        f.isSecret || f.allText.any { hiddenBySystem.containsMatchIn(it) } -> Reason.HIDDEN_BY_SYSTEM
        f.category in urgentCategories -> Reason.URGENT_CATEGORY
        f.hasFullScreenIntent -> Reason.FULL_SCREEN
        f.isCallOrMedia -> Reason.CALL_OR_MEDIA
        f.hasProgress -> Reason.PROGRESS
        f.hasBubble -> Reason.BUBBLE
        f.hasCustomView -> Reason.CUSTOM_LAYOUT
        f.isOngoing || !f.isClearable -> Reason.ONGOING
        else -> null
    }
}

/** 控えの 1 件。[title]・[text] は、残してよい理由([Reason.storeText])のときだけ入る。 */
data class NotifRecord(
    val id: Long = 0,
    val key: String,
    val packageName: String,
    val channel: String?,
    val title: String?,
    val text: String?,
    /** 会話の送信者(「この送信者は記録しない」に使う)。 */
    val sender: String?,
    val postedAt: Long,
    val reason: Reason,
    val candidate: Lane?,
    val contentHash: Int,
    val signature: String?,
    val wrong: Boolean = false,
)

object Records {
    /** 控えの保持期間(SPEC-M18 第6節)。 */
    const val KEEP_MS = 14L * 24 * 60 * 60 * 1000
    const val MAX = 2000
    const val REPEAT_WINDOW_MS = 24L * 60 * 60 * 1000

    /** 判定から控えを作る。本文を残さない理由のときは、件名・本文・形を持たない。 */
    fun create(facts: NotifFacts, verdict: Verdict, key: String, channel: String?, postedAt: Long): NotifRecord {
        val store = verdict.reason.storeText
        val conversation = verdict.reason == Reason.CONVERSATION
        return NotifRecord(
            key = key,
            packageName = facts.packageName,
            channel = channel,
            title = facts.title.takeIf { store },
            text = facts.text.takeIf { store },
            sender = facts.title.takeIf { conversation },
            postedAt = postedAt,
            reason = verdict.reason,
            candidate = verdict.candidate,
            contentHash = if (store || conversation) (facts.title to facts.text).hashCode() else 0,
            signature = if (store) EditorRules.signature(facts.title, facts.text) else null,
        )
    }

    /** 同じ key の再投稿で、中身が変わっていなければ、控えを増やさない(進捗や常駐の更新が並ぶのを防ぐ)。 */
    fun isSameAsLast(last: NotifRecord?, next: NotifRecord): Boolean =
        last != null && last.contentHash == next.contentHash &&
            (last.reason == next.reason || (last.reason.storeText && next.reason.storeText))
}
