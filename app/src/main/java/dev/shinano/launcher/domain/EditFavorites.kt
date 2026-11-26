package dev.shinano.launcher.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** `Edit favorites` 画面の `Suggestions` の 1 件。[often] は副題 `Often used`(でなければ `Rarely used`)。 */
data class Suggestion(val app: AppEntry, val often: Boolean)

/** `Edit favorites` 画面の中身(SPEC-v0.2 LP5)。 */
data class EditFavoritesModel(val selected: List<AppEntry>, val suggestions: List<Suggestion>)

/**
 * `Edit favorites` の `Selected` と `Suggestions` の組み立て(純粋関数)。
 *
 * - `Selected`: お気に入りを、保存された順のまま(アンインストール済みは除く)。
 * - `Suggestions`: お気に入りでも非表示でもないアプリを、使用頻度の降順、同値はラベル順(`Sort App List by Usage` OFF のときはラベル順)。
 *   **使用頻度の上位 [OFTEN_COUNT] 件(スコアが 0 より大きいもの)に `Often used`**、残りに `Rarely used`(SPEC-v0.2 6.2、待)。
 */
object EditFavorites {
    const val OFTEN_COUNT = 5

    fun build(
        apps: List<AppEntry>,
        favorites: List<String>,
        hidden: Set<String>,
        usage: Map<String, Double>?,
    ): EditFavoritesModel {
        val byPkg = apps.associateBy { it.packageName }
        val selected = favorites.mapNotNull { byPkg[it] }
        val favSet = favorites.toHashSet()
        val order = if (usage == null) AppGrouping.comparator
        else compareByDescending<AppEntry> { usage[it.packageName] ?: 0.0 }.then(AppGrouping.comparator)
        val candidates = apps.filter { it.packageName !in favSet && it.packageName !in hidden }.sortedWith(order)
        val suggestions = candidates.mapIndexed { i, app ->
            Suggestion(app, often = usage != null && i < OFTEN_COUNT && (usage[app.packageName] ?: 0.0) > 0.0)
        }
        return EditFavoritesModel(selected, suggestions)
    }
}

/** 非表示にしたアプリ(SPEC-v0.2 LP6・DR4)の保存形式: 版番号つきの JSON(壊れていたら空として読む)。 */
object HiddenAppsCodec {
    @Serializable
    internal data class Doc(val version: Int = 1, val hidden: List<String> = emptyList())

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(hidden: Set<String>): String = json.encodeToString(Doc.serializer(), Doc(1, hidden.sorted()))

    fun decode(text: String?): Set<String> {
        if (text.isNullOrBlank()) return emptySet()
        return runCatching { json.decodeFromString(Doc.serializer(), text) }.getOrNull()?.hidden?.toSet().orEmpty()
    }
}
