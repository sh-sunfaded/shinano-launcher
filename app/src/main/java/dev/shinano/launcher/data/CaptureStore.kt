package dev.shinano.launcher.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dev.shinano.launcher.domain.Capture
import dev.shinano.launcher.domain.Captures
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 未送信のメモ(SPEC-M26)。送る前に必ずここへ保存し、サーバが受け取ったと答えた分だけを消す。
 * 本文はログに出さず、バックアップと端末の移行にも含めない(`res/xml`)。どの関数も IO のスレッドから呼ぶ。
 */
class CaptureStore(context: Context) : SQLiteOpenHelper(context, "captures.db", null, 1) {
    private val _count = MutableStateFlow(0)

    /** 未送信の件数。[refresh] するまでは 0。 */
    val count: StateFlow<Int> = _count

    override fun onCreate(db: SQLiteDatabase) =
        db.execSQL("CREATE TABLE capture (seq INTEGER PRIMARY KEY AUTOINCREMENT, id TEXT NOT NULL UNIQUE, text TEXT NOT NULL, created_at INTEGER NOT NULL)")

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** 上限まで溜まっていたら、保存せずに false。 */
    @Synchronized
    fun add(capture: Capture): Boolean {
        if (size() >= Captures.MAX_STORED) return false
        writableDatabase.insertOrThrow(
            "capture", null,
            ContentValues().apply {
                put("id", capture.id)
                put("text", capture.text)
                put("created_at", capture.createdAt)
            },
        )
        refresh()
        return true
    }

    /** 保存した順。 */
    fun all(): List<Capture> = readableDatabase.rawQuery("SELECT id, text, created_at FROM capture ORDER BY seq", null).use { c ->
        buildList { while (c.moveToNext()) add(Capture(c.getString(0), c.getString(1), c.getLong(2))) }
    }

    @Synchronized
    fun delete(ids: Collection<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEach { db.delete("capture", "id = ?", arrayOf(it)) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        refresh()
    }

    @Synchronized
    fun clear() {
        writableDatabase.delete("capture", null, null)
        refresh()
    }

    /** 件数を読み直す。 */
    @Synchronized
    fun refresh() { _count.value = size() }

    private fun size(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM capture", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
}
