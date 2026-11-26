package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditFavoritesTest {
    private fun app(label: String) = AppEntry("pkg.${label.lowercase()}", label, AppGrouping.initialOf(label))
    private val apps = listOf("Alpha", "Bravo", "Charlie", "Delta", "Echo", "Foxtrot", "Golf", "Hotel", "India").map(::app)

    @Test fun selected_keepsTheSavedOrder_andSkipsUninstalled() {
        val m = EditFavorites.build(apps, listOf("pkg.echo", "pkg.gone", "pkg.alpha"), emptySet(), emptyMap())
        assertEquals(listOf("Echo", "Alpha"), m.selected.map { it.label })
    }

    @Test fun suggestions_excludeFavoritesAndHidden() {
        val m = EditFavorites.build(apps, listOf("pkg.alpha"), setOf("pkg.bravo"), emptyMap())
        assertFalse(m.suggestions.any { it.app.label == "Alpha" })
        assertFalse(m.suggestions.any { it.app.label == "Bravo" })
        assertEquals(7, m.suggestions.size)
    }

    @Test fun suggestions_areOrderedByUsage_thenLabel() {
        val usage = mapOf("pkg.golf" to 9.0, "pkg.delta" to 3.0, "pkg.echo" to 3.0)
        val m = EditFavorites.build(apps, emptyList(), emptySet(), usage)
        assertEquals(listOf("Golf", "Delta", "Echo"), m.suggestions.take(3).map { it.app.label })
        // 記録のないものは、ラベル順で後ろへ
        assertEquals(listOf("Alpha", "Bravo", "Charlie"), m.suggestions.drop(3).take(3).map { it.app.label })
    }

    @Test fun often_isTheTopFiveWithUsage_restIsRarely() {
        val usage = apps.take(7).mapIndexed { i, a -> a.packageName to (10.0 - i) }.toMap()
        val m = EditFavorites.build(apps, emptyList(), emptySet(), usage)
        assertEquals(5, m.suggestions.count { it.often })
        assertTrue(m.suggestions.take(5).all { it.often })
        assertTrue(m.suggestions.drop(5).none { it.often })
    }

    @Test fun often_neverForAppsWithoutUsage() {
        val m = EditFavorites.build(apps, emptyList(), emptySet(), mapOf("pkg.alpha" to 1.0))
        assertEquals(1, m.suggestions.count { it.often })
        assertEquals("Alpha", m.suggestions.first { it.often }.app.label)
    }

    @Test fun usageOff_isAlphabetical_andNothingIsOften() {
        val m = EditFavorites.build(apps.reversed(), emptyList(), emptySet(), usage = null)
        assertEquals(apps.map { it.label }, m.suggestions.map { it.app.label })
        assertTrue(m.suggestions.none { it.often })
    }

    @Test fun hiddenCodec_roundTrips_andReadsBrokenAsEmpty() {
        val set = setOf("p.b", "p.a")
        assertEquals(set, HiddenAppsCodec.decode(HiddenAppsCodec.encode(set)))
        assertEquals(emptySet<String>(), HiddenAppsCodec.decode(null))
        assertEquals(emptySet<String>(), HiddenAppsCodec.decode("{oops"))
        assertTrue(HiddenAppsCodec.encode(emptySet()).contains("\"version\":1"))
    }
}
