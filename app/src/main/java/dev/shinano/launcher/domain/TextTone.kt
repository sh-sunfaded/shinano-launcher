package dev.shinano.launcher.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** 壁紙の上に直接描く要素の色調(SPEC-M16 第 3 節)。`Light` は白系の文字(v0.2 と同じ)、`Dark` は濃い文字。 */
enum class Tone { Light, Dark }

/** 設定 `Text color`(SPEC-M16 TX1)。保存は `"auto" | "light" | "dark"`。壊れた値・無い値は `Auto`。 */
@Serializable
enum class TextToneSetting {
    @SerialName("auto") Auto,
    @SerialName("light") Light,
    @SerialName("dark") Dark,
}

/**
 * 色調の決め方(SPEC-M16 TX2・TX3・TX5。純粋関数。Android の型を引数に取らない)。
 *
 * - `Light` / `Dark` の固定は、壁紙の情報に関係なくその色調。
 * - `Auto`: `HINT_SUPPORTS_DARK_TEXT`([hintSupportsDarkText]。API 29 以上で取れる)があれば、それに従う(立っていれば Dark)。
 *   なければ、壁紙の主な色の相対輝度([primaryLuminance]。API 27〜28 の判定。WCAG の式は [relativeLuminance])で、
 *   **ヒステリシス**つきで決める(現在 Light なら [DARK_ABOVE] 超で Dark、現在 Dark なら [LIGHT_BELOW] 未満で Light)。
 *   どちらも null(ライブ壁紙・取得の失敗など)なら Light(v0.2 と同じ)。
 */
object TextTone {
    /** 現在 Light のとき、輝度がこの値を**超えたら** Dark へ。 */
    const val DARK_ABOVE = 0.55f

    /** 現在 Dark のとき、輝度がこの値を**下回ったら** Light へ。 */
    const val LIGHT_BELOW = 0.45f

    fun decide(
        setting: TextToneSetting,
        hintSupportsDarkText: Boolean?,
        primaryLuminance: Float?,
        previous: Tone,
    ): Tone = when (setting) {
        TextToneSetting.Light -> Tone.Light
        TextToneSetting.Dark -> Tone.Dark
        TextToneSetting.Auto -> when {
            hintSupportsDarkText != null -> if (hintSupportsDarkText) Tone.Dark else Tone.Light
            primaryLuminance != null -> when (previous) {
                Tone.Light -> if (primaryLuminance > DARK_ABOVE) Tone.Dark else Tone.Light
                Tone.Dark -> if (primaryLuminance < LIGHT_BELOW) Tone.Light else Tone.Dark
            }
            else -> Tone.Light
        }
    }

    /** WCAG の相対輝度(sRGB の各成分は 0〜1)。 */
    fun relativeLuminance(r: Float, g: Float, b: Float): Float {
        fun lin(c: Float): Double = if (c <= 0.03928f) c / 12.92 else Math.pow(((c + 0.055) / 1.055), 2.4)
        return (0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)).toFloat()
    }

    /** 2 つの相対輝度のコントラスト比(WCAG。1〜21)。 */
    fun contrastRatio(l1: Float, l2: Float): Float {
        val hi = maxOf(l1, l2)
        val lo = minOf(l1, l2)
        return (hi + 0.05f) / (lo + 0.05f)
    }
}
