package dev.shinano.launcher.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Base64
import dev.shinano.launcher.domain.Capture
import dev.shinano.launcher.domain.Captures
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.security.MessageDigest

/**
 * 未送信のメモ・共有アイテム(SPEC-M26 / ENG-25 / ENG-27)。
 * 送る前に必ずここへ保存し、サーバが受け取ったと答えた分だけを消す。
 * 本文・画像はログに出さず、バックアップと端末の移行にも含めない(`res/xml`)。どの関数も IO のスレッドから呼ぶ。
 */
class CaptureStore(context: Context) : SQLiteOpenHelper(context, "captures.db", null, 2) {
    private val imageDir = File(context.applicationContext.filesDir, "capture_images")
    private val _count = MutableStateFlow(0)

    /** 未送信の件数。[refresh] するまでは 0。 */
    val count: StateFlow<Int> = _count

    override fun onCreate(db: SQLiteDatabase) =
        db.execSQL(
            """
            CREATE TABLE capture (
                seq INTEGER PRIMARY KEY AUTOINCREMENT,
                id TEXT NOT NULL UNIQUE,
                text TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                kind TEXT NOT NULL DEFAULT 'text',
                intent_hint TEXT,
                from_share INTEGER NOT NULL DEFAULT 0,
                image_path TEXT,
                image_mime TEXT,
                image_sha256 TEXT
            )
            """.trimIndent(),
        )

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE capture ADD COLUMN kind TEXT NOT NULL DEFAULT 'text'")
            db.execSQL("ALTER TABLE capture ADD COLUMN intent_hint TEXT")
            db.execSQL("ALTER TABLE capture ADD COLUMN from_share INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE capture ADD COLUMN image_path TEXT")
            db.execSQL("ALTER TABLE capture ADD COLUMN image_mime TEXT")
            db.execSQL("ALTER TABLE capture ADD COLUMN image_sha256 TEXT")
        }
    }

    /** M27c: EXIF 除去済み画像をローカル一時ディレクトリへ原子的に保存し、(絶対パス, sha256) を返す。 */
    @Synchronized
    fun writeImageFile(id: String, bytes: ByteArray): Pair<String, String> {
        imageDir.mkdirs()
        val tmp = File(imageDir, "$id.tmp")
        val target = File(imageDir, "$id.jpg")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        return target.absolutePath to sha
    }

    /** 上限まで溜まっていたら、保存せずに false。 */
    @Synchronized
    fun add(capture: Capture): Boolean {
        pruneExpiredImages(System.currentTimeMillis())
        if (size() >= Captures.MAX_STORED) return false
        writableDatabase.insertOrThrow(
            "capture", null,
            ContentValues().apply {
                put("id", capture.id)
                put("text", capture.text)
                put("created_at", capture.createdAt)
                put("kind", capture.kind)
                put("intent_hint", capture.intentHint)
                put("from_share", if (capture.fromShare) 1 else 0)
                put("image_path", capture.localImagePath)
                put("image_mime", capture.imageMime)
                put("image_sha256", capture.imageSha256)
            },
        )
        refresh()
        return true
    }

    /** 保存した順(画像 base64 はまだ展開しない)。 */
    fun all(): List<Capture> {
        pruneExpiredImages(System.currentTimeMillis())
        return readableDatabase.rawQuery(
            "SELECT id, text, created_at, kind, intent_hint, from_share, image_path, image_mime, image_sha256 FROM capture ORDER BY seq",
            null,
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        Capture(
                            id = c.getString(0),
                            text = c.getString(1),
                            createdAt = c.getLong(2),
                            kind = c.getString(3) ?: Captures.KIND_TEXT,
                            intentHint = c.getString(4),
                            fromShare = c.getInt(5) != 0,
                            localImagePath = c.getString(6),
                            imageMime = c.getString(7),
                            imageSha256 = c.getString(8),
                        ),
                    )
                }
            }
        }
    }

    /** 送信用: 画像キャプチャにローカルファイルから base64 を付与する。ファイル欠損の画像は自動掃除する。 */
    @Synchronized
    fun allForUpload(includeSearchMemos: Boolean): List<Capture> {
        val raw = all().filter { includeSearchMemos || it.fromShare }
        val brokenIds = ArrayList<String>()
        val out = ArrayList<Capture>(raw.size)
        for (c in raw) {
            if (c.kind == Captures.KIND_IMAGE) {
                val file = c.localImagePath?.let(::File)
                if (file == null || !file.exists()) {
                    brokenIds += c.id
                    continue
                }
                val bytes = runCatching { file.readBytes() }.getOrNull()
                if (bytes == null || bytes.isEmpty()) {
                    brokenIds += c.id
                    continue
                }
                out += c.copy(imageB64 = Base64.encodeToString(bytes, Base64.NO_WRAP))
            } else {
                out += c
            }
        }
        if (brokenIds.isNotEmpty()) delete(brokenIds)
        return out
    }

    @Synchronized
    fun delete(ids: Collection<String>) {
        if (ids.isEmpty()) return
        val db = writableDatabase
        val paths = ArrayList<String>()
        db.beginTransaction()
        try {
            for (id in ids) {
                db.rawQuery("SELECT image_path FROM capture WHERE id = ?", arrayOf(id)).use { c ->
                    if (c.moveToFirst()) c.getString(0)?.let(paths::add)
                }
                db.delete("capture", "id = ?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        paths.forEach { runCatching { File(it).delete() } }
        refresh()
    }

    @Synchronized
    fun clear() {
        writableDatabase.delete("capture", null, null)
        runCatching { imageDir.listFiles()?.forEach { it.delete() } }
        refresh()
    }

    /** M27c: 未送信のまま 3 日を超えた画像キャプチャを端末からも自動削除する。 */
    @Synchronized
    fun pruneExpiredImages(nowMs: Long) {
        val cutoff = nowMs - Captures.IMAGE_RETENTION_MS
        val expiredIds = ArrayList<String>()
        readableDatabase.rawQuery(
            "SELECT id FROM capture WHERE kind = ? AND created_at < ?",
            arrayOf(Captures.KIND_IMAGE, cutoff.toString()),
        ).use { c ->
            while (c.moveToNext()) expiredIds += c.getString(0)
        }
        if (expiredIds.isNotEmpty()) delete(expiredIds)
    }

    /** 件数を読み直す。 */
    @Synchronized
    fun refresh() { _count.value = size() }

    private fun size(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM capture", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
}
