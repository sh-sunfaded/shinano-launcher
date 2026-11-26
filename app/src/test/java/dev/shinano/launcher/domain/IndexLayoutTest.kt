package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IndexLayoutTest {
    private val h = 960f

    /** 基準端末で観察した 26 記号(☆ # A〜Y(Q・U・Z なし)○)。 */
    private val observed = ('A'..'Y').filter { it != 'Q' && it != 'U' }.toSet() + '#'

    @Test fun symbols_order_homeHashLettersOwn() {
        val s = IndexLayout.symbols(setOf('C', 'A', '#', 'Z'))
        assertEquals(listOf("HOME", "#", "A", "C", "Z", "OWN"), s.map { if (it.kind == IndexSymbol.Kind.HEADING) it.letter.toString() else it.kind.name })
    }

    @Test fun symbols_hashIsOmitted_whenNoOtherNames() {
        val s = IndexLayout.symbols(setOf('A', 'B'))
        assertTrue(s.none { it.letter == '#' })
        assertEquals(4, s.size) // ☆ A B ○
    }

    @Test fun symbols_observedDevice_has26Entries() {
        assertEquals(26, IndexLayout.symbols(observed).size)
    }

    @Test fun centerY_matchesTheObservedColumn() {
        val n = 26
        // 最後の記号(○)の中心 = 画面の下端 − 110.6 = 849.4 dp、ピッチ 19 dp、先頭の ☆ は 374.4 dp
        assertEquals(849.4f, IndexLayout.centerY(n - 1, n, h), 0.01f)
        assertEquals(374.4f, IndexLayout.centerY(0, n, h), 0.01f)
        assertEquals(393.4f, IndexLayout.centerY(1, n, h), 0.01f)
        assertEquals(830.4f, IndexLayout.centerY(n - 2, n, h), 0.01f)
    }

    @Test fun centerY_isBottomAnchored() {
        // 記号の数が変わっても、最後の記号の位置は動かない。先頭が動く
        assertEquals(849.4f, IndexLayout.centerY(9, 10, h), 0.01f)
        assertEquals(849.4f, IndexLayout.centerY(3, 4, h), 0.01f)
        // 画面の高さが変わると、下端基準で追従する
        assertEquals(2000f - 110.6f, IndexLayout.centerY(9, 10, 2000f), 0.01f)
    }

    @Test fun waveOffset_matchesTheObservedGaussian() {
        // SPEC-v0.2 N9: n=0→93、n=5→約 54、n=8→約 23
        assertEquals(93f, IndexLayout.waveOffset(0), 0.01f)
        assertEquals(54.1f, IndexLayout.waveOffset(5), 0.5f)
        assertEquals(23.2f, IndexLayout.waveOffset(8), 0.5f)
        assertEquals(1.4f, IndexLayout.waveOffset(14), 0.3f)
    }

    @Test fun waveOffset_isSymmetricAndMonotonic() {
        for (n in 1..20) {
            assertEquals(IndexLayout.waveOffset(n), IndexLayout.waveOffset(-n), 1e-6f)
            assertTrue(IndexLayout.waveOffset(n) < IndexLayout.waveOffset(n - 1))
        }
    }

    @Test fun nearest_snapsToTheClosestSymbol_andClampsAtTheEnds() {
        val n = 26
        assertEquals(0, IndexLayout.nearest(374.4f, n, h))
        assertEquals(10, IndexLayout.nearest(IndexLayout.centerY(10, n, h) + 4f, n, h))
        assertEquals(11, IndexLayout.nearest(IndexLayout.centerY(10, n, h) + 10f, n, h)) // 半ピッチを超えたら次
        assertEquals(0, IndexLayout.nearest(0f, n, h))
        assertEquals(n - 1, IndexLayout.nearest(5000f, n, h))
    }

    @Test fun contains_isTheColumnExtent() {
        val n = 26
        assertTrue(IndexLayout.contains(374.4f, n, h))
        assertTrue(IndexLayout.contains(849.4f, n, h))
        assertFalse(IndexLayout.contains(364f, n, h)) // 先頭の上(374.4 − 9.5 = 364.9 より上)
        assertFalse(IndexLayout.contains(859.5f, n, h)) // 末尾の下
        assertFalse(IndexLayout.contains(500f, 0, h))
    }

    @Test fun columnExtent_matchesTheObservedHeight() {
        // 観察: 列の高さ 約 494 dp(26 × 19)、下端 約 859 dp
        val n = 26
        assertEquals(494f, IndexLayout.bottom(n, h) - IndexLayout.top(n, h), 0.01f)
        assertEquals(858.9f, IndexLayout.bottom(n, h), 0.01f)
    }

    @Test fun editSymbols_selectedThenHashThenLetters_withoutHomeAndOwn() {
        val s = IndexLayout.editSymbols(setOf('C', 'A', '#'))
        assertEquals(listOf(IndexSymbol.Kind.SELECTED, IndexSymbol.Kind.HEADING, IndexSymbol.Kind.HEADING, IndexSymbol.Kind.HEADING), s.map { it.kind })
        assertEquals(listOf('#', 'A', 'C'), s.drop(1).map { it.letter })
        assertEquals(1, IndexLayout.editSymbols(emptySet()).size)
    }
}
