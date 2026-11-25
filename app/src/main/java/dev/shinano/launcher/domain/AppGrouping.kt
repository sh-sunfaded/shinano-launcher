package dev.shinano.launcher.domain

import java.text.Normalizer

/** 頭文字→アプリ一覧の順序付き Map(見出し順は `A`〜`Z`、最後に `#`)。 */
typealias GroupedApps = Map<Char, List<AppEntry>>

/** 純粋関数。Compose・Android の型を含まない(SPEC 6.1)。 */
object AppGrouping {
    const val OTHER = '#'

    /** 見出し順。 */
    val headings: List<Char> = ('A'..'Z').toList() + OTHER

    /** 6.5: NFD 正規化し、結合文字を除いた先頭 1 文字を大文字化。`A`〜`Z` ならその文字、それ以外は `#`。 */
    fun initialOf(label: String): Char {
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

    /** 見出し順に並べ、空の見出しは含めない。見出し内は [comparator] 順。 */
    fun group(apps: List<AppEntry>): GroupedApps {
        val byInitial = apps.groupBy { it.initial }
        return headings.mapNotNull { h -> byInitial[h]?.let { h to it.sortedWith(comparator) } }.toMap()
    }

    /** 6.5: ラベルの大文字小文字を無視した部分一致。空クエリは全件。並びは [comparator] 順。 */
    fun search(apps: List<AppEntry>, query: String): List<AppEntry> {
        val q = query.trim()
        val matched = if (q.isEmpty()) apps else apps.filter { it.label.contains(q, ignoreCase = true) }
        return matched.sortedWith(comparator)
    }
}
