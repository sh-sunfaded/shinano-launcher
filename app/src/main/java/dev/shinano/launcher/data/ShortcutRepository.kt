package dev.shinano.launcher.data

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Process
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** ポップアップのショートカット欄の 1 件(SPEC-v0.2 PU2)。アイコンは [ShortcutRepository] が描いた 38 dp 角のビットマップ。 */
class ShortcutEntry(val packageName: String, val id: String, val label: String, val icon: ImageBitmap?)

/**
 * アプリのショートカット(SPEC-v0.2 PU2)。`LauncherApps.getShortcuts` で動的・静的(マニフェスト)・固定を取り、
 * `LauncherApps.startShortcut` で起動する。**既定のホームであるときだけ**取得できる(SPEC-v0.2 第4節)ので、
 * 既定でない間は、空の一覧を返す。追加の権限は要らない。
 */
class ShortcutRepository(context: Context) {
    private val appContext = context.applicationContext
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val user = Process.myUserHandle()
    private val iconPx = (ICON_DP * appContext.resources.displayMetrics.density).toInt()

    /** 既定のホームであるか(ショートカットの取得・起動の前提)。 */
    fun hasHostPermission(): Boolean = try {
        launcherApps.hasShortcutHostPermission()
    } catch (e: Exception) {
        Log.w(TAG, "hasShortcutHostPermission failed", e)
        false
    }

    /** [packageName] のショートカット(ランクの小さい順)。既定のホームでないとき、取得に失敗したときは空。 */
    suspend fun shortcuts(packageName: String): List<ShortcutEntry> = withContext(Dispatchers.Default) {
        if (!hasHostPermission()) return@withContext emptyList()
        try {
            val query = LauncherApps.ShortcutQuery()
                .setPackage(packageName)
                .setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
                )
            val list = launcherApps.getShortcuts(query, user).orEmpty()
                .filter { it.isEnabled }
                .sortedBy { it.rank }
            list.map { info ->
                ShortcutEntry(
                    packageName = info.`package`,
                    id = info.id,
                    label = (info.shortLabel ?: info.longLabel ?: info.id).toString(),
                    icon = icon(info),
                )
            }
        } catch (e: Exception) {
            // 例外は握りつぶさず記録する。ログには、ショートカットの名前などは出さない。
            Log.w(TAG, "getShortcuts failed for $packageName", e)
            emptyList()
        }
    }

    private fun icon(info: ShortcutInfo): ImageBitmap? = try {
        launcherApps.getShortcutIconDrawable(info, 0)?.let { d ->
            val bmp = Bitmap.createBitmap(iconPx, iconPx, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, iconPx, iconPx)
            d.draw(Canvas(bmp))
            bmp.asImageBitmap()
        }
    } catch (e: Exception) {
        Log.w(TAG, "shortcut icon failed", e)
        null
    }

    /** ショートカットを起動する。失敗したら記録して false。 */
    fun start(entry: ShortcutEntry): Boolean = try {
        launcherApps.startShortcut(entry.packageName, entry.id, null, null, user)
        true
    } catch (e: Exception) {
        Log.w(TAG, "startShortcut failed for ${entry.packageName}", e)
        false
    }

    private companion object {
        const val TAG = "ShortcutRepository"
        const val ICON_DP = 38
    }
}
