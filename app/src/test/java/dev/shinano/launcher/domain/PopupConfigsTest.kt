package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PopupConfigsTest {
    private fun app(pkg: String, label: String = pkg, initial: Char = label.first().uppercaseChar()) = AppEntry(pkg, label, initial)

    private val reddit = app("reddit", "Reddit")
    private val line = app("line", "LINE")
    private val discord = app("discord", "Discord")
    private val mail = app("mail", "Mail")

    // --- 保存形式 ---
    @Test fun codec_roundTrip() {
        val m = mapOf("reddit" to PopupConfig(shortcutsHidden = true, apps = listOf("line"), widgets = listOf(7, 9)))
        assertEquals(m, PopupConfigs.decode(PopupConfigs.encode(m)))
    }

    @Test fun codec_defaultConfigIsNotStored() {
        val text = PopupConfigs.encode(mapOf("reddit" to PopupConfig(), "line" to PopupConfig(apps = listOf("x"))))
        assertEquals(setOf("line"), PopupConfigs.decode(text).keys)
    }

    @Test fun codec_brokenOrEmptyIsEmpty() {
        assertTrue(PopupConfigs.decode(null).isEmpty())
        assertTrue(PopupConfigs.decode("").isEmpty())
        assertTrue(PopupConfigs.decode("{not json").isEmpty())
    }

    @Test fun codec_ignoresUnknownKeys() {
        val text = """{"version":2,"future":1,"popups":{"a":{"apps":["b"],"extra":true}}}"""
        assertEquals(PopupConfig(apps = listOf("b")), PopupConfigs.decode(text)["a"])
    }

    // --- 編集 ---
    @Test fun toggleShortcuts_flips() {
        val c = PopupConfigs.toggleShortcuts(PopupConfig())
        assertTrue(c.shortcutsHidden)
        assertFalse(PopupConfigs.toggleShortcuts(c).shortcutsHidden)
    }

    @Test fun addApp_appendsOnce_neverTheHostItself() {
        var c = PopupConfig()
        c = PopupConfigs.addApp("reddit", c, "line")
        c = PopupConfigs.addApp("reddit", c, "discord")
        c = PopupConfigs.addApp("reddit", c, "line")
        c = PopupConfigs.addApp("reddit", c, "reddit")
        assertEquals(listOf("line", "discord"), c.apps)
        assertEquals(listOf("discord"), PopupConfigs.removeApp(c, "line").apps)
    }

    @Test fun widgets_addOnce_andRemove() {
        var c = PopupConfigs.addWidget(PopupConfig(), 5)
        c = PopupConfigs.addWidget(c, 5)
        c = PopupConfigs.addWidget(c, 6)
        assertEquals(listOf(5, 6), c.widgets)
        assertEquals(listOf(6), PopupConfigs.removeWidget(c, 5).widgets)
    }

    // --- 画面の組み立て ---
    @Test fun buildEdit_selectedAndSuggestions() {
        val apps = listOf(reddit, line, discord, mail)
        val usage = mapOf("mail" to 9.0, "discord" to 3.0)
        val m = PopupConfigs.buildEdit("reddit", apps, PopupConfig(apps = listOf("line")), hidden = emptySet(), usage = usage)!!
        assertEquals(reddit, m.host)
        assertTrue(m.shortcutsOn)
        assertEquals(listOf("line"), m.selectedApps.map { it.packageName })
        // 自分自身と足したアプリは出ない。使用頻度の降順。
        assertEquals(listOf("mail", "discord"), m.suggestions.map { it.app.packageName })
        assertTrue(m.suggestions.all { it.often })
    }

    @Test fun buildEdit_hiddenAppsAreNotSuggested_andShortcutsOffIsReflected() {
        val m = PopupConfigs.buildEdit("reddit", listOf(reddit, line, mail), PopupConfig(shortcutsHidden = true), hidden = setOf("line"), usage = null)!!
        assertFalse(m.shortcutsOn)
        assertEquals(listOf("mail"), m.suggestions.map { it.app.packageName })
    }

    @Test fun buildEdit_unknownHost_isNull() = assertNull(PopupConfigs.buildEdit("zzz", listOf(reddit), PopupConfig(), emptySet(), null))

    @Test fun buildEdit_selectedAppsSkipUninstalled() {
        val m = PopupConfigs.buildEdit("reddit", listOf(reddit, line), PopupConfig(apps = listOf("gone", "line")), emptySet(), null)!!
        assertEquals(listOf("line"), m.selectedApps.map { it.packageName })
    }

    @Test fun shortcutsSubtitle_firstThreeAndRemainder() {
        assertNull(PopupConfigs.shortcutsSubtitle(emptyList()))
        assertEquals("Search", PopupConfigs.shortcutsSubtitle(listOf("Search")))
        assertEquals("Search, Popular, Inbox", PopupConfigs.shortcutsSubtitle(listOf("Search", "Popular", "Inbox")))
        assertEquals("Search, Popular, Inbox +1", PopupConfigs.shortcutsSubtitle(listOf("Search", "Popular", "Inbox", "Post")))
    }

    // --- 掃除(PU5) ---
    @Test fun prune_removesUninstalledHostsAndAppsAndReportsTheirWidgets() {
        val configs = mapOf(
            "gone" to PopupConfig(widgets = listOf(1, 2)),
            "reddit" to PopupConfig(apps = listOf("line", "removed"), widgets = listOf(3)),
            "line" to PopupConfig(apps = listOf("removed")),
        )
        val (kept, widgets) = PopupConfigs.prune(configs, setOf("reddit", "line"))
        assertEquals(listOf(1, 2), widgets)
        assertEquals(setOf("reddit"), kept.keys) // line は足したアプリが消えて既定に戻る
        assertEquals(PopupConfig(apps = listOf("line"), widgets = listOf(3)), kept["reddit"])
    }

    @Test fun dropDeadWidgets_removesOnlyTheDeadOnes() {
        val configs = mapOf("a" to PopupConfig(widgets = listOf(1, 2)), "b" to PopupConfig(widgets = listOf(3)))
        val (kept, dead) = PopupConfigs.dropDeadWidgets(configs) { it != 2 && it != 3 }
        assertEquals(listOf(2, 3), dead.sorted())
        assertEquals(mapOf("a" to PopupConfig(widgets = listOf(1))), kept)
    }

    @Test fun dropDeadWidgets_nothingDead_isUnchanged() {
        val configs = mapOf("a" to PopupConfig(widgets = listOf(1)))
        val (kept, dead) = PopupConfigs.dropDeadWidgets(configs) { true }
        assertEquals(configs, kept)
        assertTrue(dead.isEmpty())
    }
}
