package dev.shinano.launcher.data

import android.content.Context
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.scale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * `getBadgedIcon` の Drawable を、アダプティブか否かにかかわらずそのまま 48dp×density の
 * ImageBitmap に描いてメモリキャッシュする(SPEC 6.2)。上限は表示中の項目分を賄う件数。
 */
class AppIconCache(
    context: Context,
    private val repository: AppRepository,
    private val customIcons: CustomIconStore,
) {
    private val sizePx = (ICON_DP * context.resources.displayMetrics.density).toInt()
    private val cache = LruCache<String, ImageBitmap>(MAX_ENTRIES)

    /** [customStamp] は [CustomIconStore.stamps] の値(代わりのアイコンがなければ null)。版ごとに別のキーにするので、古い画像は返らない。 */
    suspend fun get(packageName: String, customStamp: Long?): ImageBitmap? {
        val key = if (customStamp == null) packageName else "$packageName#$customStamp"
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.Default) {
            // 代わりの画像が読めなければ、元のアイコンを出す。
            val custom = customStamp?.let { customIcons.load(packageName) }
            val bitmap = if (custom != null) {
                custom.scale(sizePx, sizePx)
            } else {
                repository.activityInfo(packageName)?.getBadgedIcon(0)?.toBitmap(sizePx, sizePx) ?: return@withContext null
            }.asImageBitmap()
            cache.put(key, bitmap)
            bitmap
        }
    }

    fun clear() = cache.evictAll()

    private companion object {
        const val ICON_DP = 48
        const val MAX_ENTRIES = 64
    }
}
