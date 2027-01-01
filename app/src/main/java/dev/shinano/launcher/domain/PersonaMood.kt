package dev.shinano.launcher.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** キャラクターの表情(SPEC-M27)。[key] は、台詞パックと画像のファイル名で使う。 */
enum class Expression(val key: String, val label: String) {
    NORMAL("normal", "通常"),
    VICTORY("victory", "勝利"),
    BATTLE("battle", "真剣"),
    SLEEPY("sleepy", "眠そう"),
    SHY("shy", "照れ"),
    PROUD("proud", "得意げ"),
    FRUSTRATED("frustrated", "悔しい"),
    SCOLD("scold", "怒り");

    companion object {
        fun fromKey(key: String?): Expression? = entries.firstOrNull { it.key == key }
    }
}

/** 台詞パックの枠。[required] は、今の状態機械が使うもの。ほかは、後のマイルストーンのために名前だけを受け付ける。 */
enum class PackSlot(val key: String, val required: Boolean = false) {
    WAKE("wake", true),
    MORNING("morning", true),
    NOON("noon", true),
    AFTERNOON("afternoon", true),
    EVENING("evening", true),
    SLEEP("sleep", true),
    CHARGING("charging", true),
    FOCUS("focus", true),
    PILE("pile"),
    PRAISE("praise"),
    SCOLD("scold"),
    DEPART("depart"),
    RETURN("return"),
}

/** @property cooldownMin 同じ台詞を、もう一度出すまでの分 */
@Serializable
data class PackLine(
    val text: String,
    val weight: Int = 1,
    @SerialName("cooldown_min") val cooldownMin: Int = 24 * 60,
    val expression: String = "normal",
)

@Serializable
data class LinePack(val schema: String, val version: Int, val slots: Map<String, List<PackLine>>) {
    fun lines(slot: PackSlot): List<PackLine> = slots[slot.key].orEmpty()
}

/** 台詞パックの検証。同梱のものも、読むたびに通す。 */
object LinePacks {
    const val SCHEMA = "mini_saki_pack_v1"
    const val MAX_BYTES = 256 * 1024
    const val MIN_LINES = 8
    private const val MAX_LINES = 100
    private const val MAX_TEXT = 60
    private const val MAX_COOLDOWN_MIN = 30 * 24 * 60

    /** 知らない項目は拒否する。 */
    private val json = Json

    /** 1 つでも決まりに合わなければ null。 */
    fun parse(text: String): LinePack? {
        if (text.toByteArray().size > MAX_BYTES) return null
        return runCatching { json.decodeFromString(LinePack.serializer(), text) }.getOrNull()?.takeIf(::isValid)
    }

    private fun isValid(p: LinePack): Boolean =
        p.schema == SCHEMA && p.version >= 1 &&
            p.slots.keys.all { k -> PackSlot.entries.any { it.key == k } } &&
            PackSlot.entries.all { !it.required || it.key in p.slots } &&
            p.slots.values.all { lines ->
                lines.size in MIN_LINES..MAX_LINES && lines.distinctBy { it.text }.size == lines.size && lines.all(::isValid)
            }

    private fun isValid(l: PackLine): Boolean =
        l.text.isNotBlank() && l.text.length <= MAX_TEXT && l.text.none { it.isISOControl() } && "://" !in l.text &&
            l.weight in 1..100 && l.cooldownMin in 0..MAX_COOLDOWN_MIN && Expression.fromKey(l.expression) != null
}

/** 状態機械: 時刻・充電・サイレント モードから、今の枠を決める。 */
object Mood {
    /** 充電の台詞を出しておく時間。充電したままの端末で、出続けないようにする。 */
    const val CHARGING_MS = 10L * 60 * 1000

    /** 枠が変わらなくても、この時間で次の台詞にする。 */
    const val KEEP_MS = 60L * 60 * 1000

    private const val BEDTIME_MIN = 60
    private const val WAKE_MIN = 2 * 60
    private const val DAY = 24 * 60

    /** 時間帯。寝る時刻([sleepStart])の 1 時間前から起きる時刻([sleepEnd])までと、起きてから 2 時間を先に決め、残りを時計で分ける。 */
    fun timeBand(minute: Int, sleepStart: Int, sleepEnd: Int): PackSlot = when {
        inSleep(minute, sleepStart, sleepEnd) || inSleep(Math.floorMod(minute + BEDTIME_MIN, DAY), sleepStart, sleepEnd) -> PackSlot.SLEEP
        Math.floorMod(minute - sleepEnd, DAY) < WAKE_MIN && sleepStart != sleepEnd -> PackSlot.WAKE
        minute < 11 * 60 -> PackSlot.MORNING
        minute < 13 * 60 -> PackSlot.NOON
        minute < 16 * 60 -> PackSlot.AFTERNOON
        else -> PackSlot.EVENING
    }

    /** @param pluggedAgoMs 充電を始めてからの時間。充電していなければ null */
    fun slot(minute: Int, sleepStart: Int, sleepEnd: Int, focus: Boolean, pluggedAgoMs: Long?): PackSlot = when {
        inSleep(minute, sleepStart, sleepEnd) -> PackSlot.SLEEP
        pluggedAgoMs != null && pluggedAgoMs in 0 until CHARGING_MS -> PackSlot.CHARGING
        focus -> PackSlot.FOCUS
        else -> timeBand(minute, sleepStart, sleepEnd)
    }

    /** 時間帯が変わるまでの分(最大 60)。 */
    fun minutesToNextBand(minute: Int, sleepStart: Int, sleepEnd: Int): Int {
        fun at(m: Int) = Math.floorMod(minute + m, DAY).let { timeBand(it, sleepStart, sleepEnd) to inSleep(it, sleepStart, sleepEnd) }
        val now = at(0)
        return (1..60).firstOrNull { at(it) != now } ?: 60
    }

    private fun inSleep(minute: Int, start: Int, end: Int) = DigestSchedule.inSleep(minute, start, end)
}

/** 出している台詞と、いつ何を出したか([recent]: 台詞 → 時刻)。保存して、アプリが終了しても続きから選ぶ。 */
@Serializable
data class MoodState(val slot: String = "", val line: PackLine? = null, val shownAt: Long = 0, val recent: Map<String, Long> = emptyMap()) {
    /**
     * 今の枠の台詞にする。枠が同じで、出してからまだ短ければそのまま。
     * 出してよいもの([PackLine.cooldownMin] が過ぎたもの)から重みで選び、なければ、いちばん前に出したものにする。
     * @param random 0 以上 1 未満
     */
    fun next(slot: PackSlot, lines: List<PackLine>, now: Long, random: Double): MoodState {
        if (lines.isEmpty()) return copy(slot = slot.key, line = null, shownAt = now)
        if (slot.key == this.slot && line in lines && now - shownAt in 0 until Mood.KEEP_MS) return this
        // 端末の時計が戻ったときは、未来の記録を無視する。
        val past = recent.filterValues { it <= now }
        val ready = lines.filter { l -> past[l.text]?.let { now - it >= l.cooldownMin * 60_000L } ?: true }
        val chosen = if (ready.isEmpty()) lines.minBy { past[it.text] ?: 0 } else weighted(ready, random)
        val kept = past.filterValues { now - it < KEEP_RECENT_MS }
        return MoodState(slot.key, chosen, now, kept + (chosen.text to now))
    }

    private fun weighted(lines: List<PackLine>, random: Double): PackLine {
        var left = random * lines.sumOf { it.weight }
        for (l in lines) {
            left -= l.weight
            if (left < 0) return l
        }
        return lines.last()
    }

    companion object {
        private const val KEEP_RECENT_MS = 30L * 24 * 60 * 60 * 1000
        private val json = Json { ignoreUnknownKeys = true }

        fun decode(text: String?): MoodState = text?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() } ?: MoodState()

        fun encode(state: MoodState): String = json.encodeToString(serializer(), state)
    }
}

/** 起動直後の異常終了が続いたら、自動で止める(セーフモード)。 */
object SafeMode {
    /** 動き始めてからこの時間までの異常終了を「起動直後」とみなす。 */
    const val WINDOW_MS = 60_000L
    private const val LIMIT = 2

    /** 異常終了したあとの連続回数。 */
    fun afterCrash(failures: Int, sinceStartMs: Long): Int = if (sinceStartMs < WINDOW_MS) failures + 1 else 0

    fun isStopped(failures: Int): Boolean = failures >= LIMIT
}
