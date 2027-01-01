package dev.shinano.launcher.minisaki.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import dev.shinano.launcher.minisaki.domain.PendingScreenshot
import dev.shinano.launcher.minisaki.domain.ScreenshotClassifier

/**
 * スクリーンショット監視(ENG-14)。
 * 権限がある場合のみ `MediaStore.Images` の新規追加を観察し、スクショ仕分けバブルへ渡す。
 */
class ScreenshotWatcher(
    private val context: Context,
    private val onScreenshot: (PendingScreenshot) -> Unit,
) {
    private val resolver = context.applicationContext.contentResolver
    private var observer: ContentObserver? = null
    private var lastSeenId: Long = -1L

    fun start() {
        if (observer != null || !hasMediaPermission(context)) return
        val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                checkLatest()
            }
        }
        runCatching {
            resolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, obs)
            observer = obs
        }
    }

    fun stop() {
        observer?.let { runCatching { resolver.unregisterContentObserver(it) } }
        observer = null
    }

    private fun checkLatest() {
        if (!hasMediaPermission(context)) return
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.DATE_ADDED,
        )
        runCatching {
            resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC",
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return
                val id = cursor.getLong(0)
                if (id == lastSeenId) return
                val name = cursor.getString(1) ?: return
                val relPath = cursor.getString(2)
                val addedSec = cursor.getLong(3)
                val nowSec = System.currentTimeMillis() / 1000L
                // 直近 30 秒以内の新規スクショだけを対象にする。
                if (nowSec - addedSec > 30L) return
                if (!ScreenshotClassifier.isScreenshot(name, relPath)) return
                lastSeenId = id
                val itemUri = Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id.toString())
                onScreenshot(PendingScreenshot(itemUri.toString(), name, System.currentTimeMillis()))
            }
        }
    }

    companion object {
        fun requiredPermission(): String =
            if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE

        fun hasMediaPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, requiredPermission()) == PackageManager.PERMISSION_GRANTED
    }
}
