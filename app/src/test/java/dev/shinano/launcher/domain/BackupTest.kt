package dev.shinano.launcher.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    private val usage = UsageData(
        home = mapOf("a" to UsageEntry(3.0, 100L), "gone" to UsageEntry(1.0, 50L)),
        search = mapOf("b" to UsageEntry(2.0, 200L)),
        lastSearch = "gone",
    )

    private val doc = BackupOps.create(
        favorites = listOf("a", "b", "gone"),
        hidden = setOf("gone", "c"),
        popups = mapOf("a" to PopupConfig(shortcutsHidden = true, apps = listOf("b", "gone"), widgets = listOf(7))),
        settings = Settings(showBattery = true, iconShape = IconShape.CIRCLE),
        usage = usage,
    )

    @Test fun create_stripsWidgetIds_andKeepsTheRest() {
        assertEquals(listOf("a", "b", "gone"), doc.favorites)
        assertEquals(listOf("c", "gone"), doc.hidden)
        assertEquals(PopupConfig(shortcutsHidden = true, apps = listOf("b", "gone")), doc.popups["a"])
        assertTrue(doc.settings.showBattery)
    }

    @Test fun create_dropsPopupsThatBecomeDefault() {
        val d = BackupOps.create(emptyList(), emptySet(), mapOf("a" to PopupConfig(widgets = listOf(1))), Settings(), UsageData())
        assertTrue(d.popups.isEmpty())
    }

    @Test fun codec_roundTrip() {
        val decoded = BackupCodec.decode(BackupCodec.encode(doc))
        assertEquals(BackupDecoded.Ok(doc), decoded)
    }

    @Test fun codec_rejectsGarbageAndOtherJson() {
        assertEquals(BackupDecoded.NotBackup, BackupCodec.decode(null))
        assertEquals(BackupDecoded.NotBackup, BackupCodec.decode(""))
        assertEquals(BackupDecoded.NotBackup, BackupCodec.decode("{broken"))
        assertEquals(BackupDecoded.NotBackup, BackupCodec.decode("""{"app":"other","version":1}"""))
        assertEquals(BackupDecoded.NotBackup, BackupCodec.decode("""{"version":1,"favorites":["a"]}""")) // app が無い(既定値は書かれていない扱い)
    }

    @Test fun codec_newerVersionIsTooNew_olderOrUnknownFieldsAreFine() {
        assertEquals(BackupDecoded.TooNew, BackupCodec.decode("""{"app":"shinano-launcher","version":99}"""))
        val ok = BackupCodec.decode("""{"app":"shinano-launcher","version":1,"future":true,"favorites":["x"]}""")
        assertEquals(listOf("x"), (ok as BackupDecoded.Ok).doc.favorites)
        assertEquals(BackupDecoded.NotBackup, BackupCodec.decode("""{"app":"shinano-launcher","version":0}"""))
    }

    @Test fun filterInstalled_dropsUnknownApps_everywhere() {
        val f = BackupOps.filterInstalled(doc, setOf("a", "b", "c"))
        assertEquals(listOf("a", "b"), f.favorites)
        assertEquals(listOf("c"), f.hidden)
        assertEquals(listOf("b"), f.popups["a"]?.apps)
        assertEquals(setOf("a"), f.usage.home.keys)
        assertNull(f.usage.lastSearch)
        assertEquals(setOf("b"), f.usage.search.keys)
    }

    @Test fun filterInstalled_removesPopupOfAMissingHost() {
        assertTrue(BackupOps.filterInstalled(doc, setOf("b")).popups.isEmpty())
    }

    @Test fun mergePopups_keepsCurrentWidgets_andTakesBackupSettings() {
        val current = mapOf("a" to PopupConfig(widgets = listOf(5)), "z" to PopupConfig(widgets = listOf(6), apps = listOf("q")))
        val backup = mapOf("a" to PopupConfig(shortcutsHidden = true, apps = listOf("b")))
        val m = BackupOps.mergePopups(current, backup)
        assertEquals(PopupConfig(shortcutsHidden = true, apps = listOf("b"), widgets = listOf(5)), m["a"])
        // バックアップに無いホストは、アプリの追加は戻る(= 空)が、置いてあるウィジェットは残る。
        assertEquals(PopupConfig(widgets = listOf(6)), m["z"])
    }

    // --- Text color(M16) ---
    @Test fun backup_includesTextTone() {
        val d = BackupOps.create(emptyList(), emptySet(), emptyMap(), Settings(textTone = TextToneSetting.Dark), UsageData())
        val back = (BackupCodec.decode(BackupCodec.encode(d)) as BackupDecoded.Ok).doc
        assertEquals(TextToneSetting.Dark, back.settings.textTone)
        assertTrue(BackupCodec.encode(d).contains("\"textTone\": \"dark\""))
    }

    @Test fun backup_withoutTextTone_restoresAsAuto_withTheSameVersion() {
        // M16 より前のバックアップ(textTone がない。版番号は 1 のまま)。
        val old = """{"app":"shinano-launcher","version":1,"favorites":["a"],"settings":{"showBattery":true,"iconShape":"CIRCLE"}}"""
        val ok = BackupCodec.decode(old) as BackupDecoded.Ok
        assertEquals(TextToneSetting.Auto, ok.doc.settings.textTone)
        assertTrue(ok.doc.settings.showBattery)
        assertEquals(1, BackupCodec.VERSION)
    }

    // --- メディアの条件(MD1) ---
    private fun cand(key: String, phase: MediaRules.Phase, pausedSince: Long? = null, changed: Long = 0) =
        MediaRules.Candidate(key, phase, pausedSince, changed)

    @Test fun phase_mapsPlaybackStates() {
        assertEquals(MediaRules.Phase.PLAYING, MediaRules.phaseOf(3))
        assertEquals(MediaRules.Phase.PLAYING, MediaRules.phaseOf(6))
        assertEquals(MediaRules.Phase.PAUSED, MediaRules.phaseOf(2))
        assertEquals(MediaRules.Phase.OTHER, MediaRules.phaseOf(1)) // STOPPED
        assertEquals(MediaRules.Phase.OTHER, MediaRules.phaseOf(0)) // NONE
        assertEquals(MediaRules.Phase.OTHER, MediaRules.phaseOf(7)) // ERROR
    }

    @Test fun visible_playing_pausedWithinFiveMinutes_only() {
        val now = 10_000_000L
        assertTrue(MediaRules.visible(cand("a", MediaRules.Phase.PLAYING), now))
        assertTrue(MediaRules.visible(cand("a", MediaRules.Phase.PAUSED, pausedSince = now - 4 * 60_000L), now))
        assertTrue(!MediaRules.visible(cand("a", MediaRules.Phase.PAUSED, pausedSince = now - 5 * 60_000L), now))
        assertTrue(!MediaRules.visible(cand("a", MediaRules.Phase.PAUSED, pausedSince = null), now))
        assertTrue(!MediaRules.visible(cand("a", MediaRules.Phase.OTHER), now))
    }

    @Test fun pick_prefersPlaying_thenLatestPaused_elseNull() {
        val now = 10_000_000L
        val paused = cand("p", MediaRules.Phase.PAUSED, pausedSince = now - 60_000L, changed = now - 60_000L)
        val playing = cand("q", MediaRules.Phase.PLAYING, changed = now - 500_000L)
        val olderPaused = cand("o", MediaRules.Phase.PAUSED, pausedSince = now - 200_000L, changed = now - 200_000L)
        assertEquals("q", MediaRules.pick(listOf(paused, playing, olderPaused), now)?.key)
        assertEquals("p", MediaRules.pick(listOf(olderPaused, paused), now)?.key)
        assertNull(MediaRules.pick(listOf(cand("x", MediaRules.Phase.OTHER), cand("y", MediaRules.Phase.PAUSED, pausedSince = now - 9 * 60_000L)), now))
        assertNull(MediaRules.pick(emptyList(), now))
    }

    @Test fun icons_roundTripThroughJson() {
        val bytes = byteArrayOf(0, 1, 2, -1)
        val d = BackupOps.create(emptyList(), emptySet(), emptyMap(), Settings(), UsageData(), BackupOps.encodeIcons(mapOf("com.a" to bytes)))
        val back = (BackupCodec.decode(BackupCodec.encode(d)) as BackupDecoded.Ok).doc
        assertArrayEquals(bytes, BackupOps.decodeIcons(back.icons!!).getValue("com.a"))
    }

    @Test fun backup_withoutIcons_isNull_soCurrentIconsAreKept() {
        val old = """{"app":"shinano-launcher","version":1,"favorites":["a"]}"""
        assertNull((BackupCodec.decode(old) as BackupDecoded.Ok).doc.icons)
    }

    @Test fun icons_dropBrokenValuesAndBadNames() {
        val decoded = BackupOps.decodeIcons(mapOf("com.ok" to "AAEC", "com.broken" to "!!!", "../evil" to "AAEC"))
        assertEquals(setOf("com.ok"), decoded.keys)
    }

    @Test fun filterInstalled_dropsIconsOfMissingApps() {
        val d = BackupOps.create(emptyList(), emptySet(), emptyMap(), Settings(), UsageData(), mapOf("a" to "AA==", "gone" to "AA=="))
        assertEquals(setOf("a"), BackupOps.filterInstalled(d, setOf("a")).icons?.keys)
    }

    @Test fun iconShapes_roundTrip_andDropUnknownValues() {
        val d = BackupOps.create(emptyList(), emptySet(), emptyMap(), Settings(), UsageData(), iconShapes = mapOf("a" to CustomIconShape.ROUND))
        val back = (BackupCodec.decode(BackupCodec.encode(d)) as BackupDecoded.Ok).doc
        assertEquals(mapOf("a" to CustomIconShape.ROUND), BackupOps.decodeShapes(back.iconShapes!!))
        assertTrue(BackupOps.decodeShapes(mapOf("a" to "star")).isEmpty())
    }
}
