package dev.shinano.launcher

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.shinano.launcher.ui.HomeScreen
import dev.shinano.launcher.ui.theme.LauncherTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 壁紙の上に白い文字を直接描くので、バーのアイコンは明るい色(dark スタイル = 暗い背景用)にする(HM2)。
        // ドロワーが開いている間だけ HomeScreen 側で切り替える(M7 までドロワーは白背景のため)。
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            LauncherTheme {
                HomeScreen()
            }
        }
    }
}
