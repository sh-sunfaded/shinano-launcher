package dev.shinano.launcher.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import dev.shinano.launcher.ui.theme.SettingsColors
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsColorsTest {
    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test
    fun `every text color is readable on the surfaces it is drawn on`() {
        listOf("light" to SettingsColors.Light, "dark" to SettingsColors.Dark).forEach { (name, c) ->
            val pairs = mapOf(
                "text/bg" to (c.text to c.bg), "text/card" to (c.text to c.card), "text/tint" to (c.text to c.tint), "text/notice" to (c.text to c.notice),
                "sub/bg" to (c.sub to c.bg), "sub/card" to (c.sub to c.card),
                "accent/bg" to (c.accent to c.bg), "accent/card" to (c.accent to c.card), "accent/tint" to (c.accent to c.tint), "onAccent/accent" to (c.onAccent to c.accent),
                "danger/bg" to (c.danger to c.bg), "danger/card" to (c.danger to c.card), "danger/tint" to (c.danger to c.tint),
            )
            pairs.forEach { (pair, colors) -> val r = contrast(colors.first, colors.second); assertTrue("$name $pair $r", r >= if (pair == "danger/tint") 4.5f else 7f) }
            assertTrue("$name off/card", contrast(c.off, c.card) >= 3f)
        }
    }
}
