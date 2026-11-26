package dev.shinano.launcher.domain

import kotlin.math.exp
import kotlin.math.roundToInt

/** 索引の 1 記号。[Kind.HEADING] は見出しの文字(`#` か `A`〜`Z`)を [letter] に持つ。 */
data class IndexSymbol(val kind: Kind, val letter: Char = ' ') {
    enum class Kind { HOME, HEADING, OWN, SELECTED }

    /** 全アプリ一覧での見出し(HEADING のときだけ)。 */
    val heading: Char? get() = if (kind == Kind.HEADING) letter else null

    companion object {
        val Home = IndexSymbol(Kind.HOME)
        val Own = IndexSymbol(Kind.OWN)

        /** `Edit favorites` 画面の索引の `✓`(`Selected` へ)。 */
        val Selected = IndexSymbol(Kind.SELECTED)
        fun heading(c: Char) = IndexSymbol(Kind.HEADING, c)
    }
}

/**
 * 索引の位置・波・当たり判定(SPEC-v0.2 IX1〜IX5)。長さの単位はすべて dp。純粋関数。
 *
 * 列は右端の縦 1 列で、中心の x は画面の右端から [CENTER_FROM_RIGHT]。ピッチは [PITCH] 固定、**下端基準**で、
 * 最後の記号の中心が「画面の下端 − [BOTTOM_MARGIN]」(基準端末 960 dp では 849.4 dp)。
 */
object IndexLayout {
    const val CENTER_FROM_RIGHT = 29f
    const val PITCH = 19f
    const val BOTTOM_MARGIN = 110.6f

    /** IX3: 押せる範囲は中心から左右に 24 dp(幅 48 dp)。 */
    const val TOUCH_HALF_WIDTH = 24f

    /** IX4: 波の振幅(頂点の左へのずれ)と、広がり σ(文字数)。 */
    const val WAVE_AMPLITUDE = 93f
    const val WAVE_SIGMA = 4.8f

    /** IX5: ガイドの円の直径と、頂点の文字の中心から円の中心までの距離(左へ)。 */
    const val GUIDE_DIAMETER = 44f
    const val GUIDE_OFFSET = 34f

    /** IX6: 一覧で触れた文字の見出しの上端の位置(画面の上端から)。 */
    const val HEADING_TOP = 258.8f

    /** `☆` → `#`(該当アプリがあるときだけ)→ 該当アプリのある `A`〜`Z` → `○` の順。 */
    fun symbols(presentHeadings: Set<Char>): List<IndexSymbol> = buildList {
        add(IndexSymbol.Home)
        AppGrouping.headings.forEach { if (it in presentHeadings) add(IndexSymbol.heading(it)) }
        add(IndexSymbol.Own)
    }

    /** `Edit favorites` 画面の索引(SPEC-v0.2 LP5): `✓`(`Selected` へ)→ `#`(該当時のみ)→ 該当のある `A`〜`Z`。位置の規則は [symbols] と同じ。 */
    fun editSymbols(presentHeadings: Set<Char>): List<IndexSymbol> = buildList {
        add(IndexSymbol.Selected)
        AppGrouping.headings.forEach { if (it in presentHeadings) add(IndexSymbol.heading(it)) }
    }

    /** [index] 番目(0 始まり、全 [count] 個)の記号の中心の y。 */
    fun centerY(index: Int, count: Int, screenHeight: Float): Float =
        screenHeight - BOTTOM_MARGIN - (count - 1 - index) * PITCH

    /** 列の上端・下端(記号の中心の外側に半ピッチ)。 */
    fun top(count: Int, screenHeight: Float) = centerY(0, count, screenHeight) - PITCH / 2
    fun bottom(count: Int, screenHeight: Float) = centerY(count - 1, count, screenHeight) + PITCH / 2

    /** 触れた位置 [y] が列の範囲(上端〜下端)にあるか。押し始めの判定に使う。 */
    fun contains(y: Float, count: Int, screenHeight: Float): Boolean =
        count > 0 && y >= top(count, screenHeight) && y < bottom(count, screenHeight)

    /** 位置 [y] に最も近い記号の番号。範囲の外は両端に寄せる(なぞっている途中で列を外れても追従する)。 */
    fun nearest(y: Float, count: Int, screenHeight: Float): Int {
        val raw = ((y - centerY(0, count, screenHeight)) / PITCH).roundToInt()
        return raw.coerceIn(0, count - 1)
    }

    /** IX4: 頂点から [distance] 文字離れた記号の、左へのずれ。`93 × exp(−n² / (2σ²))`。 */
    fun waveOffset(distance: Int): Float {
        val d = distance.toFloat()
        return WAVE_AMPLITUDE * exp(-(d * d) / (2f * WAVE_SIGMA * WAVE_SIGMA))
    }
}
