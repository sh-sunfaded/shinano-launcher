package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PopupPlacementTest {
    private val h = 960f

    @Test fun height_threeShortcuts_is226_fourIs280() {
        // SPEC-v0.2 PU2: 見出し 48 dp + 項目数 × 54 dp + 余白 16 dp
        assertEquals(226f, PopupPlacement.height(3), 0.01f)
        assertEquals(280f, PopupPlacement.height(4), 0.01f)
        assertEquals(64f, PopupPlacement.height(0), 0.01f)
    }

    @Test fun height_isCappedAt500() {
        assertEquals(500f, PopupPlacement.height(20), 0.01f)
        assertEquals(500f, PopupPlacement.height(9), 0.01f) // 48 + 9×54 + 16 = 550 → 500
    }

    @Test fun top_deepSeekExample_rowCenter386_clampsToTop302() {
        // 観察 D-01: 行の中央 386 dp、3 件(226 dp) → カード 302〜528 dp(上端で止まる)
        val top = PopupPlacement.top(386f, PopupPlacement.height(3), h)
        assertEquals(302f, top, 0.01f)
        assertEquals(528f, top + PopupPlacement.height(3), 0.01f)
    }

    @Test fun top_redditExample_rowCenter498_isCentredOnTheRow() {
        // 観察 D-01: 行の中央 498 dp、4 件(280 dp) → カード 358〜638 dp(中央 498 dp)
        val top = PopupPlacement.top(498f, PopupPlacement.height(4), h)
        assertEquals(358f, top, 0.01f)
        assertEquals(638f, top + PopupPlacement.height(4), 0.01f)
    }

    @Test fun top_nearTheBottom_isPushedUpToKeep40dpMargin() {
        // E-02: LINE の行(下の方)でも、下端は画面の下端から 40 dp(= 920 dp)で止まる
        val height = PopupPlacement.height(9) // 500 dp
        val top = PopupPlacement.top(850f, height, h)
        assertEquals(420f, top, 0.01f)
        assertEquals(920f, top + height, 0.01f)
    }

    @Test fun top_capHeightCard_atTheTopRow_startsAt302() {
        // E-02: 通知が多くて上限(500 dp)に達したカードは、Reddit の行(中央 498 dp 付近)でも 302 dp から
        assertEquals(302f, PopupPlacement.top(386f, 500f, h), 0.01f)
        assertEquals(302f + 0f, PopupPlacement.top(498f, 500f, h), 0.01f) // 498 − 250 = 248 → 302
    }

    @Test fun top_smallScreen_prefersTheMinimumTop() {
        // 画面が低くてカードが入りきらないときは、上端(302 dp)を優先する
        assertEquals(302f, PopupPlacement.top(400f, 500f, 700f), 0.01f)
    }

    @Test fun columnConstants_matchTheObservedCard() {
        assertEquals(40f, PopupPlacement.LEFT, 0.01f)
        assertEquals(352f, PopupPlacement.WIDTH, 0.01f)
        assertEquals(432f - 40f, PopupPlacement.LEFT + PopupPlacement.WIDTH, 0.01f) // 右端は x=392(画面の右から 40 dp)
    }

    @Test fun notificationHeight_matchesObservedE02() {
        // 観察 E-02: 本文 1 行+ボタンで 142 dp、2 行+ボタンで 164 dp
        assertEquals(142f, PopupPlacement.notificationHeight(1, hasButtons = true), 0.01f)
        assertEquals(164f, PopupPlacement.notificationHeight(2, hasButtons = true), 0.01f)
        assertEquals(98f, PopupPlacement.notificationHeight(1, hasButtons = false), 0.01f)
    }

    @Test fun topAboveKeyboard_bottomEdgeIs16dpAboveTheKeyboard() {
        // NT9: カードの下端 = キーボードの上端の 16 dp 上
        val height = 240f
        val top = PopupPlacement.topAboveKeyboard(height, 960f, 300f)
        assertEquals(404f, top, 0.01f)
        assertEquals(960f - 300f - 16f, top + height, 0.01f)
    }

    @Test fun topAboveKeyboard_neverGoesAboveTheScreen() =
        assertEquals(0f, PopupPlacement.topAboveKeyboard(900f, 960f, 300f), 0.01f)
}
