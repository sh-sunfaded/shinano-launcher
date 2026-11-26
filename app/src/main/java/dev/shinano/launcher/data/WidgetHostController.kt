package dev.shinano.launcher.data

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.util.Log

/** `Select a widget` の 1 件(PU4)。[info] は提供元の情報、[label] はウィジェット名、[sizeCells] は `2 × 2` のような大きさの表記。 */
class WidgetProvider(val info: AppWidgetProviderInfo, val label: String, val sizeCells: String) {
    val component: ComponentName get() = info.provider
    val packageName: String get() = info.provider.packageName
}

/** `Select a widget` の一覧の 1 行: ウィジェットを持つアプリと、そのウィジェット。 */
class WidgetApp(val packageName: String, val providers: List<WidgetProvider>)

/**
 * ウィジェットホスト(SPEC-v0.2 PU4・PU5、根拠 F-03)。`AppWidgetHost` でシステムのウィジェットを置く。マニフェストに特別な権限は足さない。
 *
 * 追加の流れ: [allocate] → [bindIfAllowed](不可なら [bindIntent] で `ACTION_APPWIDGET_BIND` のシステム確認ダイアログ)→
 * 設定画面があれば Activity から `startAppWidgetConfigureActivityForResult`(MainActivity の役目)→ 確定したら ID を保存する。
 * 途中でやめた・失敗したときは [delete] で ID を返す。[startListening] は画面が前面の間だけ呼ぶ。
 */
class WidgetHostController(private val context: Context) {
    val host = AppWidgetHost(context, HOST_ID)
    private val manager = AppWidgetManager.getInstance(context)

    /** ウィジェットを持つアプリごとの一覧(アプリ名の順に並べる側は UI・ViewModel)。 */
    fun providersByApp(): List<WidgetApp> {
        val pm = context.packageManager
        return manager.installedProviders
            .mapNotNull { info ->
                val label = runCatching { info.loadLabel(pm) }.getOrNull()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                WidgetProvider(info, label, sizeCells(info))
            }
            .groupBy { it.packageName }
            .map { (pkg, list) -> WidgetApp(pkg, list.sortedBy { it.label.lowercase() }) }
    }

    /** ウィジェットの大きさの目安(置ける最小のセル数。1 セル = 70 dp - 30 dp の規則)。 */
    private fun sizeCells(info: AppWidgetProviderInfo): String {
        val density = context.resources.displayMetrics.density
        fun cells(px: Int) = (((px / density) + 30f) / 70f).toInt().coerceAtLeast(1)
        return "${cells(info.minWidth)} × ${cells(info.minHeight)}"
    }

    fun info(id: Int): AppWidgetProviderInfo? = runCatching { manager.getAppWidgetInfo(id) }.getOrNull()

    fun isAlive(id: Int): Boolean = info(id) != null

    fun allocate(): Int = host.allocateAppWidgetId()

    fun bindIfAllowed(id: Int, provider: ComponentName): Boolean =
        runCatching { manager.bindAppWidgetIdIfAllowed(id, provider) }.getOrElse {
            Log.w(TAG, "bindAppWidgetIdIfAllowed failed", it)
            false
        }

    /** バインドの許可を求める、システムのユーザー確認ダイアログ。 */
    fun bindIntent(id: Int, provider: ComponentName): Intent =
        Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider)

    fun needsConfigure(id: Int): Boolean = info(id)?.configure != null

    fun delete(id: Int) {
        runCatching { host.deleteAppWidgetId(id) }.onFailure { Log.w(TAG, "deleteAppWidgetId failed", it) }
    }

    fun startListening() {
        runCatching { host.startListening() }.onFailure { Log.w(TAG, "startListening failed", it) }
    }

    fun stopListening() {
        runCatching { host.stopListening() }.onFailure { Log.w(TAG, "stopListening failed", it) }
    }

    /** カードに置くビュー。作れなければ null。 */
    fun createView(id: Int): AppWidgetHostView? {
        val info = info(id) ?: return null
        return runCatching { host.createView(context, id, info) }.getOrNull()
    }

    /** `Select a widget` のプレビュー(提供元が持つ画像。なければアイコン)。 */
    fun preview(info: AppWidgetProviderInfo): Drawable? =
        runCatching { info.loadPreviewImage(context, 0) ?: info.loadIcon(context, 0) }.getOrNull()

    companion object {
        private const val TAG = "WidgetHost"

        /** ホストの ID(アプリ内で固定。保存したウィジェットの復元に使う)。 */
        const val HOST_ID = 0x5348
    }
}
