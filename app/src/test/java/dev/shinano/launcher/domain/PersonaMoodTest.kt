package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PersonaMoodTest {
    private val packText = File("src/main/assets/persona_lines.json").readText()
    private val pack = LinePacks.parse(packText)!!
    private val start = 20 * 60
    private val end = 4 * 60

    private fun band(h: Int, m: Int = 0, s: Int = start, e: Int = end) = Mood.timeBand(h * 60 + m, s, e)

    @Test fun bundledPack_isValid_andHasNoFacts() {
        PackSlot.entries.filter { it.required }.forEach { assertTrue(it.key, pack.lines(it).size >= LinePacks.MIN_LINES) }
        assertTrue(pack.slots.values.flatten().none { l -> l.text.any(Char::isDigit) || "{" in l.text })
        assertEquals(Expression.entries.toSet(), pack.slots.values.flatten().map { Expression.fromKey(it.expression) }.toSet())
    }

    @Test fun badPacks_areRefused() {
        val bad = listOf(
            "", "{}", packText.replace("mini_saki_pack_v1", "v2"), packText.replace("\"version\": 1", "\"version\": 0"),
            packText.replaceFirst("\"text\"", "\"extra\": 1, \"text\""), packText.replaceFirst("\"weight\": 1", "\"weight\": 0"),
            packText.replaceFirst("\"weight\": 1", "\"weight\": 101"), packText.replaceFirst("1440", "-1"), packText.replaceFirst("\"proud\"", "\"angry\""),
            packText.replace("\"focus\"", "\"other\""), packText.replaceFirst("おはよう", "あ".repeat(61)), packText.replaceFirst("おはよう", "https://a"),
            packText.replaceFirst("おはよう", "\\n"), packText.replace("補給は勝利の基本よ。", "ふう、助かったわ。"),
            packText + " ".repeat(LinePacks.MAX_BYTES),
        )
        bad.forEachIndexed { i, t -> assertNull("$i", LinePacks.parse(t)) }
        val short = LinePack(LinePacks.SCHEMA, 1, pack.slots + ("wake" to pack.lines(PackSlot.WAKE).drop(1)))
        assertNull(LinePacks.parse(kotlinx.serialization.json.Json.encodeToString(LinePack.serializer(), short)))
    }

    @Test fun timeBands() {
        assertEquals(PackSlot.SLEEP, band(3, 59))
        assertEquals(PackSlot.WAKE, band(4))
        assertEquals(PackSlot.WAKE, band(5, 59))
        assertEquals(PackSlot.MORNING, band(6))
        assertEquals(PackSlot.NOON, band(11))
        assertEquals(PackSlot.AFTERNOON, band(13))
        assertEquals(PackSlot.EVENING, band(16))
        assertEquals(PackSlot.EVENING, band(18, 59))
        assertEquals(PackSlot.SLEEP, band(19))
        assertEquals(PackSlot.SLEEP, band(23))
        // 0 時をまたがない・寝る時刻が 0 時台・時間を決めていない
        assertEquals(PackSlot.SLEEP, band(0, 30, 60, 8 * 60))
        assertEquals(PackSlot.SLEEP, band(23, 30, 30, 7 * 60))
        assertEquals(PackSlot.WAKE, band(9, 59, 60, 8 * 60))
        assertEquals(PackSlot.EVENING, band(23, 0, 0, 0))
        assertEquals(PackSlot.MORNING, band(0, 0, 0, 0))
    }

    @Test fun slot_sleepThenChargingThenFocus() {
        fun slot(h: Int, focus: Boolean, plugged: Long?) = Mood.slot(h * 60, start, end, focus, plugged)
        assertEquals(PackSlot.CHARGING, slot(9, true, 0))
        assertEquals(PackSlot.FOCUS, slot(9, true, Mood.CHARGING_MS))
        assertEquals(PackSlot.MORNING, slot(9, false, Mood.CHARGING_MS))
        assertEquals(PackSlot.CHARGING, slot(19, false, 0))
        assertEquals(PackSlot.SLEEP, slot(21, true, 0))
    }

    @Test fun nextBand() {
        fun next(h: Int, m: Int) = Mood.minutesToNextBand(h * 60 + m, start, end)
        assertEquals(60, next(8, 0))
        assertEquals(1, next(10, 59))
        assertEquals(30, next(3, 30))
        assertEquals(15, next(19, 45)) // 台詞の枠は同じでも、充電より優先する時間に入る
    }

    private val minute = 60_000L
    private fun line(t: String, weight: Int = 1, cooldown: Int = 100) = PackLine(t, weight, cooldown)

    @Test fun next_keepsTheLineForAWhile() {
        val lines = listOf(line("a"), line("b"))
        val a = MoodState().next(PackSlot.NOON, lines, 1_000_000, 0.0)
        assertEquals("a", a.line?.text)
        assertEquals(a, a.next(PackSlot.NOON, lines, 1_000_000 + Mood.KEEP_MS - 1, 0.9))
        assertEquals("b", a.next(PackSlot.NOON, lines, 1_000_000 + Mood.KEEP_MS, 0.0).line?.text)
        assertEquals("c", a.next(PackSlot.FOCUS, listOf(line("c")), 1_000_001, 0.0).line?.text)
        // 時計が戻った
        assertNotNull(a.next(PackSlot.NOON, lines, 5, 0.0).also { assertEquals(5, it.shownAt) }.line)
    }

    @Test fun next_usesWeights_andFallsBackToTheOldest() {
        val lines = listOf(line("a", 1), line("b", 3))
        assertEquals("a", MoodState().next(PackSlot.NOON, lines, 0, 0.24).line?.text)
        assertEquals("b", MoodState().next(PackSlot.NOON, lines, 0, 0.26).line?.text)
        assertEquals("b", MoodState().next(PackSlot.NOON, lines, 0, 0.9999).line?.text)
        val all = MoodState(recent = mapOf("a" to 50 * minute, "b" to 40 * minute))
        assertEquals("b", all.next(PackSlot.NOON, lines, 60 * minute, 0.0).line?.text)
        assertNull(MoodState().next(PackSlot.NOON, emptyList(), 0, 0.0).line)
    }

    /** 1 日を通して、8 本ある枠で同じ台詞が続けて出ない。 */
    @Test fun aWholeDay_doesNotRepeat() {
        var s = MoodState()
        val seen = ArrayList<String>()
        val random = java.util.Random(1)
        for (m in 0 until 24 * 60 step 5) {
            val slot = Mood.slot((m + end) % 1440, start, end, false, null)
            val n = s.next(slot, pack.lines(slot), m * minute, random.nextDouble())
            if (n != s) seen += n.line!!.text
            s = n
        }
        assertEquals(seen.size - 1, seen.zipWithNext().count { (a, b) -> a != b })
        assertTrue(seen.size >= 24)
    }

    @Test fun state_roundTrip_andBrokenIsEmpty() {
        val s = MoodState().next(PackSlot.WAKE, pack.lines(PackSlot.WAKE), 9, 0.5)
        assertEquals(s, MoodState.decode(MoodState.encode(s)))
        assertEquals(MoodState(), MoodState.decode("{oops"))
        assertEquals(MoodState(), MoodState.decode(null))
    }

    @Test fun safeMode_stopsAfterTwoEarlyCrashesInARow() {
        val once = SafeMode.afterCrash(0, 1_000)
        assertFalse(SafeMode.isStopped(once))
        assertTrue(SafeMode.isStopped(SafeMode.afterCrash(once, 59_999)))
        assertFalse(SafeMode.isStopped(SafeMode.afterCrash(once, SafeMode.WINDOW_MS)))
    }

    @Test fun config_isOnByDefault_alsoForOldData() {
        assertTrue(EditorConfigCodec.decode("""{"showCard":true}""").cardMood)
        assertFalse(EditorConfigCodec.decode(EditorConfigCodec.encode(EditorConfig(cardMood = false))).cardMood)
    }
}
