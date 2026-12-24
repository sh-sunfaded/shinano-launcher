package dev.shinano.launcher.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** お気に入り(packageName の順序付きリスト)に対する純粋な操作。 */
object FavoritesOps {
    /** ホームに表示するお気に入りの上限。登録の件数は制限せず、超えた分は保存したまま出さない。 */
    const val HOME_LIMIT = 8

    /** ホームに出すお気に入り: 並びの先頭から [HOME_LIMIT] 件。 */
    fun <T> onHome(list: List<T>): List<T> = list.take(HOME_LIMIT)

    /** 追加した項目は末尾に入る(5.2)。登録済みなら何もしない。 */
    fun add(list: List<String>, pkg: String): List<String> = if (pkg in list) list else list + pkg

    fun remove(list: List<String>, pkg: String): List<String> = list.filterNot { it == pkg }

    /** [from] の要素を [to] の位置へ移す。範囲外・同位置なら元のまま。 */
    fun <T> move(list: List<T>, from: Int, to: Int): List<T> {
        if (from == to || from !in list.indices || to !in list.indices) return list
        val m = list.toMutableList()
        m.add(to, m.removeAt(from))
        return m
    }

    /** アンインストール済みの pkg を除く(起動時の保存し直し用)。 */
    fun prune(list: List<String>, installed: Set<String>): List<String> = list.filter { it in installed }
}

/** お気に入りの保存形式: `{"entries":[{"pkg":"com.example.app"},...]}` の 1 行 JSON(6.6)。 */
object FavoritesCodec {
    @Serializable
    internal data class Entry(val pkg: String)

    @Serializable
    internal data class Doc(val entries: List<Entry> = emptyList())

    // encodeDefaults: 0 件のときも `{"entries":[]}` と書く(SPEC 6.6 の形式を常に守る)。
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(list: List<String>): String =
        json.encodeToString(Doc.serializer(), Doc(list.distinct().map { Entry(it) }))

    /** null・空・壊れた JSON は空リストとして読む(クラッシュさせない)。重複は先勝ちで除く。 */
    fun decode(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString(Doc.serializer(), text) }
            .getOrNull()?.entries?.map { it.pkg }?.distinct().orEmpty()
    }
}
