package dev.shinano.launcher

import android.app.Activity
import android.graphics.Color
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.shinano.launcher.ui.WidgetEvent
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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
        // 画面の向き(SPEC-v0.2 第4節・ST4): 既定は縦固定。設定 `Allow Home Screen Rotation` が ON になったら、回転を許す(即時)。
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        lifecycleScope.launch {
            AppContainer.settingsRepository.settings.map { it.allowRotation }.distinctUntilChanged().collect { rotate ->
                requestedOrientation = if (rotate) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }
        if (savedInstanceState == null) openRequestedApp(intent)
        // ウィジェットの追加(PU4)で、システムの画面(バインドの確認ダイアログ・ウィジェットの設定画面)を開く。
        val viewModel = ViewModelProvider(this)[HomeViewModel::class.java]
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.widgetEvents.collect { event ->
                    when (event) {
                        is WidgetEvent.RequestBind -> try {
                            @Suppress("DEPRECATION")
                            startActivityForResult(event.intent, REQUEST_BIND)
                        } catch (e: ActivityNotFoundException) {
                            Log.w(TAG, "widget bind dialog not found", e)
                            viewModel.onBindResult(false)
                        }
                        is WidgetEvent.RequestConfigure -> try {
                            AppContainer.widgetHost.host.startAppWidgetConfigureActivityForResult(this@MainActivity, event.appWidgetId, 0, REQUEST_CONFIGURE, null)
                        } catch (e: RuntimeException) {
                            Log.w(TAG, "widget configure failed", e)
                            viewModel.onConfigureResult(false)
                        }
                    }
                }
            }
        }
    }

    @Deprecated("AppWidgetHost の設定画面の結果は、requestCode で受ける API しかない")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val viewModel = ViewModelProvider(this)[HomeViewModel::class.java]
        when (requestCode) {
            REQUEST_BIND -> viewModel.onBindResult(resultCode == Activity.RESULT_OK)
            REQUEST_CONFIGURE -> viewModel.onConfigureResult(resultCode == Activity.RESULT_OK)
        }
    }

    // PU5: ウィジェットの更新を受けるのは、画面が前面の間だけ。
    override fun onStart() {
        super.onStart()
        // M22: 設定してあり、前回から 1 時間たっていれば、集計を送って方針を確かめる。
        AppContainer.museSync.onHome()
        AppContainer.widgetHost.startListening()
        // M16 TX4: 壁紙の色が変わったら色調を再判定する。登録は onStart、解除は onStop。onStart でも 1 回判定する。
        AppContainer.wallpaperTone.refresh()
        AppContainer.wallpaperTone.start(android.os.Handler(android.os.Looper.getMainLooper()))
    }

    /** 最後に `onResume` したあとに `onStop` したか。別のアプリが前面にいた(ホームが画面に見えていなかった)ことを表す。 */
    private var stoppedSinceResume = false

    override fun onStop() {
        super.onStop()
        stoppedSinceResume = true
        AppContainer.widgetHost.stopListening()
        AppContainer.wallpaperTone.stop()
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
        openRequestedApp(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            ViewModelProvider(this)[HomeViewModel::class.java].onHomeKey(wasForeground)
        }
    }

    /** 再起動のあとに出し直した通知を押したとき: 元の操作は残っていないので、アプリを開く(SPEC-M18 第7節)。 */
    private fun openRequestedApp(intent: Intent) {
        intent.getStringExtra(EXTRA_OPEN_PACKAGE)?.let { AppContainer.appRepository.launch(it) }
    }

    companion object {
        const val EXTRA_OPEN_PACKAGE = "dev.shinano.launcher.open_package"
        private const val TAG = "MainActivity"
        private const val REQUEST_BIND = 0x5301
        private const val REQUEST_CONFIGURE = 0x5302
    }
}
