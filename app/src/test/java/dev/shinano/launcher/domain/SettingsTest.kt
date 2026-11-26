package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTest {
    @Test fun defaults_matchTheSpec() {
        val s = Settings()
        assertTrue(s.homeNotifications)
        assertFalse(s.mediaPlayer)
        assertTrue(s.suggestOftenUsed)
        assertTrue(s.sortByUsage)
        assertTrue(s.smartSuggestions)
        assertTrue(s.swipeUpSmartSearch)
        assertEquals(IconShape.DEFAULT, s.iconShape)
        assertFalse(s.showBattery)
        assertFalse(s.allowRotation)
        assertTrue(s.allowHaptics)
    }

    @Test fun codec_roundTrip() {
        val s = Settings(homeNotifications = false, mediaPlayer = true, iconShape = IconShape.DOTS, showBattery = true, allowHaptics = false)
        assertEquals(s, SettingsCodec.decode(SettingsCodec.encode(s)))
    }

    @Test fun codec_brokenOrEmpty_isDefault() {
        assertEquals(Settings(), SettingsCodec.decode(null))
        assertEquals(Settings(), SettingsCodec.decode(""))
        assertEquals(Settings(), SettingsCodec.decode("{oops"))
    }

    @Test fun codec_unknownKeysIgnored_unknownShapeFallsBack() {
        val text = """{"version":3,"future":1,"settings":{"showBattery":true,"iconShape":"HEXAGON","newThing":5}}"""
        val s = SettingsCodec.decode(text)
        assertTrue(s.showBattery)
        assertEquals(IconShape.DEFAULT, s.iconShape)
        assertTrue(s.homeNotifications) // 書かれていない項目は既定値
    }

    // --- 提案アプリ ---
    private fun app(pkg: String, label: String = pkg, system: Boolean = false) = AppEntry(pkg, label, label.first().uppercaseChar(), isSystem = system)

    @Test fun suggested_highestScore_notFavoriteHiddenOrSystem() {
        val apps = listOf(app("fav"), app("hid"), app("sys", system = true), app("a"), app("b"))
        val scores = mapOf("fav" to 50.0, "hid" to 40.0, "sys" to 30.0, "a" to 5.0, "b" to 9.0)
        assertEquals("b", SuggestedApp.pick(apps, setOf("fav"), setOf("hid"), scores)?.packageName)
    }

    @Test fun suggested_belowMinScore_isNull() {
        assertNull(SuggestedApp.pick(listOf(app("a")), emptySet(), emptySet(), mapOf("a" to 0.99)))
        assertEquals("a", SuggestedApp.pick(listOf(app("a")), emptySet(), emptySet(), mapOf("a" to 1.0))?.packageName)
    }

    @Test fun suggested_tieBreaksByLabel_andNoCandidatesIsNull() {
        val apps = listOf(app("z", "Zed"), app("m", "Mail"))
        assertEquals("m", SuggestedApp.pick(apps, emptySet(), emptySet(), mapOf("z" to 3.0, "m" to 3.0))?.packageName)
        assertNull(SuggestedApp.pick(emptyList(), emptySet(), emptySet(), emptyMap()))
    }

    // --- Text color(M16) ---
    @Test fun textTone_defaultIsAuto_andRoundTrips() {
        assertEquals(TextToneSetting.Auto, Settings().textTone)
        for (t in TextToneSetting.values()) assertEquals(t, SettingsCodec.decode(SettingsCodec.encode(Settings(textTone = t))).textTone)
    }

    @Test fun textTone_isStoredAsLowercaseStrings() {
        val text = SettingsCodec.encode(Settings(textTone = TextToneSetting.Dark))
        assertTrue(text.contains("\"textTone\":\"dark\""))
    }

    @Test fun textTone_brokenOrMissingValueIsAuto() {
        assertEquals(TextToneSetting.Auto, SettingsCodec.decode("""{"version":1,"settings":{"textTone":"purple","showBattery":true}}""").textTone)
        assertEquals(TextToneSetting.Auto, SettingsCodec.decode("""{"version":1,"settings":{"textTone":5}}""").textTone)
        assertEquals(TextToneSetting.Auto, SettingsCodec.decode("""{"version":1,"settings":{"showBattery":true}}""").textTone)
        // 壊れた値があっても、ほかの項目は読める。
        assertTrue(SettingsCodec.decode("""{"version":1,"settings":{"textTone":"purple","showBattery":true}}""").showBattery)
    }
}
