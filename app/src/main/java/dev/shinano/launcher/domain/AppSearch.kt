package dev.shinano.launcher.domain

import java.text.Normalizer
import java.util.Locale

/**
 * 検索の絞り込み(SPEC-v0.2 SR3、根拠 C-03)。純粋関数。
 *
 * - **各語の先頭で一致**(語頭一致)。大文字小文字は区別しない。語の途中の一致は出さない(`ail` は `Proton Mail` に一致しない)。
 * - かな名は、ヘボン式ローマ字の読みでも一致する(`shani` → シャニマス、`puro` → プロセカ、`taun` → タウンWiFi)。
 *   Latin の部分は別の語として扱う(`wifi` → タウンWiFi)。漢字名は読みでは一致しない(`gaku` → 学マス は出ない)。
 * - かな文字そのものでも一致する(`ほろ` → ホロドリ。カタカナとひらがなは区別しない)。
 * - 空白で区切った複数の語は、それぞれが、ラベルのどれかの語の先頭に一致すればよい(順序は問わない)。
 */
object AppSearch {
    /** 比較用の形: NFKC 正規化・小文字・カタカナ → ひらがな。 */
    fun normalize(text: String): String {
        val n = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        return n.map { if (it in 'ァ'..'ヶ') (it.code - 0x60).toChar() else it }.joinToString("")
    }

    /** ラベルから、検索で使う語(ローマ字の読み・Latin の語・かなのままの語)。重複は除く。 */
    fun searchWords(label: String): List<String> {
        val romaji = KanaRomaji.words(label)
        val raw = Normalizer.normalize(label, Normalizer.Form.NFKC).split(Regex("[\\s\\-_.,:;/・()\\[\\]{}'\"!?]+"))
            .filter { it.isNotEmpty() }
            .map { normalize(it) }
        return (romaji + raw).distinct()
    }

    /** 検索語の分け方(空白区切り、正規化)。空なら空リスト。 */
    fun tokens(query: String): List<String> =
        normalize(query).split(Regex("\\s+")).filter { it.isNotEmpty() }

    fun matches(app: AppEntry, tokens: List<String>): Boolean =
        tokens.isNotEmpty() && tokens.all { t -> app.searchWords.any { it.startsWith(t) } }

    /** [ordered](全アプリ一覧と同じ順)のうち、[query] に一致するものを、その順のまま返す(SR4)。 */
    fun search(ordered: List<AppEntry>, query: String): List<AppEntry> {
        val t = tokens(query)
        return if (t.isEmpty()) emptyList() else ordered.filter { matches(it, t) }
    }
}

/** 検索画面の 1 行(SPEC-v0.2 SR4〜SR6)。 */
sealed interface SearchRow {
    /** 電卓の行(SR5)。[text] は整形済みの結果(例 `1,024`)。 */
    data class Calc(val text: String) : SearchRow

    /** アプリの行。[subtitle] は先頭の結果の `Tap Search to open`、空のときの候補の `Last result` / `Frequently searched`。 */
    data class App(val app: AppEntry, val subtitle: Subtitle?) : SearchRow
}

enum class Subtitle { TapSearchToOpen, LastResult, FrequentlySearched }

/** 検索画面に出す行の組み立て(純粋関数)。 */
object SearchRows {
    const val FREQUENT_COUNT = 6

    /**
     * [query] が空でないとき: 電卓の行(式が成立するときだけ)→ 一致したアプリ(全アプリ一覧と同じ順。先頭の副題は
     * `Tap Search to open`)。空のとき: `Last result` の 1 件 → 検索から起動した回数の多い [FREQUENT_COUNT] 件。
     * @param ordered 全アプリ一覧と同じ順に並べた全アプリ(非表示を除く。DR4 は M9)
     * @param usage 検索の経路の、時刻 [now] でのスコア(package → スコア)
     * @param suggestionsEnabled 設定 `Smart Suggestions`(既定 ON。設定画面は M13)
     */
    fun build(
        ordered: List<AppEntry>,
        query: String,
        usage: Map<String, Double>,
        lastSearch: String?,
        suggestionsEnabled: Boolean = true,
    ): List<SearchRow> {
        if (query.isBlank()) {
            if (!suggestionsEnabled) return emptyList()
            val byPkg = ordered.associateBy { it.packageName }
            val last = lastSearch?.let { byPkg[it] }
            val frequent = ordered
                .filter { (usage[it.packageName] ?: 0.0) > 0.0 && it.packageName != last?.packageName }
                .sortedWith(compareByDescending<AppEntry> { usage[it.packageName] ?: 0.0 }.then(AppGrouping.comparator))
                .take(FREQUENT_COUNT)
            return listOfNotNull(last?.let { SearchRow.App(it, Subtitle.LastResult) }) +
                frequent.map { SearchRow.App(it, Subtitle.FrequentlySearched) }
        }
        val rows = ArrayList<SearchRow>()
        Calculator.evaluateToString(query)?.let { rows.add(SearchRow.Calc(it)) }
        AppSearch.search(ordered, query).forEachIndexed { i, app ->
            rows.add(SearchRow.App(app, if (i == 0) Subtitle.TapSearchToOpen else null))
        }
        return rows
    }
}
