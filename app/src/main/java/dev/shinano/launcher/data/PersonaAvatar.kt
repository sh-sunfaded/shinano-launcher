package dev.shinano.launcher.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** ペルソナの画像(SPEC-M18 M19)。本人が選んだ画像だけを使い、アプリには同梱しない。`filesDir/persona.png` に置く。 */
class PersonaAvatar(context: Context, scope: CoroutineScope) {
    private val resolver = context.applicationContext.contentResolver
    private val file = File(context.applicationContext.filesDir, "persona.png")

    private val _image = MutableStateFlow<Bitmap?>(null)
    val image: StateFlow<Bitmap?> = _image

    init {
        scope.launch(Dispatchers.IO) { load() }
    }

    private fun load() { _image.value = if (file.exists()) BitmapFactory.decodeFile(file.path) else null }

    suspend fun set(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            SquareImage.save(ImageDecoder.createSource(resolver, uri), File(file.path + ".tmp"), file).also { if (it) load() }
        } catch (e: Exception) {
            Log.w("PersonaAvatar", "image failed", e)
            false
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        file.delete()
        load()
    }
}
