package dev.shinano.launcher

import android.app.Application
import android.util.Log
import dev.shinano.launcher.data.AppIconCache
import dev.shinano.launcher.data.AppRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * 依存の手動組立(SPEC 6.1 / 6.2)。
 * `LauncherApp.onCreate` から必ず最初に呼ぶ(通知リスナーはプロセスごと先に起動されるため)。
 */
object AppContainer {
    private const val TAG = "AppContainer"

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var initialized = false

    lateinit var appRepository: AppRepository
        private set
    lateinit var iconCache: AppIconCache
        private set

    val isInitialized: Boolean get() = initialized

    @Synchronized
    fun init(app: Application) {
        if (initialized) return
        val context = app.applicationContext
        appRepository = AppRepository(context)
        iconCache = AppIconCache(context, appRepository)
        appRepository.start(appScope)
        initialized = true
        Log.i(TAG, "initialized")
    }
}
