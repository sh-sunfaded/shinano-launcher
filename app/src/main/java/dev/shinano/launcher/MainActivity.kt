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

    /** 最後に `onResume` したあとに `onStop` したか。別のアプリが前面にいた(ホームが画面に見えていなかった)ことを表す。 */
    private var stoppedSinceResume = false

    override fun onStop() {
        super.onStop()
        stoppedSinceResume = true
    }

    override fun onResume() {
        super.onResume()
        stoppedSinceResume = false
    }

    /**
     * ホームボタン(singleTask なので、既に起動中のこの Activity に届く。SPEC-v0.2 HM7)。
     * ホームが画面に見えていたとき(最後の `onResume` のあとに `onStop` していない)だけ、何も開いていなければ検索画面を開き、
     * 開いていれば閉じる。別のアプリから戻ってきたときは何もしない(検索画面が開いたままなら残す。SR8)。
     * 新しいインテントは、Activity が一度 pause されて(`STARTED`)から届くことも、`onStart` のあとに届くこともあるので、
     * ライフサイクルの状態そのものでは判断しない。ホームボタンのインテントは `CATEGORY_HOME` を持つ(`am start -n` だけの起動は持たない)。
     */
    override fun onNewIntent(intent: Intent) {
        val wasForeground = !stoppedSinceResume
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            ViewModelProvider(this)[HomeViewModel::class.java].onHomeKey(wasForeground)
        }
    }
}
