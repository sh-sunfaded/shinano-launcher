package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class NavStateTest {
    private val a = IndexSymbol.heading('A')
    private val m = IndexSymbol.heading('M')

    @Test fun touchingALetterOnHome_opensAllApps() {
        val s = NavState().indexDown(a)
        assertEquals(Overlay.AllApps, s.overlay)
        assertEquals(IndexPhase.Touching(a), s.index)
    }

    @Test fun release_staysInAllApps_asBrowsing() {
        val s = NavState().indexDown(a).indexMove(m).indexUp()
        assertEquals(NavState(Overlay.AllApps, IndexPhase.Browsing), s)
    }

    @Test fun movingWhileTouching_followsTheSymbol() {
        val s = NavState().indexDown(a).indexMove(m)
        assertEquals(m, s.touching)
    }

    @Test fun touchingTheOwnSection_opensAllApps() {
        assertEquals(Overlay.AllApps, NavState().indexDown(IndexSymbol.Own).overlay)
    }

    @Test fun touchingHomeSymbolOnHome_doesNotOpenAnything() {
        val s = NavState().indexDown(IndexSymbol.Home)
        assertEquals(Overlay.None, s.overlay)
        assertEquals(NavState(), s.indexUp())
    }

    @Test fun releasingOnHomeSymbolInAllApps_returnsHome() {
        val browsing = NavState().indexDown(a).indexUp()
        val s = browsing.indexDown(IndexSymbol.Home)
        assertEquals(Overlay.AllApps, s.overlay) // 触れている間は一覧のまま
        assertEquals(NavState(), s.indexUp())
    }

    @Test fun scrubbingFromHomeSymbolToALetter_opensAllApps() {
        val s = NavState().indexDown(IndexSymbol.Home).indexMove(a)
        assertEquals(Overlay.AllApps, s.overlay)
        assertEquals(a, s.touching)
    }

    @Test fun back_closesAllAppsInOneStep() {
        assertEquals(NavState(), NavState().indexDown(a).indexUp().back())
    }

    @Test fun back_isIgnoredWhileTouching_andOnHome() {
        val touching = NavState().indexDown(a)
        assertEquals(touching, touching.back())
        assertEquals(NavState(), NavState().back())
    }

    @Test fun closeAll_alwaysReturnsHome() {
        assertEquals(NavState(), NavState().indexDown(a).closeAll())
        assertEquals(NavState(), NavState().indexDown(a).indexUp().closeAll())
    }

    @Test fun indexUp_withoutTouch_isNoOp() {
        assertEquals(NavState(), NavState().indexUp())
        val b = NavState().indexDown(a).indexUp()
        assertEquals(b, b.indexUp())
    }

    @Test fun openSearch_replacesAnyOverlay() {
        assertEquals(NavState(Overlay.Search), NavState().openSearch())
        assertEquals(NavState(Overlay.Search), NavState().indexDown(a).indexUp().openSearch()) // 一覧 → 検索画面
    }

    @Test fun homeKey_togglesSearchOnHome_andClosesWhatIsOpen() {
        // SPEC-v0.2 HM7
        assertEquals(Overlay.Search, NavState().homeKey().overlay)
        assertEquals(NavState(), NavState().homeKey().homeKey())
        assertEquals(NavState(), NavState().indexDown(a).indexUp().homeKey()) // 全アプリ一覧が開いていれば閉じる
    }

    @Test fun back_closesSearchInOneStep() {
        assertEquals(NavState(), NavState().openSearch().back())
    }

    @Test fun index_isIgnoredInSearch() {
        val s = NavState().openSearch()
        assertEquals(s, s.indexDown(a))
        assertEquals(s, s.indexUp())
    }
}
