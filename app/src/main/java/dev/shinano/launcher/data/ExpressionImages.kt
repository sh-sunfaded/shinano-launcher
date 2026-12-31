package dev.shinano.launcher.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import dev.shinano.launcher.domain.Expression
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

/** 表情ごとの画像(SPEC-M27)。本人が選んだものだけを使い、アプリには同梱しない。`filesDir/persona_expressions/{表情}.png` に置く。 */
class ExpressionImages(context: Context) {
    private val resolver = context.contentResolver
    private val dir = File(context.filesDir, "persona_expressions")

    private val _images = MutableStateFlow<Map<Expression, Bitmap>>(emptyMap())
    val images: StateFlow<Map<Expression, Bitmap>> = _images

    /** 使う画面が開くまで読まない。 */
    suspend fun load() = withContext(Dispatchers.IO) {
        _images.value = Expression.entries.mapNotNull { e -> file(e).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }?.let { e to it } }.toMap()
    }

    suspend fun set(expression: Expression, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val file = file(expression)
            dir.mkdirs()
            SquareImage.save(ImageDecoder.createSource(resolver, uri), File(file.path + ".tmp"), file).also { if (it) load() }
        } catch (e: Exception) {
            Log.w("ExpressionImages", "image failed", e)
            false
        }
    }

    suspend fun clear(expression: Expression) = withContext(Dispatchers.IO) {
        file(expression).delete()
        load()
    }

    private fun file(expression: Expression) = File(dir, "${expression.key}.png")
}
