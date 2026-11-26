package dev.shinano.launcher.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import dev.shinano.launcher.domain.Tone

/**
 * 壁紙の上に**直接描く**要素の色(SPEC-M16 第 3 節 TN1〜TN10)。[Tone.Light] は v0.2 と同じ(白系の文字・暗い影・暗い幕)、
 * [Tone.Dark] は明るい壁紙用(濃い文字・影なし・白い幕)。1 か所から [LocalHomeTone] で配る。
 *
 * 背景を持つ面(シート・カード・入力帯・全画面の編集画面)は、この色を使わず [SurfaceColors] の白のまま。
 *
 * @property text 主な文字(TN1)。時計・日付・行のラベル・一覧の見出し・索引・通知の行・メディアの曲名・`Dots` の点(TN8)
 * @property subText 副次の文字(TN2)。主な文字と同じ色に、現行の白と同じ透明度
 * @property shadowColor 文字の影の色(TN3)。Dark では透明(影なし)
 * @property statusScrim 上端 0〜105 dp のグラデーションの濃い側(TN4)
 * @property veil 全アプリ一覧・検索画面の背景の幕の色(TN5。不透明度は呼び出し側が掛ける)
 * @property highlight 押下ハイライト・波紋(TN7)
 */
@Immutable
class HomeTone(
    val tone: Tone,
    val text: Color,
    val subText: Color,
    val faint: Color,
    val divider: Color,
    val highlight: Color,
    val shadowColor: Color,
    val statusScrim: Color,
    val veil: Color,
) {
    /** 文字の影(TN3)。ほぼ透明になったら null(影なし)。 */
    val shadow: Shadow? get() = if (shadowColor.alpha > 0.002f) Shadow(color = shadowColor, offset = Offset(0f, 2f), blurRadius = 6f) else null

    companion object {
        private const val SUB_ALPHA = 0xB3 / 255f
        private const val FAINT_ALPHA = 0x73 / 255f
        private const val DIVIDER_ALPHA = 0x4D / 255f
        private val DarkInk = Color(0xFF14181F)

        /** Light の値は、v0.2 の現行の値のまま(後退なし)。 */
        val Light = target(Tone.Light)
        val Dark = target(Tone.Dark)

        fun target(tone: Tone): HomeTone = when (tone) {
            Tone.Light -> HomeTone(
                tone = Tone.Light,
                text = Color.White,
                subText = Color(0xB3FFFFFF),
                faint = Color(0x73FFFFFF),
                divider = Color(0x4DFFFFFF),
                highlight = Color(0x38FFFFFF),
                shadowColor = Color(0x66000000),
                statusScrim = Color(0x73000000),
                veil = Color.Black,
            )
            Tone.Dark -> HomeTone(
                tone = Tone.Dark,
                text = DarkInk,
                subText = DarkInk.copy(alpha = SUB_ALPHA),
                faint = DarkInk.copy(alpha = FAINT_ALPHA),
                divider = DarkInk.copy(alpha = DIVIDER_ALPHA),
                // TN7: 黒、不透明度 0.12(暫定)
                highlight = Color.Black.copy(alpha = 0.12f),
                shadowColor = Color(0x00000000),
                // TN4: 白のグラデーション。不透明度は現行(0x73)の 0.6 倍(暫定)
                statusScrim = Color.White.copy(alpha = 0x73 / 255f * 0.6f),
                // TN5: 白(不透明度は現行と同じ。暫定)
                veil = Color.White,
            )
        }
    }
}

/** 壁紙の上に直接描く要素の色。既定は Light(v0.2 と同じ)。 */
val LocalHomeTone = compositionLocalOf { HomeTone.Light }

/**
 * 色調が変わるとき、色を **300 ms** で補間する(TN の末尾。`animateColorAsState`)。補間の間は、色を読む文字などだけが再コンポーズされ、
 * 画面全体は組み直されない。
 */
@Composable
fun animatedHomeTone(tone: Tone): HomeTone {
    val t = HomeTone.target(tone)
    val spec = tween<Color>(durationMillis = TONE_MILLIS)
    val text by animateColorAsState(t.text, spec, label = "toneText")
    val subText by animateColorAsState(t.subText, spec, label = "toneSub")
    val faint by animateColorAsState(t.faint, spec, label = "toneFaint")
    val divider by animateColorAsState(t.divider, spec, label = "toneDivider")
    val highlight by animateColorAsState(t.highlight, spec, label = "toneHighlight")
    val shadow by animateColorAsState(t.shadowColor, spec, label = "toneShadow")
    val scrim by animateColorAsState(t.statusScrim, spec, label = "toneScrim")
    val veil by animateColorAsState(t.veil, spec, label = "toneVeil")
    return HomeTone(tone, text, subText, faint, divider, highlight, shadow, scrim, veil)
}

const val TONE_MILLIS = 300

/**
 * 背景を持つ暗い面(シート・カード・全画面の編集画面など)の内側では、壁紙の色調にかかわらず Light(白系)に固定する。
 * 面の中のアイコンの `Dots` の点([HomeTone.text])なども、白のままにするため。
 */
@Composable
fun OnDarkSurface(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalHomeTone provides HomeTone.Light, content = content)
}
