package dev.shinano.launcher.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.pow

/** 使用頻度を数える起動の経路(SPEC-v0.2 6.2)。`HOME` はホーム・全アプリ一覧・ポップアップ・提案、`SEARCH` は検索画面。 */
enum class UsageChannel { HOME, SEARCH }

/** 1 アプリの記録: 更新時点のスコア [score] と、その時刻 [at](エポック ms)。 */
@Serializable
data class UsageEntry(val score: Double, val at: Long)

/** 経路別・package 別の記録と、最後に検索から起動したアプリ(SR6 の `Last result`)。 */
@Serializable
data class UsageData(
    val home: Map<String, UsageEntry> = emptyMap(),
    val search: Map<String, UsageEntry> = emptyMap(),
    val lastSearch: String? = null,
) {
    fun of(channel: UsageChannel): Map<String, UsageEntry> = if (channel == UsageChannel.HOME) home else search

    fun with(channel: UsageChannel, map: Map<String, UsageEntry>): UsageData =
        if (channel == UsageChannel.HOME) copy(home = map) else copy(search = map)
}

/**
 * 使用頻度のスコア(SPEC-v0.2 6.2): `score = score × 0.5^(Δt / 14 日) + 1`(半減期 14 日)。
 * 権限は使わない(Shinano から起動した回数だけを数える)。純粋関数。
 */
object UsageScore {
    const val HALF_LIFE_MS = 14L * 24 * 60 * 60 * 1000

    /** 時刻 [now] でのスコア(記録がなければ 0)。時刻が戻っていても増えないよう、経過は 0 以上に丸める。 */
    fun valueAt(entry: UsageEntry?, now: Long): Double {
        if (entry == null) return 0.0
        val dt = (now - entry.at).coerceAtLeast(0L).toDouble()
        return entry.score * 0.5.pow(dt / HALF_LIFE_MS)
    }

    /** 起動を 1 回数える。 */
    fun bump(entry: UsageEntry?, now: Long): UsageEntry = UsageEntry(valueAt(entry, now) + 1.0, now)

    /** 並べ替え用に、全 package の時刻 [now] でのスコアにする。 */
    fun snapshot(map: Map<String, UsageEntry>, now: Long): Map<String, Double> =
        map.mapValues { valueAt(it.value, now) }
}

/** DataStore に 1 キーで保存する JSON(版番号つき。壊れていたら空として読む)。 */
object UsageCodec {
    @Serializable
    internal data class Doc(val version: Int = 1, val data: UsageData = UsageData())

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(data: UsageData): String = json.encodeToString(Doc.serializer(), Doc(1, data))

    fun decode(text: String?): UsageData {
        if (text.isNullOrBlank()) return UsageData()
        return runCatching { json.decodeFromString(Doc.serializer(), text) }.getOrNull()?.data ?: UsageData()
    }
}
