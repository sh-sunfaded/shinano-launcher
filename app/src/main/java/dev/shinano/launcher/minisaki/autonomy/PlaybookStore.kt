package dev.shinano.launcher.minisaki.autonomy

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 行動パック(`mini_saki_playbook_v1`)のローカル保管・差分承認・ロールバック(ENG-18)。
 * 台詞パックと同型で、承認時とロード時の両方で厳格検証し、異常があれば前版/内蔵最小パックへ切り戻す。
 */
class PlaybookStore(context: Context) {
    private val root = File(context.applicationContext.filesDir, "mini_saki_playbooks")
    private val activeDir = File(root, "active")
    private val previousDir = File(root, "previous")
    private val pendingDir = File(root, "pending")

    private val _active = MutableStateFlow(BuiltInPlaybook.playbook)
    val active: StateFlow<Playbook> = _active

    private val _pending = MutableStateFlow<Playbook?>(null)
    val pending: StateFlow<Playbook?> = _pending

    /** ロード時検証: 破損・改ざん・A3 混入があれば即座に内蔵パックへ切り戻す。 */
    suspend fun load(): Playbook = withContext(Dispatchers.IO) {
        val loaded = readVerifiedDir(activeDir) ?: readVerifiedDir(previousDir)
        _active.value = loaded ?: BuiltInPlaybook.playbook
        _pending.value = readVerifiedDir(pendingDir)
        _active.value
    }

    /** Muse から受け取った候補を検証してから `pending/` に隔離する。 */
    suspend fun stagePending(playbookJson: String, manifestJson: String?): PlaybookCheckResult = withContext(Dispatchers.IO) {
        val checked = PlaybookValidator.validate(playbookJson, manifestJson)
        if (checked !is PlaybookCheckResult.Ok) return@withContext checked
        writeDirAtomic(pendingDir, playbookJson, manifestJson)
        _pending.value = checked.playbook
        checked
    }

    /** 承認時に再検証して `active/` へ切り替える。 */
    suspend fun approvePending(): Playbook? = withContext(Dispatchers.IO) {
        val verified = readVerifiedDir(pendingDir) ?: return@withContext null
        if (activeDir.exists()) copyDir(activeDir, previousDir)
        copyDir(pendingDir, activeDir)
        pendingDir.deleteRecursively()
        _pending.value = null
        _active.value = verified
        verified
    }

    suspend fun clearPending() = withContext(Dispatchers.IO) {
        pendingDir.deleteRecursively()
        _pending.value = null
    }

    /** 直前版、または内蔵最小パックへ切り戻す。 */
    suspend fun rollback(): Playbook = withContext(Dispatchers.IO) {
        val prev = readVerifiedDir(previousDir)
        if (prev != null) {
            copyDir(previousDir, activeDir)
            previousDir.deleteRecursively()
            _active.value = prev
        } else {
            activeDir.deleteRecursively()
            _active.value = BuiltInPlaybook.playbook
        }
        _active.value
    }

    private fun readVerifiedDir(dir: File): Playbook? {
        val pbFile = File(dir, "playbook.json")
        if (!pbFile.isFile) return null
        val pbJson = runCatching { pbFile.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        val mfFile = File(dir, "manifest.json")
        val mfJson = if (mfFile.isFile) runCatching { mfFile.readText(Charsets.UTF_8) }.getOrNull() else null
        return when (val checked = PlaybookValidator.validate(pbJson, mfJson)) {
            is PlaybookCheckResult.Ok -> checked.playbook
            is PlaybookCheckResult.Rejected -> {
                Log.w(TAG, "playbook validation failed in ${dir.name}: ${checked.code} ${checked.detail}")
                null
            }
        }
    }

    private fun writeDirAtomic(dir: File, pbJson: String, mfJson: String?) {
        val tmp = File(root, "${dir.name}.tmp")
        tmp.deleteRecursively()
        tmp.mkdirs()
        File(tmp, "playbook.json").writeText(pbJson, Charsets.UTF_8)
        if (mfJson != null) File(tmp, "manifest.json").writeText(mfJson, Charsets.UTF_8)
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
        const val TAG = "PlaybookStore"
    }
}
