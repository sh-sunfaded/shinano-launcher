package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSearchTest {
    private fun app(label: String, pkg: String = "pkg.${label.lowercase().filter { it.isLetterOrDigit() }}") =
        AppEntry(pkg, label, AppGrouping.initialOf(label))

    private val apps = listOf(
        app("Maps"), app("Proton Mail"), app("Smart Connect"), app("Connect"), app("Contacts"), app("KDE Connect"),
        app("Moto"), app("Motorola Notifications"), app("Moto Secure"), app("Moto Unplugged"),
        app("シャニマス"), app("プロセカ"), app("タウンWiFi"), app("学マス"), app("ホロドリ"),
    )

    private fun labels(q: String) = AppSearch.search(apps, q).map { it.label }

    @Test fun prefixOfAnyWord_isCaseInsensitive() {
        // C-03: `ma` → Maps、Proton Mail(「Mail」の語頭)。Smart Connect は出ない(語の途中の "ma")
        assertEquals(listOf("Maps", "Proton Mail"), labels("ma"))
        assertEquals(labels("ma"), labels("MA"))
        assertEquals(listOf("Connect", "Smart Connect", "KDE Connect", "Contacts").sorted(), labels("con").sorted())
    }

    @Test fun middleOfAWord_doesNotMatch() {
        assertTrue(labels("ail").isEmpty()) // Proton Mail の "Mail" の途中
        assertFalse(labels("art").contains("Smart Connect"))
    }

    @Test fun kanaNames_matchTheirHepburnReading() {
        // SPEC-v0.2 SR3・N9
        assertEquals(listOf("シャニマス"), labels("shani"))
        assertEquals(listOf("プロセカ"), labels("puro"))
        assertEquals(listOf("タウンWiFi"), labels("taun"))
        assertEquals(listOf("タウンWiFi"), labels("wifi")) // Latin の部分は別の語
        assertEquals(listOf("ホロドリ"), labels("horo"))
    }

    @Test fun kanjiNames_doNotMatchByReading() {
        assertTrue(labels("gaku").isEmpty())
        assertTrue(labels("masu").isEmpty()) // 漢字を含む語は、かなの部分も読まない
    }

    @Test fun kanaTypedDirectly_matchesKatakanaAndHiragana() {
        assertEquals(listOf("ホロドリ"), labels("ほろ"))
        assertEquals(listOf("ホロドリ"), labels("ホロ"))
        assertEquals(listOf("学マス"), labels("学"))
    }

    @Test fun multipleTokens_mustAllMatchSomeWord() {
        assertEquals(listOf("Moto Secure"), labels("moto sec"))
        assertEquals(listOf("Moto Secure"), labels("sec moto")) // 順序は問わない
        assertTrue(labels("moto zzz").isEmpty())
    }

    @Test fun resultKeepsTheGivenOrder() {
        // SR4: 全アプリ一覧と同じ順。ここでは与えた順のまま
        assertEquals(listOf("Moto", "Motorola Notifications", "Moto Secure", "Moto Unplugged"), labels("mo"))
    }

    @Test fun emptyOrBlankQuery_hasNoResults() {
        assertTrue(labels("").isEmpty())
        assertTrue(labels("   ").isEmpty())
    }

    @Test fun fullWidthQueryIsNormalized() {
        assertEquals(listOf("タウンWiFi"), labels("ｗｉｆｉ"))
    }
}
