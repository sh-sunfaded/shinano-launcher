package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BarAppearanceTest {
    private val sheet = SheetTarget("pkg.x", fromList = false)
    private val popup = PopupTarget("pkg.x", 300f)

    private val everyState: List<NavState> = listOf(
        NavState(),
        NavState(Overlay.AllApps),
        NavState(Overlay.Search),
        NavState(Overlay.EditFavorites),
        NavState(Overlay.EditPopup, editPopupHost = "pkg.x"),
        NavState(Overlay.SelectWidget, editPopupHost = "pkg.x"),
        NavState(sheet = sheet),
        NavState(popup = popup),
        NavState(Overlay.AllApps, sheet = sheet),
        NavState(Overlay.None, index = IndexPhase.Touching(IndexSymbol.heading('A'))),
    )

    @Test fun light_isAlwaysLight_inEveryState() {
        for (nav in everyState) assertFalse("nav=$nav", BarAppearance.darkIcons(Tone.Light, nav))
    }

    @Test fun dark_onHomeOnly_isDark() {
        assertTrue(BarAppearance.darkIcons(Tone.Dark, NavState()))
    }

    @Test fun dark_isLightWhenAnySheetOrPopupOrEditorIsShown() {
        assertFalse(BarAppearance.darkIcons(Tone.Dark, NavState(popup = popup)))
        assertFalse(BarAppearance.darkIcons(Tone.Dark, NavState(sheet = sheet)))
        assertFalse(BarAppearance.darkIcons(Tone.Dark, NavState(Overlay.EditFavorites)))
        assertFalse(BarAppearance.darkIcons(Tone.Dark, NavState(Overlay.EditPopup, editPopupHost = "pkg.x")))
        assertFalse(BarAppearance.darkIcons(Tone.Dark, NavState(Overlay.SelectWidget, editPopupHost = "pkg.x")))
    }

    @Test fun dark_isLightOnAllAppsAndSearch_becauseHomeIsNotDirectlyVisible() {
        assertFalse(BarAppearance.darkIcons(Tone.Dark, NavState(Overlay.AllApps)))
        assertFalse(BarAppearance.darkIcons(Tone.Dark, NavState(Overlay.Search)))
    }

    @Test fun dark_staysDarkWhileTouchingTheIndexOnHome() {
        // 索引に触れている最中も、ホームの上に一覧が重なる前は(overlay が None の)ホーム扱い。
        assertTrue(BarAppearance.darkIcons(Tone.Dark, NavState(Overlay.None, index = IndexPhase.Touching(IndexSymbol.heading('A')))))
    }

    @Test fun homeVisible_matchesTheRule() {
        assertEquals(true, BarAppearance.homeVisible(NavState()))
        assertEquals(false, BarAppearance.homeVisible(NavState(sheet = sheet)))
        assertEquals(false, BarAppearance.homeVisible(NavState(popup = popup)))
        assertEquals(false, BarAppearance.homeVisible(NavState(Overlay.Search)))
    }
}
