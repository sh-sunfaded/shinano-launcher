package dev.shinano.launcher.settings

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.shinano.launcher.ui.theme.LauncherTheme

/**
 * 設定画面(SPEC-v0.2 第5.9節 ST1〜ST6)。別の Activity(`exported=false`)で、ページの移動は中(Compose)で行い、BACK で 1 階層戻る。
 * 入り口は、長押しシートの `Shinano settings`(LP3)と、全アプリ一覧の `○` セクション(IX8)。
 */
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        setContent {
            LauncherTheme {
                SettingsHost(openHistory = intent.getBooleanExtra(EXTRA_HISTORY, false), onExit = { finish() })
            }
        }
    }

    companion object {
        private const val EXTRA_HISTORY = "history"

        /** 通知履歴を直接開く(ダイジェスト通知から)。 */
        fun historyIntent(context: Context): Intent = Intent(context, SettingsActivity::class.java).putExtra(EXTRA_HISTORY, true)

        fun start(context: Context) {
            context.startActivity(Intent(context, SettingsActivity::class.java))
        }
    }
}
