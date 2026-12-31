package dev.shinano.launcher.settings

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dev.shinano.launcher.ui.theme.LauncherTheme
import dev.shinano.launcher.ui.theme.LocalSettingsColors
import dev.shinano.launcher.ui.theme.SettingsColors

/**
 * 設定画面。ホームとは別のタスク(`taskAffinity`・`singleTask`)で動くので、ホームや別のアプリへ移っても残り、
 * 最近使ったアプリの一覧からも、設定の入り口からも、続きに戻れる。ページの移動は中(Compose)で行い、BACK で 1 階層戻る。
 */
class SettingsActivity : ComponentActivity() {
    /** 履歴を開くように頼まれた回数。開いたままの画面にも、もう一度届く。 */
    private var historyRequests by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        if (savedInstanceState == null) receive(intent)
        setContent {
            LauncherTheme {
                CompositionLocalProvider(LocalSettingsColors provides if (isSystemInDarkTheme()) SettingsColors.Dark else SettingsColors.Light) {
                    SettingsHost(historyRequests, onExit = { finish() })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    private fun receive(intent: Intent) {
        if (intent.getBooleanExtra(EXTRA_HISTORY, false)) historyRequests++
    }

    companion object {
        private const val EXTRA_HISTORY = "history"

        /** 履歴を直接開く(まとめの通知から)。 */
        fun historyIntent(context: Context): Intent = Intent(context, SettingsActivity::class.java).putExtra(EXTRA_HISTORY, true)

        fun start(context: Context) {
            context.startActivity(Intent(context, SettingsActivity::class.java))
        }
    }
}
