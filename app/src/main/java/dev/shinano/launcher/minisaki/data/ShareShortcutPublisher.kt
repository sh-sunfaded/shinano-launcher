package dev.shinano.launcher.minisaki.data

import android.app.Person
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Log
import dev.shinano.launcher.MainActivity
import dev.shinano.launcher.R
import dev.shinano.launcher.minisaki.domain.ShareIconSelection
import dev.shinano.launcher.minisaki.domain.ShareIconSource
import dev.shinano.launcher.minisaki.ui.ShareCaptureActivity

/**
 * 共有シート(Android Sharing Shortcuts / Direct Share)へ「咲季に投げる」ターゲットを公開する(ENG-29)。
 *
 * - Muse 連携(台詞パックの `share_icon` または `normal` 表情 PNG)で同期・承認された咲季の顔を、
 *   アプリの再ビルド不要で共有シートのアイコンへ即時反映する。
 * - 公開リポジトリに公式イラストを含めず、未同期時は `@mipmap/ic_share_saki` へフォールバックする。
 * - 新規権限なし。
 */
class ShareShortcutPublisher(context: Context) {
    private val appContext = context.applicationContext
    private val shortcutManager = appContext.getSystemService(ShortcutManager::class.java)

    fun publish(
        packShareIcon: Bitmap?,
        packNormal: Bitmap?,
        userNormal: Bitmap?,
        userAvatar: Bitmap?,
        personaName: String,
    ) {
        val manager = shortcutManager ?: return
        val source = ShareIconSelection.selectSource(
            hasPackShareIcon = packShareIcon != null,
            hasPackNormal = packNormal != null,
            hasUserNormal = userNormal != null,
            hasUserAvatar = userAvatar != null,
        )
        val selectedBitmap = when (source) {
            ShareIconSource.PACK_SHARE_ICON -> packShareIcon
            ShareIconSource.PACK_NORMAL_EXPRESSION -> packNormal
            ShareIconSource.USER_NORMAL_EXPRESSION -> userNormal
            ShareIconSource.USER_PERSONA_AVATAR -> userAvatar
            ShareIconSource.APP_FALLBACK -> null
        }

        val adaptiveBitmap = selectedBitmap?.let { runCatching { renderAdaptiveBitmap(it) }.getOrNull() }
        val icon = if (adaptiveBitmap != null) {
            Icon.createWithAdaptiveBitmap(adaptiveBitmap)
        } else {
            Icon.createWithResource(appContext, R.mipmap.ic_share_saki)
        }

        val label = appContext.getString(R.string.share_to_saki_label)
        val personName = personaName.trim().ifEmpty { label }
        val person = Person.Builder()
            .setName(personName)
            .setIcon(icon)
            .build()

        val launchIntent = Intent(appContext, ShareCaptureActivity::class.java).apply {
            action = Intent.ACTION_VIEW
        }

        val shortcut = ShortcutInfo.Builder(appContext, ShareIconSelection.SHORTCUT_ID)
            .setActivity(ComponentName(appContext, MainActivity::class.java))
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(icon)
            .setPerson(person)
            .setLongLived(true)
            .setRank(0)
            .setCategories(setOf(ShareIconSelection.SHARE_CATEGORY))
            .setIntent(launchIntent)
            .build()

        runCatching {
            if (Build.VERSION.SDK_INT >= 30) {
                manager.pushDynamicShortcut(shortcut)
            } else {
                manager.addDynamicShortcuts(listOf(shortcut))
            }
            Log.i(TAG, "published share shortcut (source=$source)")
        }.onFailure {
            Log.w(TAG, "failed to publish share shortcut: ${it.javaClass.simpleName}: ${it.message}")
        }
    }

    /** 共有が保存されたことを OS へ通知し、共有シートでの優先順位を安定させる。 */
    fun reportUsed() {
        runCatching { shortcutManager?.reportShortcutUsed(ShareIconSelection.SHORTCUT_ID) }
    }

    private fun renderAdaptiveBitmap(src: Bitmap): Bitmap {
        val w = src.width.coerceAtLeast(1)
        val h = src.height.coerceAtLeast(1)
        val corners = intArrayOf(
            src.getPixel(0, 0),
            src.getPixel(w - 1, 0),
            src.getPixel(0, h - 1),
            src.getPixel(w - 1, h - 1),
        )
        val layout = ShareIconSelection.computeLayout(IntArray(corners.size) { Color.alpha(corners[it]) })
        val size = layout.canvasSizePx
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        val bgColor = if (layout.transparentForeground) {
            ShareIconSelection.DEFAULT_BG_ARGB
        } else {
            averageOpaqueColor(corners)
        }
        canvas.drawColor(bgColor)

        // 元画像の中央正方形領域を切り出して歪みなく描画する
        val cropSide = minOf(w, h)
        val srcLeft = (w - cropSide) / 2
        val srcTop = (h - cropSide) / 2
        val srcRect = Rect(srcLeft, srcTop, srcLeft + cropSide, srcTop + cropSide)
        val dstRect = Rect(layout.drawInsetPx, layout.drawInsetPx, size - layout.drawInsetPx, size - layout.drawInsetPx)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, srcRect, dstRect, paint)
        return out
    }

    private fun averageOpaqueColor(pixels: IntArray): Int {
        var r = 0
        var g = 0
        var b = 0
        var count = 0
        for (px in pixels) {
            if (Color.alpha(px) < 16) continue
            r += Color.red(px)
            g += Color.green(px)
            b += Color.blue(px)
            count++
        }
        if (count == 0) return ShareIconSelection.DEFAULT_BG_ARGB
        return Color.rgb(r / count, g / count, b / count)
    }

    private companion object {
        const val TAG = "ShareShortcutPublisher"
    }
}
