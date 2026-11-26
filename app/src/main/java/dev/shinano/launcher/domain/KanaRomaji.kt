package dev.shinano.launcher.domain

import java.text.Normalizer
import java.util.Locale

/**
 * かな → ヘボン式ローマ字(SPEC-v0.2 IX2・SR3)。自前の変換表。純粋関数で、Android の型を含まない。
 *
 * - 促音(っ)は次の子音を重ねる(`かっぱ` → `kappa`)。`ch` の前は `t`(`まっちゃ` → `matcha`)。
 * - 拗音(ゃゅょ)・小書き母音(ぁぃぅぇぉ)・外来音(ふぁ、てぃ、うぃ、ヴぁ…)は組み合わせて変換する。
 * - 撥音(ん)は常に `n`(`m` にしない。検索で `taun` と打てるように)。長音(ー)は伸ばさず、読み飛ばす。
 * - `ち`=`chi`、`つ`=`tsu`、`ふ`=`fu`、`じ`=`ji`(頭文字は C・T・F・J)。
 */
object KanaRomaji {
    private val base: Map<Char, String> = buildMap {
        fun put(kana: String, romaji: List<String>) = kana.forEachIndexed { i, c -> put(c, romaji[i]) }
        put("あいうえお", listOf("a", "i", "u", "e", "o"))
        put("かきくけこ", listOf("ka", "ki", "ku", "ke", "ko"))
        put("さしすせそ", listOf("sa", "shi", "su", "se", "so"))
        put("たちつてと", listOf("ta", "chi", "tsu", "te", "to"))
        put("なにぬねの", listOf("na", "ni", "nu", "ne", "no"))
        put("はひふへほ", listOf("ha", "hi", "fu", "he", "ho"))
        put("まみむめも", listOf("ma", "mi", "mu", "me", "mo"))
        put("やゆよ", listOf("ya", "yu", "yo"))
        put("らりるれろ", listOf("ra", "ri", "ru", "re", "ro"))
        put("わゐゑを", listOf("wa", "i", "e", "o"))
        put("ん", listOf("n"))
        put("がぎぐげご", listOf("ga", "gi", "gu", "ge", "go"))
        put("ざじずぜぞ", listOf("za", "ji", "zu", "ze", "zo"))
        put("だぢづでど", listOf("da", "ji", "zu", "de", "do"))
        put("ばびぶべぼ", listOf("ba", "bi", "bu", "be", "bo"))
        put("ぱぴぷぺぽ", listOf("pa", "pi", "pu", "pe", "po"))
        put("ゔ", listOf("vu"))
        // 単独の小書き文字
        put("ぁぃぅぇぉ", listOf("a", "i", "u", "e", "o"))
        put("ゃゅょゎ", listOf("ya", "yu", "yo", "wa"))
        put("ゕゖ", listOf("ka", "ke"))
    }

    private const val SMALL_YOUON = "ゃゅょ"
    private const val SMALL_VOWEL = "ぁぃぅぇぉ"
    private const val LONG_MARK = 'ー'

    /** ひらがな・カタカナ・小書き文字(長音記号 `ー` は含めない)。 */
    fun isKana(c: Char): Boolean = c in 'ぁ'..'ゖ' || c in 'ァ'..'ヺ'

    private fun isKanaOrLong(c: Char) = isKana(c) || c == LONG_MARK

    private fun toHiragana(c: Char): Char = if (c in 'ァ'..'ヶ') (c.code - 0x60).toChar() else c

    private fun combine(first: Char, romaji: String, small: Char): String = when (small) {
        'ゃ', 'ゅ', 'ょ' -> {
            val v = when (small) { 'ゃ' -> "a"; 'ゅ' -> "u"; else -> "o" }
            when {
                romaji == "shi" || romaji == "chi" || romaji == "ji" -> romaji.dropLast(1) + v // しゃ → sha、ちゃ → cha、じゃ → ja
                romaji.endsWith("i") -> romaji.dropLast(1) + "y" + v // きゃ → kya
                else -> romaji + "y" + v
            }
        }
        'ゎ' -> romaji.dropLast(1) + "wa"
        else -> { // ぁぃぅぇぉ
            val v = when (small) { 'ぁ' -> "a"; 'ぃ' -> "i"; 'ぅ' -> "u"; 'ぇ' -> "e"; else -> "o" }
            if (first == 'う') "w$v" else romaji.dropLast(1) + v // うぃ → wi、ふぁ → fa、てぃ → ti、ヴぁ → va
        }
    }

    /** かなだけの文字列(ひらがな・カタカナ・長音記号)をローマ字にする。かな以外はそのまま残す。 */
    fun romanizeKana(kana: String): String {
        val s = kana.map { toHiragana(it) }
        val sb = StringBuilder()
        var geminate = false
        var i = 0
        while (i < s.size) {
            val c = s[i]
            if (c == 'っ') { geminate = true; i++; continue }
            if (c == LONG_MARK) { i++; continue }
            val b = base[c]
            if (b == null) { sb.append(c); i++; continue }
            val next = s.getOrNull(i + 1)
            val combined = next != null && (next in SMALL_YOUON || next in SMALL_VOWEL || next == 'ゎ') &&
                c !in SMALL_YOUON && c !in SMALL_VOWEL && c != 'ん'
            val syllable = if (combined) combine(c, b, next!!) else b
            if (geminate) {
                if (syllable[0] !in "aiueon") sb.append(if (syllable.startsWith("ch")) 't' else syllable[0])
                geminate = false
            }
            sb.append(syllable)
            i += if (combined) 2 else 1
        }
        return sb.toString()
    }

    /** JAPANESE は、かなと漢字(連続していれば 1 つの語)。 */
    private enum class Kind { JAPANESE, LATIN, OTHER, SEPARATOR }

    private fun kindOf(c: Char): Kind = when {
        isKanaOrLong(c) -> Kind.JAPANESE
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' -> Kind.LATIN
        c.isWhitespace() || c in "-_.,:;/・･･()[]{}'\"!?" -> Kind.SEPARATOR
        Character.getType(c) == Character.NON_SPACING_MARK.toInt() -> Kind.LATIN
        c.isLetter() -> Kind.LATIN // アクセント付きの Latin など。漢字は下の isCjk で分ける
        else -> Kind.OTHER
    }

    private fun isCjk(c: Char) = Character.UnicodeScript.of(c.code).let {
        it == Character.UnicodeScript.HAN || it == Character.UnicodeScript.HANGUL
    }

    /**
     * 検索・頭文字用に、ラベルを小文字の「語」に分ける。語の切れ目は、空白・記号、日本語(かな・漢字)⇔ Latin の境目。
     * かなだけの語はローマ字にする(`タウンWiFi` → `taun`、`wifi`)。**漢字を含む語は読めないので、かなの部分も含めて
     * そのまま 1 つの語として残す**(`学マス` → `学マス`。実機の Niagara で、`ma` が `学マス` に一致しないことを確認している)。
     * Latin のアクセントは除く。全角英数・半角カナは NFKC で正規化する。
     */
    fun words(label: String): List<String> {
        val text = Normalizer.normalize(label, Normalizer.Form.NFKC)
        val words = ArrayList<String>()
        val cur = StringBuilder()
        var curKind: Kind? = null
        fun flush() {
            if (cur.isEmpty()) return
            val raw = cur.toString()
            val w = when (curKind) {
                Kind.JAPANESE -> if (raw.any { isCjk(it) }) raw else romanizeKana(raw)
                Kind.LATIN -> Normalizer.normalize(raw, Normalizer.Form.NFD)
                    .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
                    .lowercase(Locale.ROOT)
                else -> raw
            }
            if (w.isNotEmpty()) words.add(w)
            cur.setLength(0)
        }
        for (c in text) {
            val kind = when {
                isCjk(c) -> Kind.JAPANESE
                else -> kindOf(c)
            }
            if (kind == Kind.SEPARATOR) { flush(); curKind = null; continue }
            if (kind != curKind) { flush(); curKind = kind }
            cur.append(c)
        }
        flush()
        return words
    }

    /**
     * ラベルがかな(ひらがな・カタカナ)で始まるとき、ローマ字の先頭 1 文字(大文字の `A`〜`Z`)を返す。
     * かなで始まらない、または読めないときは null(呼び出し側が通常の頭文字の規則に任せる)。
     */
    fun initial(label: String): Char? {
        val text = Normalizer.normalize(label, Normalizer.Form.NFKC)
        val first = text.firstOrNull() ?: return null
        if (!isKana(first)) return null
        val run = text.takeWhile { isKanaOrLong(it) }
        val c = romanizeKana(run).firstOrNull()?.uppercaseChar() ?: return null
        return if (c in 'A'..'Z') c else null
    }
}
