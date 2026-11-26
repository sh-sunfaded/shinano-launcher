package dev.shinano.launcher.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow

/**
 * 色指定はここだけに置く(SPEC 5.2)。
 * [LauncherColors] は白背景のドロワー(v0.3。M7 で置き換える)用。ホームは壁紙の上に直接描くので [HomeColors] を使う。
 */
object LauncherColors {
    val Background = Color.White
    val OnBackground = Color.Black
    val SubText = Color(0xFF757575)
    val Faint = Color(0xFFBDBDBD)
    val Divider = Color(0xFFE0E0E0)
    val Highlight = Color(0xFFEEEEEE)
    val Scrim = Color.Black
}

/** ホーム(壁紙を全面に透過して見せる。SPEC-v0.2 3 の 1)で使う色。文字は白、薄い影つき(HM2)。 */
object HomeColors {
    val Text = Color.White
    val SubText = Color(0xB3FFFFFF)
    val Faint = Color(0x73FFFFFF)
    val Divider = Color(0x4DFFFFFF)

    /** 押下・並べ替え中の行の角丸ハイライト(HM5)。「白い」以外は観察値がなく、不透明度は暫定。 */
    val Highlight = Color(0x38FFFFFF)

    /** 通知アクセスの導線の帯(F10)。壁紙の上でも読めるよう、暗い半透明の地を敷く。 */
    val Band = Color(0x66000000)

    /** 上端のステータスバー用グラデーションの濃い側(HM2)。濃さは観察値がなく暫定。 */
    val StatusScrim = Color(0x73000000)

    val TextShadow = Shadow(color = Color(0x66000000), offset = Offset(0f, 2f), blurRadius = 6f)
}

@Composable
fun LauncherTheme(content: @Composable () -> Unit) {
    content()
}
