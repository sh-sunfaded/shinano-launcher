package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRowsTest {
    private fun app(label: String) = AppEntry("pkg.${label.lowercase()}", label, AppGrouping.initialOf(label))
    private val apps = listOf("Calculator", "Calendar", "Camera", "Maps", "Messages", "Moto", "Notes", "Settings", "Vibe", "Weather").map(::app)

    @Test fun query_appRowsKeepOrder_andOnlyTheFirstHasTheOpenHint() {
        val rows = SearchRows.build(apps, "ca", emptyMap(), null)
        assertEquals(listOf("Calculator", "Calendar", "Camera"), rows.filterIsInstance<SearchRow.App>().map { it.app.label })
        assertEquals(Subtitle.TapSearchToOpen, (rows[0] as SearchRow.App).subtitle)
        assertNull((rows[1] as SearchRow.App).subtitle)
    }

    @Test fun query_math_putsTheCalculatorRowFirst() {
        val rows = SearchRows.build(apps, "2^10", emptyMap(), null)
        assertEquals(SearchRow.Calc("1,024"), rows[0])
        assertEquals(1, rows.size) // 一致するアプリがなければ電卓の行だけ
    }

    @Test fun query_math_andAppMatchesTogether() {
        // `1+1` は電卓の行のみ。アプリ名が数字で始まるものがあれば、続けて出る
        val withDigits = apps + app("1+1 Counter")
        val rows = SearchRows.build(withDigits, "1+1", emptyMap(), null)
        assertEquals(SearchRow.Calc("2"), rows[0])
        assertEquals("1+1 Counter", (rows[1] as SearchRow.App).app.label)
    }

    @Test fun query_noMatch_isEmpty() {
        assertTrue(SearchRows.build(apps, "zzz", emptyMap(), null).isEmpty())
    }

    @Test fun emptyQuery_showsLastResultThenFrequentlySearched() {
        val usage = mapOf("pkg.maps" to 5.0, "pkg.vibe" to 4.0, "pkg.settings" to 3.0, "pkg.moto" to 1.0)
        val rows = SearchRows.build(apps, "", usage, lastSearch = "pkg.vibe")
        val labels = rows.filterIsInstance<SearchRow.App>().map { it.app.label to it.subtitle }
        // Last result は 1 件。Frequently searched には、Last result のアプリを重ねて出さない
        assertEquals(
            listOf(
                "Vibe" to Subtitle.LastResult,
                "Maps" to Subtitle.FrequentlySearched,
                "Settings" to Subtitle.FrequentlySearched,
                "Moto" to Subtitle.FrequentlySearched,
            ),
            labels,
        )
    }

    @Test fun emptyQuery_frequentIsCappedAtSix_andSkipsAppsNeverSearched() {
        val usage = apps.take(8).mapIndexed { i, a -> a.packageName to (10.0 - i) }.toMap()
        val rows = SearchRows.build(apps, " ", usage, lastSearch = null)
        assertEquals(SearchRows.FREQUENT_COUNT, rows.size)
        assertTrue(rows.none { (it as SearchRow.App).app.label == "Weather" })
    }

    @Test fun emptyQuery_withNoHistory_isEmpty() {
        assertTrue(SearchRows.build(apps, "", emptyMap(), null).isEmpty())
    }

    @Test fun emptyQuery_lastResultThatIsNoLongerInstalled_isIgnored() {
        val rows = SearchRows.build(apps, "", mapOf("pkg.maps" to 1.0), lastSearch = "pkg.gone")
        assertEquals(listOf(Subtitle.FrequentlySearched), rows.map { (it as SearchRow.App).subtitle })
    }

    @Test fun emptyQuery_smartSuggestionsOff_isEmpty() {
        assertTrue(SearchRows.build(apps, "", mapOf("pkg.maps" to 1.0), "pkg.maps", suggestionsEnabled = false).isEmpty())
    }
}
