package dev.shinano.launcher

import android.app.Application
import android.content.Context
import android.util.Log

/**
 * 依存の手動組立(SPEC 6.1 / 6.2)。M0 では初期化の確認のみで、保持する依存はまだない。
 * `LauncherApp.onCreate` から必ず最初に呼ぶ(通知リスナーはプロセスごと先に起動されるため)。
 */
object AppContainer {
    private const val TAG = "AppContainer"

    @Volatile
    private var appContext: Context? = null

    val isInitialized: Boolean get() = appContext != null

    fun init(app: Application) {
        if (appContext != null) return
        appContext = app.applicationContext
        Log.i(TAG, "initialized")
    }
}
