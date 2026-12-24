package dev.shinano.launcher.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.util.Log
import dev.shinano.launcher.domain.CustomIconRules
import dev.shinano.launcher.domain.CustomIconShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLong

/**
 * アプリごとの代わりのアイコン(M17)。選んだ画像を中央の正方形に切り抜いて縮小し、`filesDir/custom_icons/<package>.png` に置く。
 * ファイルを唯一の正とする(N3)。元の画像は、選んだときに読むだけで、参照は持たない(元を消しても変わらない。権限も要らない)。
 */
class CustomIconStore(context: Context) {
    private val resolver = context.applicationContext.contentResolver
    private val dir = File(context.applicationContext.filesDir, DIR)
    private val mutex = Mutex()
    private val counter = AtomicLong()

    private val _stamps = MutableStateFlow(scan())

    /** 代わりのアイコンがある package → 版。画像を差し替えるたびに版が変わるので、表示側はこれをキーに読み直す。 */
    val stamps: StateFlow<Map<String, Long>> = _stamps

    private val _shapes = MutableStateFlow(
        _stamps.value.keys.mapNotNull { pkg ->
            CustomIconShape.fromKey(runCatching { shapeFile(pkg).readText() }.getOrNull())?.let { pkg to it }
        }.toMap(),
    )

    /** 形を選んだ package → 形。無いものは全体の設定(アイコン形状)に従う。画像を差し替えても残る。 */
    val shapes: StateFlow<Map<String, CustomIconShape>> = _shapes

    private fun shapeFile(packageName: String) = File(dir, "$packageName.shape")

    private fun scan(): Map<String, Long> = dir.listFiles().orEmpty()
        .filter { it.name.endsWith(SUFFIX) }
        .map { it.name.removeSuffix(SUFFIX) }
        .filter(CustomIconRules::isValidPackage)
        .associateWith { counter.incrementAndGet() }

    private fun file(packageName: String) = File(dir, packageName + SUFFIX)

    /** 代わりの画像。無い・読めないときは null。 */
    fun load(packageName: String): Bitmap? =
        if (packageName in _stamps.value) BitmapFactory.decodeFile(file(packageName).path) else null

    /** 選んだ画像を [packageName] のアイコンにする。画像として読めない・保存できないときは false(前の状態のまま)。 */
    suspend fun set(packageName: String, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock { write(packageName) { ImageDecoder.createSource(resolver, uri) } }
    }

    /** 代わりのアイコンの形を選ぶ。代わりのアイコンがなければ何もしない。 */
    suspend fun setShape(packageName: String, shape: CustomIconShape) = withContext(Dispatchers.IO) {
        mutex.withLock { writeShape(packageName, shape) }
    }

    /** 元のアイコンに戻す。 */
    suspend fun clear(packageName: String) = withContext(Dispatchers.IO) {
        mutex.withLock { delete(packageName) }
    }

    /** バックアップ用に、保存している PNG をそのまま返す。 */
    fun export(): Map<String, ByteArray> = _stamps.value.keys.sorted().mapNotNull { pkg ->
        runCatching { pkg to file(pkg).readBytes() }.getOrNull()
    }.toMap()

    /** 復元: [icons] に無いものは元に戻し、あるものは選んだときと同じ処理を通して置く(壊れた画像は飛ばす)。 */
    suspend fun replaceAll(icons: Map<String, ByteArray>, shapes: Map<String, CustomIconShape>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            (_stamps.value.keys - icons.keys).forEach(::delete)
            icons.forEach { (pkg, bytes) ->
                if (write(pkg) { ImageDecoder.createSource(ByteBuffer.wrap(bytes)) }) writeShape(pkg, shapes[pkg])
            }
        }
    }

    /** アンインストール済みの package の画像を捨てる。 */
    suspend fun prune(installed: Set<String>) = withContext(Dispatchers.IO) {
        mutex.withLock { (_stamps.value.keys - installed).forEach(::delete) }
    }

    private fun delete(packageName: String) {
        if (!CustomIconRules.isValidPackage(packageName)) return
        val f = file(packageName)
        if (f.delete() || !f.exists()) {
            _stamps.update { it - packageName }
            writeShape(packageName, null)
        } else {
            Log.w(TAG, "delete failed: $packageName")
        }
    }

    /** [shape] が null なら、形の指定を消す。 */
    private fun writeShape(packageName: String, shape: CustomIconShape?) {
        if (!CustomIconRules.isValidPackage(packageName)) return
        if (shape == null) {
            shapeFile(packageName).delete()
            _shapes.update { it - packageName }
            return
        }
        if (packageName !in _stamps.value) return
        runCatching { shapeFile(packageName).writeText(shape.key) }
            .onSuccess { _shapes.update { it + (packageName to shape) } }
            .onFailure { Log.w(TAG, "shape save failed: $packageName", it) }
    }

    private fun write(packageName: String, source: () -> ImageDecoder.Source): Boolean {
        if (!CustomIconRules.isValidPackage(packageName)) return false
        // 途中で失敗しても前の画像が壊れないよう、別のファイルに書いてから置き換える。
        val tmp = File(dir, "$packageName.tmp")
        return try {
            val bitmap = ImageDecoder.decodeBitmap(source()) { decoder, info, _ ->
                val crop = requireNotNull(CustomIconRules.centerSquare(info.size.width, info.size.height))
                val size = CustomIconRules.SIZE_PX
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSize(crop.width, crop.height)
                decoder.crop = Rect(crop.left, crop.top, crop.left + size, crop.top + size)
            }
            dir.mkdirs()
            val written = tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val ok = written && tmp.renameTo(file(packageName))
            if (ok) _stamps.update { it + (packageName to counter.incrementAndGet()) }
            ok
        } catch (e: Exception) {
            Log.w(TAG, "custom icon failed: $packageName", e)
            false
        } finally {
            tmp.delete()
        }
    }

    private companion object {
        const val TAG = "CustomIconStore"
        const val DIR = "custom_icons"
        const val SUFFIX = ".png"
    }
}
