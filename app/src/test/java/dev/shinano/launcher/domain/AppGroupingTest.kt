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
        assertEquals('#', AppGrouping.initialOf("カメラ"))
        assertEquals('#', AppGrouping.initialOf("設定"))
        assertEquals('#', AppGrouping.initialOf("_x"))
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

    @Test fun group_ordersHeadingsAtoZThenHash_andOmitsEmpty() {
        val grouped = AppGrouping.group(listOf(app("カメラ"), app("zoom"), app("Calc"), app("alpha"), app("apple")))
        assertEquals(listOf('A', 'C', 'Z', '#'), grouped.keys.toList())
        assertEquals(listOf("alpha", "apple"), grouped.getValue('A').map { it.label })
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
