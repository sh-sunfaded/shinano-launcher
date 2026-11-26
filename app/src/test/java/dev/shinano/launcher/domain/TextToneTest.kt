package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextToneTest {
    private val auto = TextToneSetting.Auto

    // --- 固定は、入力に関係なく固定 ---
    @Test fun light_isAlwaysLight() {
        for (hint in listOf(true, false, null)) for (lum in listOf(0.0f, 0.9f, null)) for (prev in Tone.values()) {
            assertEquals(Tone.Light, TextTone.decide(TextToneSetting.Light, hint, lum, prev))
        }
    }

    @Test fun dark_isAlwaysDark() {
        for (hint in listOf(true, false, null)) for (lum in listOf(0.0f, 0.9f, null)) for (prev in Tone.values()) {
            assertEquals(Tone.Dark, TextTone.decide(TextToneSetting.Dark, hint, lum, prev))
        }
    }

    // --- Auto: ヒントが優先 ---
    @Test fun auto_hintTrue_isDark_hintFalse_isLight() {
        assertEquals(Tone.Dark, TextTone.decide(auto, true, null, Tone.Light))
        assertEquals(Tone.Light, TextTone.decide(auto, false, null, Tone.Dark))
    }

    @Test fun auto_hintWinsOverLuminance() {
        assertEquals(Tone.Light, TextTone.decide(auto, false, 0.9f, Tone.Dark))
        assertEquals(Tone.Dark, TextTone.decide(auto, true, 0.1f, Tone.Light))
    }

    // --- Auto: ヒントなしは輝度 ---
    @Test fun auto_noHint_bright_isDark_dim_isLight() {
        assertEquals(Tone.Dark, TextTone.decide(auto, null, 0.7f, Tone.Light))
        assertEquals(Tone.Light, TextTone.decide(auto, null, 0.3f, Tone.Light))
        assertEquals(Tone.Light, TextTone.decide(auto, null, 0.3f, Tone.Dark))
    }

    // --- ヒステリシス(TX3) ---
    @Test fun hysteresis_fromLight() {
        assertEquals(Tone.Light, TextTone.decide(auto, null, 0.5f, Tone.Light)) // 0.55 以下は Light のまま
        assertEquals(Tone.Light, TextTone.decide(auto, null, 0.55f, Tone.Light))
        assertEquals(Tone.Dark, TextTone.decide(auto, null, 0.6f, Tone.Light))
    }

    @Test fun hysteresis_fromDark() {
        assertEquals(Tone.Dark, TextTone.decide(auto, null, 0.5f, Tone.Dark)) // 0.45 以上は Dark のまま
        assertEquals(Tone.Dark, TextTone.decide(auto, null, 0.45f, Tone.Dark))
        assertEquals(Tone.Light, TextTone.decide(auto, null, 0.4f, Tone.Dark))
    }

    @Test fun hysteresis_doesNotApplyToTheHint() {
        // ヒントは前の状態に関係なく、そのとおりに切り替わる。
        assertEquals(Tone.Light, TextTone.decide(auto, false, null, Tone.Dark))
        assertEquals(Tone.Dark, TextTone.decide(auto, true, null, Tone.Light))
    }

    // --- 何も取れないときは Light(v0.2 と同じ) ---
    @Test fun auto_allNull_isLight() {
        assertEquals(Tone.Light, TextTone.decide(auto, null, null, Tone.Light))
        assertEquals(Tone.Light, TextTone.decide(auto, null, null, Tone.Dark))
    }

    // --- 輝度・コントラストの式 ---
    @Test fun luminance_blackWhiteAndMidGray() {
        assertEquals(0f, TextTone.relativeLuminance(0f, 0f, 0f), 1e-6f)
        assertEquals(1f, TextTone.relativeLuminance(1f, 1f, 1f), 1e-4f)
        assertEquals(0.2140f, TextTone.relativeLuminance(0.5f, 0.5f, 0.5f), 1e-3f)
    }

    @Test fun contrast_blackOnWhite_is21_sameColor_is1() {
        assertEquals(21f, TextTone.contrastRatio(1f, 0f), 1e-3f)
        assertEquals(21f, TextTone.contrastRatio(0f, 1f), 1e-3f)
        assertEquals(1f, TextTone.contrastRatio(0.4f, 0.4f), 1e-6f)
        assertTrue(TextTone.contrastRatio(0.9f, 0.05f) > 4.5f)
    }
}
