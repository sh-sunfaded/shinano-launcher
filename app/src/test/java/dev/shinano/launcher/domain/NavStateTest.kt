package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    private val maps = SheetTarget("pkg.maps", fromList = false)

    @Test fun longPress_opensTheSheetOnHomeAndOnTheList() {
        assertEquals(maps, NavState().openSheet(maps).sheet)
        val list = NavState().indexDown(a).indexUp()
        val withSheet = list.openSheet(SheetTarget("pkg.x", fromList = true))
        assertEquals(Overlay.AllApps, withSheet.overlay) // 下の一覧は残る
        assertEquals(true, withSheet.sheet?.fromList)
    }

    @Test fun sheet_isNotOpenedWhileTouchingTheIndex_orOnSearchAndEdit() {
        val touching = NavState().indexDown(a)
        assertEquals(touching, touching.openSheet(maps))
        assertEquals(NavState().openSearch(), NavState().openSearch().openSheet(maps))
        assertEquals(NavState().openEditFavorites(), NavState().openEditFavorites().openSheet(maps))
    }

    @Test fun back_closesOnlyTheSheet_leavingTheListOpen() {
        val s = NavState().indexDown(a).indexUp().openSheet(maps)
        val closed = s.back()
        assertEquals(null, closed.sheet)
        assertEquals(Overlay.AllApps, closed.overlay)
        assertEquals(NavState(), closed.back()) // もう 1 回で一覧が閉じる
    }

    @Test fun back_onTheSheetOverHome_returnsToPlainHome() {
        assertEquals(NavState(), NavState().openSheet(maps).back())
    }

    @Test fun homeKey_closesTheSheetAndEverythingUnderIt() {
        // HM7: 長押しシート・全アプリ一覧が開いているときは、閉じてホームに戻る(検索画面を開かない)
        assertEquals(NavState(), NavState().openSheet(maps).homeKey())
        assertEquals(NavState(), NavState().indexDown(a).indexUp().openSheet(maps).homeKey())
    }

    @Test fun index_isIgnoredWhileTheSheetIsOpen() {
        val s = NavState().openSheet(maps)
        assertEquals(s, s.indexDown(a))
    }

    @Test fun editFavorites_closesSheetAndList_andBackReturnsHome() {
        val s = NavState().indexDown(a).indexUp().openSheet(maps).openEditFavorites()
        assertEquals(NavState(Overlay.EditFavorites), s)
        assertEquals(NavState(), s.back())
        assertEquals(NavState(), s.homeKey())
        assertEquals(s, s.indexDown(a)) // 索引は編集画面の中の別の部品。ここでは遷移しない
    }

    private val reddit = PopupTarget("pkg.reddit", 498f)

    @Test fun popup_opensOnlyOnPlainHome() {
        assertEquals(reddit, NavState().openPopup(reddit).popup)
        val list = NavState().indexDown(a).indexUp()
        assertEquals(list, list.openPopup(reddit)) // 一覧の上では開かない
        assertEquals(NavState().openSearch(), NavState().openSearch().openPopup(reddit))
        val sheet = NavState().openSheet(maps)
        assertEquals(sheet, sheet.openPopup(reddit))
        val touching = NavState().indexDown(IndexSymbol.Home) // ☆ に触れている間は開かない
        assertEquals(touching, touching.openPopup(reddit))
    }

    @Test fun popup_backClosesOnlyThePopup() {
        val s = NavState().openPopup(reddit)
        assertEquals(NavState(), s.back())
    }

    @Test fun popup_homeKeyClosesItWithoutOpeningSearch() {
        assertEquals(NavState(), NavState().openPopup(reddit).homeKey())
    }

    @Test fun popup_blocksIndexAndSheet() {
        val s = NavState().openPopup(reddit)
        assertEquals(s, s.indexDown(a))
        assertEquals(s, s.openSheet(maps))
    }

    @Test fun popup_closePopup_keepsTheRestOfTheState() {
        assertEquals(NavState(), NavState().openPopup(reddit).closePopup())
    }

    // --- 返信に絞る(NT9) ---
    @Test fun reply_startNeedsAPopup() = assertEquals(NavState(), NavState().startReply("k"))

    @Test fun reply_backIsThreeStages_replyThenPopup() {
        val replying = NavState().openPopup(reddit).startReply("k1")
        assertEquals("k1", replying.popup?.replyKey)
        // 1 回目(キーボードはシステムが閉じる)のあとの BACK: 通知の一覧に戻る(カードは残る)
        val list = replying.back()
        assertEquals(reddit, list.popup)
        // もう 1 回: カードを閉じる
        assertNull(list.back().popup)
    }

    @Test fun reply_homeKeyClosesEverything() = assertEquals(NavState(), NavState().openPopup(reddit).startReply("k").homeKey())

    // --- Edit <App> pop-up と Select a widget(PU3・PU4) ---
    @Test fun editPopup_opensWithItsHost_andBackClosesIt() {
        val s = NavState().openEditPopup("pkg.reddit")
        assertEquals(Overlay.EditPopup, s.overlay)
        assertEquals("pkg.reddit", s.editPopupHost)
        assertEquals(NavState(), s.back())
    }

    @Test fun selectWidget_onlyFromEditPopup_andBackReturnsToEditPopup() {
        assertEquals(NavState(), NavState().openSelectWidget())
        val s = NavState().openEditPopup("pkg.reddit").openSelectWidget()
        assertEquals(Overlay.SelectWidget, s.overlay)
        val back = s.back()
        assertEquals(Overlay.EditPopup, back.overlay)
        assertEquals("pkg.reddit", back.editPopupHost)
        assertEquals(NavState(), back.back())
    }

    @Test fun editors_homeKeyClosesEverything_andBlockIndexAndSheet() {
        val s = NavState().openEditPopup("pkg.reddit").openSelectWidget()
        assertEquals(NavState(), s.homeKey())
        assertEquals(s, s.indexDown(IndexSymbol.heading('A')))
        assertEquals(s, s.openSheet(SheetTarget("x", false)))
    }
}
