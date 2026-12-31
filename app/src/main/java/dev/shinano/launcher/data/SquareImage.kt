package dev.shinano.launcher.data

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Rect
import dev.shinano.launcher.domain.CustomIconRules
import java.io.File

/** 選んだ画像を中央の正方形に切り抜いて縮小し、PNG で保存する(代わりのアイコンと、ペルソナの画像で使う)。 */
internal object SquareImage {
    /** 途中で失敗しても前の画像が壊れないよう、[tmp] に書いてから [target] に置き換える。読めない画像は例外。 */
    fun save(source: ImageDecoder.Source, tmp: File, target: File): Boolean = try {
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val crop = requireNotNull(CustomIconRules.centerSquare(info.size.width, info.size.height))
            val size = CustomIconRules.SIZE_PX
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSize(crop.width, crop.height)
            decoder.crop = Rect(crop.left, crop.top, crop.left + size, crop.top + size)
        }
        target.parentFile?.mkdirs()
        tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } && tmp.renameTo(target)
    } finally {
        tmp.delete()
    }
}
