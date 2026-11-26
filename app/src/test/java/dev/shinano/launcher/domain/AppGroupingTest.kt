package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppGroupingTest {
    private fun app(label: String, pkg: String = "pkg.${label.lowercase()}") =
        AppEntry(pkg, label, AppGrouping.initialOf(label))

    @Test fun initial_ascii_isUppercased() {
        assertEquals('G', AppGrouping.initialOf("gmail"))
        assertEquals('G', AppGrouping.initialOf("Gmail"))
    }

    @Test fun initial_accent_isStripped() {
        assertEquals('E', AppGrouping.initialOf("école"))
        assertEquals('A', AppGrouping.initialOf("Ångström"))
    }

    @Test fun initial_nonLatin_isHash() {
        assertEquals('#', AppGrouping.initialOf("1Password"))
        assertEquals('#', AppGrouping.initialOf("設定"))
        assertEquals('#', AppGrouping.initialOf("_x"))
    }

    @Test fun initial_kana_isTheHepburnInitial() {
        // SPEC-v0.2 IX2: かなで始まるラベルは、読みのローマ字の頭文字
        assertEquals('K', AppGrouping.initialOf("カメラ"))
        assertEquals('H', AppGrouping.initialOf("ホロドリ"))
        assertEquals('S', AppGrouping.initialOf("シャニマス"))
        assertEquals('T', AppGrouping.initialOf("タウンWiFi"))
        assertEquals('#', AppGrouping.initialOf("学マス")) // 漢字は読めない
    }

    @Test fun initial_emptyOrBlank_isHash() {
        assertEquals('#', AppGrouping.initialOf(""))
        assertEquals('#', AppGrouping.initialOf(" a"))
    }

    @Test fun sort_isCaseInsensitive_thenByPackage() {
        val sorted = listOf(
            app("beta", "z.pkg"), app("Beta", "a.pkg"), app("alpha"),
        ).sortedWith(AppGrouping.comparator)
        assertEquals(listOf("alpha", "Beta", "beta"), sorted.map { it.label })
        assertEquals(listOf("pkg.alpha", "a.pkg", "z.pkg"), sorted.map { it.packageName })
    }

    @Test fun group_ordersHashFirstThenAtoZ_andOmitsEmpty() {
        val grouped = AppGrouping.group(listOf(app("設定"), app("zoom"), app("Calc"), app("alpha"), app("apple"), app("カメラ")))
        assertEquals(listOf('#', 'A', 'C', 'K', 'Z'), grouped.keys.toList())
        assertEquals(listOf("alpha", "apple"), grouped.getValue('A').map { it.label })
        assertEquals(listOf("カメラ"), grouped.getValue('K').map { it.label })
    }

    @Test fun group_withUsage_ordersByScoreDescending_thenByLabel() {
        val apps = listOf(app("Calendar"), app("Camera"), app("Chrome"), app("Clock"))
        val usage = mapOf("pkg.chrome" to 5.0, "pkg.clock" to 5.0, "pkg.camera" to 1.5)
        val grouped = AppGrouping.group(apps, usage)
        // 同スコアの Chrome と Clock はラベル順、記録のない Calendar は 0 として最後
        assertEquals(listOf("Chrome", "Clock", "Camera", "Calendar"), grouped.getValue('C').map { it.label })
    }

    @Test fun group_usageNull_isAlphabetical() {
        val apps = listOf(app("Clock"), app("Calendar"), app("Camera"))
        assertEquals(listOf("Calendar", "Camera", "Clock"), AppGrouping.group(apps, null).getValue('C').map { it.label })
    }

    @Test fun group_usageOnlyReordersWithinASection() {
        val apps = listOf(app("alpha"), app("Zed"))
        val grouped = AppGrouping.group(apps, mapOf("pkg.zed" to 100.0))
        assertEquals(listOf('A', 'Z'), grouped.keys.toList()) // 見出しの順は変わらない
    }

    @Test fun group_empty_isEmpty() {
        assertTrue(AppGrouping.group(emptyList()).isEmpty())
    }

    @Test fun search_isCaseInsensitiveSubstring() {
        val apps = listOf(app("Gmail"), app("Google Maps"), app("Camera"))
        assertEquals(listOf("Gmail", "Google Maps"), AppGrouping.search(apps, "MA").map { it.label })
        assertEquals(listOf("Google Maps"), AppGrouping.search(apps, "goo").map { it.label })
        assertEquals(3, AppGrouping.search(apps, "  ").size)
        assertTrue(AppGrouping.search(apps, "zzz").isEmpty())
    }
}
