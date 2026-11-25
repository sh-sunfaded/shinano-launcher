package dev.shinano.launcher.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** 色指定はここだけに置く(SPEC 5.2)。白背景・黒文字、暗色テーマには追従しない。 */
object LauncherColors {
    val Background = Color.White
    val OnBackground = Color.Black
    val SubText = Color(0xFF757575)
    val Faint = Color(0xFFBDBDBD)
    val Divider = Color(0xFFE0E0E0)
    val Highlight = Color(0xFFEEEEEE)
    val Scrim = Color.Black
}

@Composable
fun LauncherTheme(content: @Composable () -> Unit) {
    content()
}
