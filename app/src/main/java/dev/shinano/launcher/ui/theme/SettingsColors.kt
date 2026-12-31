package dev.shinano.launcher.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * 設定画面の色。端末の明るい・暗いテーマに合わせて選ぶ。文字は、置く面に対して 7:1 以上(`SettingsColorsTest`)。
 *
 * @property bg ページの地
 * @property card 行の面
 * @property tint アイコンの下地・控えめなボタン
 * @property sub 値と説明
 * @property accent 選択中・押せる文字
 * @property onAccent [accent] の面に載る文字
 * @property notice 対応が要ることの面
 * @property danger 消す操作・エラー
 */
@Immutable
class SettingsColors(
    val bg: Color, val card: Color, val tint: Color, val text: Color, val sub: Color,
    val accent: Color, val onAccent: Color, val notice: Color, val danger: Color, val off: Color,
) {
    companion object {
        val Light = SettingsColors(
            bg = Color(0xFFEEF0F6), card = Color(0xFFFFFFFF), tint = Color(0xFFE2E6F5), text = Color(0xFF16181D), sub = Color(0xFF444A57),
            accent = Color(0xFF2F3F94), onAccent = Color(0xFFFFFFFF), notice = Color(0xFFFFE9C7), danger = Color(0xFF9B1C1C), off = Color(0xFF767C8A),
        )
        val Dark = SettingsColors(
            bg = Color(0xFF0E1014), card = Color(0xFF1D2027), tint = Color(0xFF2E3340), text = Color(0xFFF3F4F8), sub = Color(0xFFC6CAD6),
            accent = Color(0xFFBCC7FF), onAccent = Color(0xFF141B3D), notice = Color(0xFF4A3510), danger = Color(0xFFFFB4AB), off = Color(0xFF8E94A3),
        )
    }
}

val LocalSettingsColors = staticCompositionLocalOf { SettingsColors.Light }
