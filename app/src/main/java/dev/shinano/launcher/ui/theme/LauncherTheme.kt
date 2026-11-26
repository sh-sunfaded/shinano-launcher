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

/**
 * **背景を持つ面**(ボトムシート・ポップアップカード・検索の入力帯・`Edit favorites` などの全画面・頭出しガイドの円)の上の色(SPEC-M16 第 3 節)。
 * 面が暗いので、壁紙の色調([HomeTone])にかかわらず、**白系の文字のまま**変えない。壁紙の上に直接描く要素は、ここではなく
 * [LocalHomeTone] から色を取る。
 */
object SurfaceColors {
    val Text = Color.White
    val SubText = Color(0xB3FFFFFF)
    val Faint = Color(0x73FFFFFF)
    val Divider = Color(0x4DFFFFFF)

    /** 通知アクセスの導線の帯(F10)。壁紙の上でも読めるよう、暗い半透明の地を敷く面なので、文字は白のまま。 */
    val Band = Color(0x66000000)

    val TextShadow = Shadow(color = Color(0x66000000), offset = Offset(0f, 2f), blurRadius = 6f)
}

@Composable
fun LauncherTheme(content: @Composable () -> Unit) {
    content()
}
