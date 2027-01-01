package dev.shinano.launcher.minisaki.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import dev.shinano.launcher.minisaki.domain.BuiltInDialoguePack
import dev.shinano.launcher.minisaki.domain.DialoguePack
import dev.shinano.launcher.minisaki.domain.DialoguePackValidator
import dev.shinano.launcher.minisaki.domain.Expression
import dev.shinano.launcher.minisaki.domain.PackCheckResult
import dev.shinano.launcher.minisaki.domain.PackManifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 台詞パックと表情 PNG のローカル保管(ENG-12 7 / ENG-15 / ENG-17)。
 *
 * - `active/`: 承認済みパック(`pack.json`, `manifest.json`, `expressions/` 配下の PNG)
 * - `previous/`: 直前の版(ロールバック用)
 * - `pending/`: Muse 同期で受信した承認待ちパック(承認されるまで `active/` を書き換えない)
 *
 * 承認時とロード時の両方でスキーマ検証＋SHA-256 検証を行い、異常があれば即座に [BuiltInDialoguePack] へ切り戻す。
 */
class MiniSakiPackStore(context: Context) {
    private val root = File(context.applicationContext.filesDir, "mini_saki_packs")
    private val activeDir = File(root, "active")
    private val previousDir = File(root, "previous")
    private val pendingDir = File(root, "pending")

    private val _activePack = MutableStateFlow(BuiltInDialoguePack.pack)
    val activePack: StateFlow<DialoguePack> = _activePack

    private val _pendingPack = MutableStateFlow<DialoguePack?>(null)
    val pendingPack: StateFlow<DialoguePack?> = _pendingPack

    private val _expressions = MutableStateFlow<Map<Expression, Bitmap>>(emptyMap())
    val expressions: StateFlow<Map<Expression, Bitmap>> = _expressions

    /** Muse 連携パックに含まれる共有シート専用アイコン `share_icon.png`(任意・ENG-29)。 */
    private val _shareIcon = MutableStateFlow<Bitmap?>(null)
    val shareIcon: StateFlow<Bitmap?> = _shareIcon

    /** ロード時検証: 破損・改ざん・スキーマ不一致なら内蔵パックへフォールバック。 */
    suspend fun load(): DialoguePack = withContext(Dispatchers.IO) {
        val loaded = readVerifiedDir(activeDir)
        if (loaded != null) {
            _activePack.value = loaded.first
            _expressions.value = loadBitmaps(activeDir, loaded.second)
            _shareIcon.value = loadOptionalImage(activeDir, DialoguePackValidator.SHARE_ICON_KEY, loaded.second)
        } else {
            _activePack.value = BuiltInDialoguePack.pack
            _expressions.value = emptyMap()
            _shareIcon.value = null
        }
        _pendingPack.value = readVerifiedDir(pendingDir)?.first
        _activePack.value
    }

    /** Muse から受け取った承認待ちパックを検証してから `pending/` に保存する。 */
    suspend fun stagePending(
        packJson: String,
        manifestJson: String?,
        expressionBytes: Map<String, ByteArray>,
    ): PackCheckResult = withContext(Dispatchers.IO) {
        val hashes = expressionBytes.mapValues { DialoguePackValidator.sha256Hex(it.value) }
        val result = DialoguePackValidator.validate(packJson, manifestJson, hashes)
        if (result !is PackCheckResult.Ok) return@withContext result

        writeDirAtomic(pendingDir, packJson, manifestJson, expressionBytes)
        _pendingPack.value = result.pack
        result
    }

    /** 承認待ちパックを再検証して `active/` へ切り替える(ENG-12 7: 承認時検証)。 */
    suspend fun approvePending(): DialoguePack? = withContext(Dispatchers.IO) {
        val verified = readVerifiedDir(pendingDir) ?: return@withContext null
        if (activeDir.exists()) copyDir(activeDir, previousDir)
        copyDir(pendingDir, activeDir)
        pendingDir.deleteRecursively()
        _pendingPack.value = null
        _activePack.value = verified.first
        _expressions.value = loadBitmaps(activeDir, verified.second)
        _shareIcon.value = loadOptionalImage(activeDir, DialoguePackValidator.SHARE_ICON_KEY, verified.second)
        verified.first
    }

    /** 承認待ちパックを破棄する。 */
    suspend fun clearPending() = withContext(Dispatchers.IO) {
        pendingDir.deleteRecursively()
        _pendingPack.value = null
    }

    /** 直前の版へ切り戻す。なければ内蔵フォールバックへ戻す。 */
    suspend fun rollback(): DialoguePack = withContext(Dispatchers.IO) {
        val prev = readVerifiedDir(previousDir)
        if (prev != null) {
            copyDir(previousDir, activeDir)
            previousDir.deleteRecursively()
            _activePack.value = prev.first
            _expressions.value = loadBitmaps(activeDir, prev.second)
            _shareIcon.value = loadOptionalImage(activeDir, DialoguePackValidator.SHARE_ICON_KEY, prev.second)
        } else {
            activeDir.deleteRecursively()
            _activePack.value = BuiltInDialoguePack.pack
            _expressions.value = emptyMap()
            _shareIcon.value = null
        }
        _activePack.value
    }

    private fun readVerifiedDir(dir: File): Pair<DialoguePack, PackManifest?>? {
        val packFile = File(dir, "pack.json")
        if (!packFile.isFile) return null
        val packJson = runCatching { packFile.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        val manifestFile = File(dir, "manifest.json")
        val manifestJson = if (manifestFile.isFile) runCatching { manifestFile.readText(Charsets.UTF_8) }.getOrNull() else null
        val exprDir = File(dir, "expressions")
        val actualHashes = if (manifestJson != null && exprDir.isDirectory) {
            DialoguePackValidator.allowedPackImageKeys.mapNotNull { key ->
                val f = File(exprDir, "$key.png")
                if (f.isFile) key to DialoguePackValidator.sha256Hex(f.readBytes()) else null
            }.toMap()
        } else {
            null
        }
        return when (val checked = DialoguePackValidator.validate(packJson, manifestJson, actualHashes)) {
            is PackCheckResult.Ok -> checked.pack to checked.manifest
            is PackCheckResult.Rejected -> {
                Log.w(TAG, "pack validation failed in ${dir.name}: ${checked.code} ${checked.detail}")
                null
            }
        }
    }

    private fun loadBitmaps(dir: File, manifest: PackManifest?): Map<Expression, Bitmap> {
        val exprDir = File(dir, "expressions")
        if (!exprDir.isDirectory) return emptyMap()
        val result = LinkedHashMap<Expression, Bitmap>()
        for (expr in Expression.entries) {
            val file = File(exprDir, "${expr.key}.png")
            if (!file.isFile) continue
            if (file.length() > MAX_EXPR_BYTES) continue
            val expectedHash = manifest?.expressions?.get(expr.key)
            if (expectedHash != null && DialoguePackValidator.sha256Hex(file.readBytes()) != expectedHash) continue
            val bmp = runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull() ?: continue
            result[expr] = bmp
        }
        return result
    }

    private fun loadOptionalImage(dir: File, key: String, manifest: PackManifest?): Bitmap? {
        val file = File(File(dir, "expressions"), "$key.png")
        if (!file.isFile || file.length() > MAX_EXPR_BYTES) return null
        val expectedHash = manifest?.expressions?.get(key)
        if (expectedHash != null && DialoguePackValidator.sha256Hex(file.readBytes()) != expectedHash) return null
        return runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull()
    }

    private fun writeDirAtomic(dir: File, packJson: String, manifestJson: String?, expressions: Map<String, ByteArray>) {
        val tmp = File(root, "${dir.name}.tmp")
        tmp.deleteRecursively()
        tmp.mkdirs()
        File(tmp, "pack.json").writeText(packJson, Charsets.UTF_8)
        if (manifestJson != null) File(tmp, "manifest.json").writeText(manifestJson, Charsets.UTF_8)
        if (expressions.isNotEmpty()) {
            val exprDir = File(tmp, "expressions").apply { mkdirs() }
            for ((key, bytes) in expressions) {
                if (key in DialoguePackValidator.allowedPackImageKeys && bytes.size <= MAX_EXPR_BYTES) {
                    File(exprDir, "$key.png").writeBytes(bytes)
                }
            }
        }
        dir.deleteRecursively()
        if (!tmp.renameTo(dir)) {
            copyDir(tmp, dir)
            tmp.deleteRecursively()
        }
    }

    private fun copyDir(src: File, dst: File) {
        dst.deleteRecursively()
        dst.mkdirs()
        src.walkTopDown().forEach { f ->
            val rel = f.relativeTo(src).path
            if (rel.isEmpty()) return@forEach
            val target = File(dst, rel)
            if (f.isDirectory) target.mkdirs() else f.copyTo(target, overwrite = true)
        }
    }

    private companion object {
        const val TAG = "MiniSakiPackStore"
        const val MAX_EXPR_BYTES = 2 * 1024 * 1024
    }
}
