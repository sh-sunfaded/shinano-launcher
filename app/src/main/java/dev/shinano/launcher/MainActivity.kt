package dev.shinano.launcher

import android.graphics.Color
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import dev.shinano.launcher.ui.HomeViewModel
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

    /**
     * ホームボタン(singleTask なので、既に起動中のこの Activity に届く)。全アプリ一覧が開いていれば閉じてホームに戻る(HM7)。
     * ホームボタンで検索画面を開く動作は M8。
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        ViewModelProvider(this)[HomeViewModel::class.java].onHomePressed()
    }
}
