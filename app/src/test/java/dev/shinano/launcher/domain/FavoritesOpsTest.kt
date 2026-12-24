package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoritesOpsTest {
    @Test fun add_appendsToEnd_andIgnoresDuplicates() {
        assertEquals(listOf("a", "b"), FavoritesOps.add(listOf("a"), "b"))
        assertEquals(listOf("a", "b"), FavoritesOps.add(listOf("a", "b"), "a"))
    }

    @Test fun remove_dropsOnlyTarget() {
        assertEquals(listOf("a", "c"), FavoritesOps.remove(listOf("a", "b", "c"), "b"))
        assertEquals(listOf("a"), FavoritesOps.remove(listOf("a"), "zzz"))
    }

    @Test fun move_down_up_andNoOps() {
        val l = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), FavoritesOps.move(l, 0, 2))
        assertEquals(listOf("d", "a", "b", "c"), FavoritesOps.move(l, 3, 0))
        assertEquals(l, FavoritesOps.move(l, 1, 1))
        assertEquals(l, FavoritesOps.move(l, -1, 2))
        assertEquals(l, FavoritesOps.move(l, 0, 4))
    }

    @Test fun prune_keepsOrderOfInstalled() {
        assertEquals(listOf("c", "a"), FavoritesOps.prune(listOf("c", "x", "a"), setOf("a", "c")))
    }

    @Test fun codec_roundTrip_keepsOrder() {
        val l = listOf("com.z.app", "com.a.app", "dev.m.app")
        assertEquals(l, FavoritesCodec.decode(FavoritesCodec.encode(l)))
    }

    @Test fun codec_format_isSingleLineJson() {
        assertEquals("""{"entries":[{"pkg":"a.b"},{"pkg":"c.d"}]}""", FavoritesCodec.encode(listOf("a.b", "c.d")))
        assertEquals("""{"entries":[]}""", FavoritesCodec.encode(emptyList()))
    }

    @Test fun codec_decode_toleratesBadInput() {
        assertTrue(FavoritesCodec.decode(null).isEmpty())
        assertTrue(FavoritesCodec.decode("").isEmpty())
        assertTrue(FavoritesCodec.decode("not json").isEmpty())
        assertTrue(FavoritesCodec.decode("""{"entries":"x"}""").isEmpty())
    }

    @Test fun codec_decode_ignoresUnknownKeys_andDedupes() {
        assertEquals(
            listOf("a", "b"),
            FavoritesCodec.decode("""{"v":2,"entries":[{"pkg":"a","x":1},{"pkg":"b"},{"pkg":"a"}]}"""),
        )
    }

    @Test fun onHome_showsTheFirstEight() {
        val many = (1..10).map { "p$it" }
        assertEquals(many.subList(0, 8), FavoritesOps.onHome(many))
        assertEquals(listOf("a"), FavoritesOps.onHome(listOf("a")))
    }
}
