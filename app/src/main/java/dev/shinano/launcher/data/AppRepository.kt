package dev.shinano.launcher.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.util.Log
import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.AppGrouping
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * アプリの列挙と起動(F6 / F7)。`LauncherApps` のみを使い、`PackageManager` の直接走査はしない。
 * 列挙結果は不変リストごと atomic に差し替える。
 */
class AppRepository(context: Context) {
    private val appContext = context.applicationContext
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val user: UserHandle = Process.myUserHandle()

    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val apps: StateFlow<List<AppEntry>> = _apps

    /** 最初の列挙が済んだら true。列挙前の空リストと「アプリが 0 件」を区別するため。 */
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready

    private val refreshMutex = Mutex()

    // コールバックは連続して来るので、conflated に畳んで 1 本のコルーチンで再列挙する。
    private val refreshRequests = Channel<Unit>(Channel.CONFLATED)

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) = requestRefresh()
        override fun onPackageAdded(packageName: String, user: UserHandle) = requestRefresh()
        override fun onPackageChanged(packageName: String, user: UserHandle) = requestRefresh()
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = requestRefresh()
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = requestRefresh()
    }

    fun start(scope: CoroutineScope) {
        scope.launch {
            refreshRequests.receiveAsFlow().collect { refresh() }
        }
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        requestRefresh()
    }

    fun requestRefresh() {
        refreshRequests.trySend(Unit)
    }

    private suspend fun refresh() {
        refreshMutex.withLock {
            val list = withContext(Dispatchers.Default) { enumerate() }
            _apps.value = list
            _ready.value = true
            Log.i(TAG, "enumerated ${list.size} apps")
        }
    }

    private fun enumerate(): List<AppEntry> =
        launcherApps.getActivityList(null, user)
            .filterNot { it.applicationInfo.packageName == appContext.packageName } // 自アプリは全アプリ一覧の末尾専用セクション(IX8)で扱う
            .distinctBy { it.applicationInfo.packageName } // 起動口が複数あるアプリも 1 件(AppEntry は packageName 単位)
            .map {
                val label = it.label.toString()
                AppEntry(
                    packageName = it.applicationInfo.packageName,
                    label = label,
                    initial = AppGrouping.initialOf(label),
                    isSystem = it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                )
            }

    /**
     * タップ起動。失敗(アンインストール直後など)したら例外を記録し、何もせず再列挙する。
     * @return 起動を要求できたら true
     */
    fun launch(packageName: String): Boolean {
        return try {
            val info = launcherApps.getActivityList(packageName, user).firstOrNull()
                ?: throw IllegalStateException("no launcher activity for $packageName")
            launcherApps.startMainActivity(info.componentName, user, null, null)
            true
        } catch (e: Exception) {
            Log.w(TAG, "launch failed: $packageName", e)
            requestRefresh()
            false
        }
    }

    /** 長押しメニュー「アプリ情報」(S3): `LauncherApps.startAppDetailsActivity`。失敗したら記録して再列挙する。 */
    fun openAppInfo(packageName: String): Boolean {
        return try {
            val info = launcherApps.getActivityList(packageName, user).firstOrNull()
                ?: throw IllegalStateException("no launcher activity for $packageName")
            launcherApps.startAppDetailsActivity(info.componentName, user, null, null)
            true
        } catch (e: Exception) {
            Log.w(TAG, "app info failed: $packageName", e)
            requestRefresh()
            false
        }
    }

    /**
     * 長押しメニュー「削除」(S3): `Intent.ACTION_DELETE`(`package:` URI)。確認はシステムのダイアログ。
     * `REQUEST_DELETE_PACKAGES` を Manifest で宣言している。削除の反映は LauncherApps のコールバックで行う。
     */
    fun requestUninstall(packageName: String): Boolean {
        return try {
            appContext.startActivity(
                Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            true
        } catch (e: Exception) {
            Log.w(TAG, "uninstall request failed: $packageName", e)
            false
        }
    }

    /** アイコン取得用。起動口が無ければ null。 */
    fun activityInfo(packageName: String) =
        launcherApps.getActivityList(packageName, user).firstOrNull()

    private companion object {
        const val TAG = "AppRepository"
    }
}
