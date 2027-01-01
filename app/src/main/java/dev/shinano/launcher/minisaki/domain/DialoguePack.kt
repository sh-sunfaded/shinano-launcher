package dev.shinano.launcher.minisaki.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import kotlin.random.Random

/** 台詞 1 本(ENG-17: 重み・クールダウン・表情付き)。 */
@Serializable
data class DialogueLine(
    val id: String,
    val text: String,
    val expression: Expression = Expression.NORMAL,
    val weight: Int = 10,
    @SerialName("cooldown_minutes") val cooldownMinutes: Int = 60,
)

/** 台詞パック(ENG-17: schema `mini_saki_pack_v1`、13 スロット × 8 本以上 = 104 本以上)。 */
@Serializable
data class DialoguePack(
    val schema: String = DialoguePackValidator.SCHEMA_V1,
    val version: Int = 1,
    val note: String = "",
    val slots: Map<String, List<DialogueLine>>,
)

/** パックのマニフェスト(ENG-17: `manifest.json`、SHA-256 ハッシュ検証用)。 */
@Serializable
data class PackManifest(
    val schema: String = DialoguePackValidator.SCHEMA_V1,
    val version: Int = 1,
    @SerialName("pack_sha256") val packSha256: String,
    /** 表情キー(`normal` など) → PNG の SHA-256(64 桁 hex)。 */
    val expressions: Map<String, String> = emptyMap(),
)

sealed interface PackCheckResult {
    data class Ok(val pack: DialoguePack, val manifest: PackManifest?) : PackCheckResult
    data class Rejected(val version: Int?, val code: String, val detail: String = "") : PackCheckResult
}

/**
 * 台詞パックのスキーマ検証・上限チェック・ハッシュ検証(ENG-12 7・ENG-17)。
 * 承認時とロード時の両方で呼び、失敗時は内蔵フォールバックへ切り戻す。
 */
object DialoguePackValidator {
    const val SCHEMA_V1 = "mini_saki_pack_v1"
    const val MAX_PACK_BYTES = 512 * 1024
    const val MIN_LINES_PER_SLOT = 8
    const val MAX_LINES_PER_SLOT = 64
    const val MAX_LINE_LENGTH = 140
    const val MAX_NOTE_LENGTH = 500
    const val MAX_WEIGHT = 100
    const val MAX_COOLDOWN_MINUTES = 7 * 24 * 60

    private val strict = Json { ignoreUnknownKeys = false }
    private val idPattern = Regex("^[a-z0-9][a-z0-9._-]{0,63}$")
    private val sha256Pattern = Regex("^[0-9a-f]{64}$")
    private val urlPattern = Regex("https?:|www\\.", RegexOption.IGNORE_CASE)

    const val SHARE_ICON_KEY = "share_icon"

    val requiredSlots: Set<String> = DialogueSlot.entries.mapTo(LinkedHashSet()) { it.key }
    val allowedExpressions: Set<String> = Expression.entries.mapTo(LinkedHashSet()) { it.key }
    /** 表情 8 種 + 任意の共有シート専用アイコン `share_icon`(ENG-29)。 */
    val allowedPackImageKeys: Set<String> = allowedExpressions + SHARE_ICON_KEY

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun sha256Hex(text: String): String = sha256Hex(text.toByteArray(Charsets.UTF_8))

    /**
     * [packJson] と任意の [manifestJson]・[expressionHashes] を厳格検証する。
     * @param expressionHashes 端末がダウンロード・保存した各表情 PNG の実測 SHA-256(ある場合のみ照合)
     */
    fun validate(
        packJson: String,
        manifestJson: String? = null,
        expressionHashes: Map<String, String>? = null,
    ): PackCheckResult {
        val packBytes = packJson.toByteArray(Charsets.UTF_8)
        if (packBytes.size > MAX_PACK_BYTES) return PackCheckResult.Rejected(null, "TOO_LARGE")

        val pack = runCatching { strict.decodeFromString(DialoguePack.serializer(), packJson) }.getOrNull()
            ?: return PackCheckResult.Rejected(null, "INVALID_JSON")

        if (pack.schema != SCHEMA_V1) return PackCheckResult.Rejected(pack.version, "UNKNOWN_SCHEMA")
        if (pack.version < 1) return PackCheckResult.Rejected(pack.version, "INVALID_VERSION")
        if (pack.note.length > MAX_NOTE_LENGTH) return PackCheckResult.Rejected(pack.version, "NOTE_TOO_LONG")

        // スロット集合チェック: 必須 13 スロットすべて存在し、未知スロットを含まない。
        if (pack.slots.keys != requiredSlots) {
            val missing = requiredSlots - pack.slots.keys
            val extra = pack.slots.keys - requiredSlots
            return PackCheckResult.Rejected(pack.version, "INVALID_SLOTS", "missing=$missing extra=$extra")
        }

        val seenIds = HashSet<String>()
        for ((slotKey, lines) in pack.slots) {
            if (lines.size < MIN_LINES_PER_SLOT) {
                return PackCheckResult.Rejected(pack.version, "TOO_FEW_LINES", "$slotKey:${lines.size}")
            }
            if (lines.size > MAX_LINES_PER_SLOT) {
                return PackCheckResult.Rejected(pack.version, "TOO_MANY_LINES", "$slotKey:${lines.size}")
            }
            for (line in lines) {
                if (!idPattern.matches(line.id) || !seenIds.add(line.id)) {
                    return PackCheckResult.Rejected(pack.version, "INVALID_LINE_ID", line.id)
                }
                if (line.text.isBlank() || line.text.length > MAX_LINE_LENGTH || urlPattern.containsMatchIn(line.text)) {
                    return PackCheckResult.Rejected(pack.version, "INVALID_LINE_TEXT", line.id)
                }
                if (line.weight !in 1..MAX_WEIGHT) {
                    return PackCheckResult.Rejected(pack.version, "INVALID_WEIGHT", line.id)
                }
                if (line.cooldownMinutes !in 0..MAX_COOLDOWN_MINUTES) {
                    return PackCheckResult.Rejected(pack.version, "INVALID_COOLDOWN", line.id)
                }
            }
        }

        var manifest: PackManifest? = null
        if (manifestJson != null) {
            manifest = runCatching { strict.decodeFromString(PackManifest.serializer(), manifestJson) }.getOrNull()
                ?: return PackCheckResult.Rejected(pack.version, "INVALID_MANIFEST")
            if (manifest.schema != SCHEMA_V1 || manifest.version != pack.version) {
                return PackCheckResult.Rejected(pack.version, "MANIFEST_MISMATCH")
            }
            if (!sha256Pattern.matches(manifest.packSha256)) {
                return PackCheckResult.Rejected(pack.version, "INVALID_HASH")
            }
            if (sha256Hex(packBytes) != manifest.packSha256) {
                return PackCheckResult.Rejected(pack.version, "PACK_HASH_MISMATCH")
            }
            for ((exprKey, hash) in manifest.expressions) {
                if (exprKey !in allowedPackImageKeys || !sha256Pattern.matches(hash)) {
                    return PackCheckResult.Rejected(pack.version, "INVALID_EXPRESSION_HASH", exprKey)
                }
                if (expressionHashes != null && expressionHashes[exprKey] != hash) {
                    return PackCheckResult.Rejected(pack.version, "EXPRESSION_HASH_MISMATCH", exprKey)
                }
            }
        }

        return PackCheckResult.Ok(pack, manifest)
    }
}

/** 差分承認画面に出すパック変更の要約(ENG-15)。 */
data class DialoguePackDiff(
    val slotKey: String,
    val slotLabel: String,
    val added: Int,
    val removed: Int,
    val changed: Int,
    val sample: String?,
) {
    companion object {
        fun between(old: DialoguePack, next: DialoguePack): List<DialoguePackDiff> =
            DialogueSlot.entries.mapNotNull { slot ->
                val a = old.slots[slot.key].orEmpty().associateBy { it.id }
                val b = next.slots[slot.key].orEmpty().associateBy { it.id }
                val added = b.keys.count { it !in a }
                val removed = a.keys.count { it !in b }
                val changed = b.entries.count { (id, line) -> a[id]?.let { it != line } == true }
                if (added == 0 && removed == 0 && changed == 0) {
                    null
                } else {
                    val sample = b.values.firstOrNull { a[it.id] != it }?.text
                    DialoguePackDiff(slot.key, slot.label, added, removed, changed, sample)
                }
            }
    }
}

/**
 * 重み付きランダム＋クールダウン付き台詞選択(ENG-12 3 / ENG-17)。
 * 同じ台詞の連続・マンネリを防ぐ。
 */
object DialogueSelector {
    /**
     * @param lastUsedMs 台詞 ID → 最後に選んだ時刻(epoch millis)
     */
    fun pick(
        pack: DialoguePack,
        slot: DialogueSlot,
        lastUsedMs: Map<String, Long>,
        nowMs: Long,
        random: Random = Random.Default,
    ): DialogueLine? {
        val lines = pack.slots[slot.key].orEmpty()
        if (lines.isEmpty()) return null
        val eligible = lines.filter { line ->
            val last = lastUsedMs[line.id] ?: return@filter true
            nowMs - last >= line.cooldownMinutes * 60_000L
        }
        val pool = eligible.ifEmpty {
            // すべてクールダウン中なら、最も古く使った候補にフォールバックする。
            val oldest = lines.minOf { lastUsedMs[it.id] ?: Long.MIN_VALUE }
            lines.filter { (lastUsedMs[it.id] ?: Long.MIN_VALUE) == oldest }
        }
        val totalWeight = pool.sumOf { it.weight.coerceAtLeast(1) }
        if (totalWeight <= 0) return pool.first()
        var target = random.nextInt(totalWeight)
        for (line in pool) {
            target -= line.weight.coerceAtLeast(1)
            if (target < 0) return line
        }
        return pool.last()
    }
}

/**
 * 内蔵フォールバック台詞パック v1(ENG-13 / ENG-17)。
 * 13 スロット × 8 本 = 104 本。Muse から同期されたパックが未導入・検証失敗のときに使う。
 */
object BuiltInDialoguePack {
    val pack: DialoguePack by lazy {
        DialoguePack(
            schema = DialoguePackValidator.SCHEMA_V1,
            version = 1,
            note = "内蔵フォールバック台詞パック v1",
            slots = mapOf(
                DialogueSlot.WAKE_UP.key to lines("wake_up", Expression.COMPETITIVE, listOf(
                    "おはよう、プロデューサー！ 今日も先手必勝で行くわよ！" to Expression.COMPETITIVE,
                    "目が覚めたわね。まずは水を飲んでエンジンをかけなさい！" to Expression.NORMAL,
                    "いい朝ね。今日の勝負どころ、一緒に確認しましょう！" to Expression.VICTORY,
                    "起きた瞬間から勝負は始まってるのよ。さあ、準備万端で！" to Expression.SMUG,
                    "ふふ、ちゃんと起きられて偉いわ。今日も完璧にこなすわよ！" to Expression.VICTORY,
                    "おはよう！ まだ少し眠そうね、深呼吸して切り替えなさい！" to Expression.NORMAL,
                    "朝一番のスタートダッシュ、わたしがしっかり見届けるわ！" to Expression.COMPETITIVE,
                    "さあ起きて！ 今日も一番星を取りに行くわよ！" to Expression.SMUG,
                )),
                DialogueSlot.MORNING.key to lines("morning", Expression.NORMAL, listOf(
                    "午前中が一番頭が冴える時間よ。大事なことから片付けましょう！" to Expression.COMPETITIVE,
                    "予定の確認は済んでる？ 抜け漏れがないか見ておくわ。" to Expression.NORMAL,
                    "いいペースね！ その調子で午前の山を越えなさい。" to Expression.VICTORY,
                    "通知はわたしが整理してるから、目の前の仕事に集中していいわよ。" to Expression.SMUG,
                    "姿勢が崩れてない？ 背筋を伸ばしてもうひと踏ん張り！" to Expression.NORMAL,
                    "朝の勢いをそのまま維持するわよ。プロデューサーならできるわ！" to Expression.COMPETITIVE,
                    "水分補給、忘れてないわよね？ 小まめに取りなさい。" to Expression.NORMAL,
                    "よし、午前のリズムは完璧ね。次の一手を打つわよ！" to Expression.SMUG,
                )),
                DialogueSlot.NOON.key to lines("noon", Expression.SMUG, listOf(
                    "お昼よ！ ちゃんと栄養を取らないと、午後まで持たないわよ。" to Expression.NORMAL,
                    "午前おつかれさま。ここで一度リフレッシュしましょう！" to Expression.VICTORY,
                    "ランチは決まった？ しっかり食べて後半戦に備えなさい！" to Expression.SMUG,
                    "ふふ、午前の進み具合はどう？ 午後もこの調子で行くわよ！" to Expression.NORMAL,
                    "目を少し休めなさい。画面ばかり見てちゃダメよ。" to Expression.GENTLE_SCOLD_EXPR,
                    "お昼の区切りね。溜まったお知らせも確認しやすいタイミングよ。" to Expression.NORMAL,
                    "午後一番の予定、頭に入れておくとスムーズに動けるわ。" to Expression.COMPETITIVE,
                    "エネルギー補給も戦略のうちよ。抜かりなくね！" to Expression.SMUG,
                )),
                DialogueSlot.AFTERNOON.key to lines("afternoon", Expression.NORMAL, listOf(
                    "午後の本番よ！ 眠気に負けずに勝負を決めに行くわよ！" to Expression.COMPETITIVE,
                    "少し集中が切れやすい時間帯ね。一度立ち上がって伸びなさい！" to Expression.NORMAL,
                    "いいわね、着実に進んでる。わたしが見てるから安心しなさい！" to Expression.VICTORY,
                    "細かい用事はメモに放り込んで、大事な仕事に集中して！" to Expression.SMUG,
                    "水分と少しの糖分、バランスよく取って後半を乗り切るわよ。" to Expression.NORMAL,
                    "プロデューサー、順調？ 困ったらすぐメモに残しなさいね。" to Expression.NORMAL,
                    "午後の勝負どころ、ここで差をつけるわよ！" to Expression.COMPETITIVE,
                    "焦らなくていいわ。一つずつ確実に仕留めれば勝ちなのよ！" to Expression.SMUG,
                )),
                DialogueSlot.EVENING.key to lines("evening", Expression.NORMAL, listOf(
                    "夕方ね。今日の仕上げと、明日の準備を軽く整えましょう。" to Expression.NORMAL,
                    "今日もおつかれさま！ やり残しがないか一緒に確認するわよ。" to Expression.VICTORY,
                    "そろそろ肩の力を抜きなさい。よく頑張ったわね！" to Expression.SHY,
                    "夕方のまとめ通知、チェックしておくといいわよ。" to Expression.NORMAL,
                    "明日の予定を先に覗いておくと、朝がぐっと楽になるわ。" to Expression.SMUG,
                    "暗くなってきたわね。移動があるなら気をつけて！" to Expression.NORMAL,
                    "今日できたこと、ちゃんと数えて自分を褒めなさいよ。" to Expression.VICTORY,
                    "よし、今日の戦果を整理して、いい夜に繋げましょう！" to Expression.NORMAL,
                )),
                DialogueSlot.SLEEP.key to lines("sleep", Expression.SLEEPY, listOf(
                    "そろそろ休む時間よ。充電も、睡眠も、明日の勝ちに必要よ。" to Expression.SLEEPY,
                    "夜更かしは厳禁！ 明日の自分が困るだけなんだから。" to Expression.SCOLD,
                    "今日もよく頑張ったわね。おやすみ、プロデューサー。" to Expression.SHY,
                    "画面は閉じて目を休めなさい。急ぎの連絡以外は朝まで待たせるわ。" to Expression.SLEEPY,
                    "スマホもちゃんと充電に繋いでね。明日の朝、満タンで迎えましょう。" to Expression.NORMAL,
                    "ふぁ……わたしも少し眠くなってきたわ。早く寝なさいよ。" to Expression.SLEEPY,
                    "明日の勝負は、今夜ぐっすり眠るところから始まるのよ。" to Expression.SMUG,
                    "おやすみなさい。いい夢見て、明日も一番を取りに行くわよ！" to Expression.SLEEPY,
                )),
                DialogueSlot.CHARGING.key to lines("charging", Expression.SMUG, listOf(
                    "充電開始ね！ 抜かりないじゃない、さすがプロデューサー！" to Expression.SMUG,
                    "よし、エネルギー補給完了までの間にちょっと一息つきなさい。" to Expression.NORMAL,
                    "こまめな充電は基本よ。電池切れで慌てるなんて許さないんだから！" to Expression.COMPETITIVE,
                    "充電中ね。ついでに姿勢も整えてリフレッシュしましょう。" to Expression.NORMAL,
                    "ふふ、ちゃんと充電できて偉いわ！ これで安心ね。" to Expression.VICTORY,
                    "バッテリーが回復していくのを見ると、わたしも気分がいいわ。" to Expression.SMUG,
                    "充電してる間に少しスマホから離れて目を休めるのもアリよ。" to Expression.NORMAL,
                    "準備万端はまず電源から！ いい習慣が身についてるわね。" to Expression.VICTORY,
                )),
                DialogueSlot.NOTIF_PILE.key to lines("notif_pile", Expression.FRUSTRATED, listOf(
                    "ちょっと、通知が溜まってきてるわよ！ 区切りのいいところで整理しなさい。" to Expression.FRUSTRATED,
                    "未配信のお知らせが増えてるわ。必要なものだけ先に拾いましょ。" to Expression.NORMAL,
                    "通知の山になってるじゃない！ わたしがまとめてあるから確認して！" to Expression.SCOLD,
                    "お知らせが賑やかね。大事な連絡が埋もれてないか見ておくといいわ。" to Expression.FRUSTRATED,
                    "溜め込みすぎはよくないわよ。一気に見直してスッキリさせましょ！" to Expression.COMPETITIVE,
                    "ふぅ、お知らせが次々来るわね。落ち着いて上から片付けるわよ！" to Expression.FRUSTRATED,
                    "通知が増えてきたわ。急ぎじゃないものはあと回しで大丈夫よ。" to Expression.NORMAL,
                    "わたしが見張ってるから、大事なものは逃さないわ。時間のあるときに見てね。" to Expression.SMUG,
                )),
                DialogueSlot.FOCUS.key to lines("focus", Expression.COMPETITIVE, listOf(
                    "集中モードよ！ 余計な通知はわたしが引き受けるから、全力で行きなさい！" to Expression.COMPETITIVE,
                    "今は勝負の時間ね。目の前のことだけに一点集中よ！" to Expression.COMPETITIVE,
                    "邪魔は入れさせないわ。プロデューサーの本気を見せなさい！" to Expression.SMUG,
                    "静かに、鋭く。この時間が一番の武器になるわ。" to Expression.NORMAL,
                    "集中できてるわね！ そのまま最後まで駆け抜けなさい！" to Expression.VICTORY,
                    "ふっ、わたしも隣で目を光らせてるわ。絶対に勝ち切るわよ！" to Expression.COMPETITIVE,
                    "割り込みは最小限にしておくわ。リズムを崩さずにね。" to Expression.NORMAL,
                    "いい空気ね。終わったらしっかり褒めてあげるから頑張りなさい！" to Expression.SHY,
                )),
                DialogueSlot.PRAISE.key to lines("praise", Expression.VICTORY, listOf(
                    "やったわね、プロデューサー！ さすがわたしの見込んだ通りよ！" to Expression.VICTORY,
                    "完璧じゃない！ この調子なら何でも乗り越えられるわ！" to Expression.SMUG,
                    "継続できてるのが一番強いのよ。胸を張りなさい！" to Expression.VICTORY,
                    "ふふ……ちょっと見直しちゃったわ。すごくいい動きよ！" to Expression.SHY,
                    "見事な勝利ね！ 次もこの勢いで連勝を伸ばすわよ！" to Expression.COMPETITIVE,
                    "ちゃんと積み上げてるわね。努力は裏切らないって証明よ！" to Expression.VICTORY,
                    "最高の結果じゃない！ 今日のご褒美、少しぐらい許してあげるわ。" to Expression.SMUG,
                    "よくやり切ったわね！ わたしも鼻が高いわ！" to Expression.VICTORY,
                )),
                DialogueSlot.GENTLE_SCOLD.key to lines("gentle_scold", Expression.SCOLD, listOf(
                    "ちょっとプロデューサー、無理しすぎよ。少し手を止めなさい！" to Expression.SCOLD,
                    "ほら、気づいてた？ 今のうちに整えておかないと後で大変よ。" to Expression.FRUSTRATED,
                    "べ、別に怒ってるわけじゃないけど……ちゃんと気をつけなさいよね！" to Expression.SHY,
                    "コンディション管理も実力のうちよ。ここで立て直すわよ！" to Expression.SCOLD,
                    "もう、わたしが言わなきゃ気づかないんだから。ほら、一呼吸おきなさい。" to Expression.FRUSTRATED,
                    "そのまま突っ走るとバテるわよ。今のうちに先手を打ちなさい！" to Expression.COMPETITIVE,
                    "少しペースを落として大丈夫よ。長く勝ち続ける方が大事なんだから。" to Expression.NORMAL,
                    "はい、警告！ ……でも、今気づけたなら十分間に合うわよ。" to Expression.SCOLD,
                )),
                DialogueSlot.DEPART.key to lines("depart", Expression.COMPETITIVE, listOf(
                    "出発の時間ね！ 忘れ物はない？ 鍵・財布・スマホ、よし！" to Expression.COMPETITIVE,
                    "いってらっしゃい！ 外でもわたしがしっかりサポートするわよ！" to Expression.VICTORY,
                    "余裕を持って出られるのが一流よ。気をつけて行ってきなさい！" to Expression.SMUG,
                    "バッテリー残量も確認した？ 外出先でも抜かりなくね！" to Expression.NORMAL,
                    "さあ、フィールドに出るわよ！ 今日も堂々と行きなさい！" to Expression.COMPETITIVE,
                    "移動中は通知もすっきりまとめておくわ。足元に気をつけてね。" to Expression.NORMAL,
                    "行ってらっしゃい、プロデューサー！ 帰ってきたら報告を聞くわよ！" to Expression.VICTORY,
                    "準備はいいわね？ 今日も最高のパフォーマンスで行くわよ！" to Expression.SMUG,
                )),
                DialogueSlot.HOMECOMING.key to lines("homecoming", Expression.VICTORY, listOf(
                    "おかえりなさい、プロデューサー！ 外での戦い、おつかれさま！" to Expression.VICTORY,
                    "無事に帰ってきたわね。まずは手洗いと一息よ！" to Expression.NORMAL,
                    "おかえり！ 充電と荷物の片付け、今のうちに済ませちゃいましょ。" to Expression.SMUG,
                    "ふふ、帰ってきてくれてちょっと安心したわ。おつかれさま！" to Expression.SHY,
                    "家に着いたらオフモードに切り替えなさい。休むのも仕事のうちよ。" to Expression.NORMAL,
                    "おかえりなさい！ 今日のメモや通知、落ち着いて整理しましょう。" to Expression.VICTORY,
                    "ただいまの合図ね。お疲れさま、今日もよく頑張ったわ！" to Expression.VICTORY,
                    "自宅モードに切り替えたわよ。ゆっくり羽を伸ばしなさい！" to Expression.SMUG,
                )),
            ),
        )
    }

    private val Expression.Companion.GENTLE_SCOLD_EXPR get() = Expression.SCOLD

    private fun lines(slot: String, defaultExpr: Expression, items: List<Pair<String, Expression>>): List<DialogueLine> =
        items.mapIndexed { idx, (text, expr) ->
            DialogueLine(
                id = "${slot}_${idx + 1}",
                text = text,
                expression = expr,
                weight = 10,
                cooldownMinutes = 60,
            )
        }
}
