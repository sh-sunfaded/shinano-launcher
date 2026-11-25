package dev.shinano.launcher.data

import android.content.Context
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * `getBadgedIcon` の Drawable を、アダプティブか否かにかかわらずそのまま 48dp×density の
 * ImageBitmap に描いてメモリキャッシュする(SPEC 6.2)。上限は表示中の項目分を賄う件数。
 */
class AppIconCache(context: Context, private val repository: AppRepository) {
    private val sizePx = (ICON_DP * context.resources.displayMetrics.density).toInt()
    private val cache = LruCache<String, ImageBitmap>(MAX_ENTRIES)

    suspend fun get(packageName: String): ImageBitmap? {
        cache.get(packageName)?.let { return it }
        return withContext(Dispatchers.Default) {
            val drawable = repository.activityInfo(packageName)?.getBadgedIcon(0) ?: return@withContext null
            val bitmap = drawable.toBitmap(sizePx, sizePx).asImageBitmap()
            cache.put(packageName, bitmap)
            bitmap
        }
    }

    fun clear() = cache.evictAll()

    private companion object {
        const val ICON_DP = 48
        const val MAX_ENTRIES = 64
    }
}
