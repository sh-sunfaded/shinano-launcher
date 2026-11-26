package dev.shinano.launcher.domain

import java.text.Normalizer

/** 頭文字→アプリ一覧の順序付き Map(見出し順は `#`、`A`〜`Z`。SPEC-v0.2 DR2)。 */
typealias GroupedApps = Map<Char, List<AppEntry>>

/** 純粋関数。Compose・Android の型を含まない(SPEC 6.1)。 */
object AppGrouping {
    const val OTHER = '#'

    /** 見出し順(SPEC-v0.2 IX1・DR2)。`#` が先頭、続けて `A`〜`Z`。 */
    val headings: List<Char> = listOf(OTHER) + ('A'..'Z').toList()

    /**
     * SPEC-v0.2 IX2: ラベルがかな(ひらがな・カタカナ)で始まるときは、ヘボン式ローマ字の先頭 1 文字([KanaRomaji.initial])。
     * それ以外は、NFD 正規化し、結合文字を除いた先頭 1 文字を大文字化して、`A`〜`Z` ならその文字、そうでなければ `#`(漢字など)。
     */
    fun initialOf(label: String): Char {
        KanaRomaji.initial(label)?.let { return it }
        val base = Normalizer.normalize(label, Normalizer.Form.NFD).filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() ||
            Character.getType(it) == Character.COMBINING_SPACING_MARK.toInt() ||
            Character.getType(it) == Character.ENCLOSING_MARK.toInt() }
        val first = base.firstOrNull() ?: return OTHER
        val upper = Character.toUpperCase(first)
        return if (upper in 'A'..'Z') upper else OTHER
    }

    /** 6.5: ラベルの大文字小文字を無視した比較、同値なら packageName。 */
    val comparator: Comparator<AppEntry> =
        Comparator<AppEntry> { a, b -> String.CASE_INSENSITIVE_ORDER.compare(a.label, b.label) }
            .thenBy { it.packageName }

    /**
     * 見出し順に並べ、空の見出し(該当アプリのない文字)は含めない。
     * 見出し内の並びは、[usage](package → 使用頻度のスコア)があればスコアの降順、同値は [comparator] 順。
     * [usage] が null(設定 `Sort App List by Usage` が OFF)なら [comparator] 順(SPEC-v0.2 DR3)。
     */
    fun group(apps: List<AppEntry>, usage: Map<String, Double>? = null): GroupedApps {
        val byInitial = apps.groupBy { it.initial }
        val order = if (usage == null) comparator else compareByDescending<AppEntry> { usage[it.packageName] ?: 0.0 }.then(comparator)
        return headings.mapNotNull { h -> byInitial[h]?.let { h to it.sortedWith(order) } }.toMap()
    }

    /** 6.5: ラベルの大文字小文字を無視した部分一致。空クエリは全件。並びは [comparator] 順。 */
    fun search(apps: List<AppEntry>, query: String): List<AppEntry> {
        val q = query.trim()
        val matched = if (q.isEmpty()) apps else apps.filter { it.label.contains(q, ignoreCase = true) }
        return matched.sortedWith(comparator)
    }
}
