package dev.shinano.launcher.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dev.shinano.launcher.domain.Lane
import dev.shinano.launcher.domain.NotifRecord
import dev.shinano.launcher.domain.Reason
import dev.shinano.launcher.domain.Records
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * 判定の控え(SPEC-M18 第6節)。Android 標準の SQLite(Room は使わない)。アプリ内だけに置き、バックアップには含めない。
 * どの関数もディスクを読み書きするので、IO のスレッドから呼ぶ。
 */
class NotifRecordStore(context: Context) : SQLiteOpenHelper(context, "notif_editor.db", null, 1) {
    private val _changes = MutableStateFlow(0)

    /** 中身が変わるたびに増える(一覧の読み直しのきっかけ)。 */
    val changes: StateFlow<Int> = _changes

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE record (id INTEGER PRIMARY KEY AUTOINCREMENT, key TEXT NOT NULL, package TEXT NOT NULL, channel TEXT, " +
                "title TEXT, text TEXT, sender TEXT, posted_at INTEGER NOT NULL, reason TEXT NOT NULL, candidate TEXT, " +
                "content_hash INTEGER NOT NULL, signature TEXT, wrong INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX record_key ON record (key)")
        db.execSQL("CREATE INDEX record_signature ON record (package, signature, created_at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun lastOf(key: String): NotifRecord? =
        readableDatabase.rawQuery("SELECT * FROM record WHERE key = ? ORDER BY id DESC LIMIT 1", arrayOf(key)).use {
            if (it.moveToFirst()) it.toRecord() else null
        }

    fun countSame(packageName: String, signature: String, since: Long): Int =
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM record WHERE package = ? AND signature = ? AND created_at >= ?",
            arrayOf(packageName, signature, since.toString()),
        ).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    fun insert(r: NotifRecord, now: Long) {
        writableDatabase.insert(
            "record", null,
            ContentValues().apply {
                put("key", r.key)
                put("package", r.packageName)
                put("channel", r.channel)
                put("title", r.title)
                put("text", r.text)
                put("sender", r.sender)
                put("posted_at", r.postedAt)
                put("reason", r.reason.name)
                put("candidate", r.candidate?.name)
                put("content_hash", r.contentHash)
                put("signature", r.signature)
                put("wrong", if (r.wrong) 1 else 0)
                put("created_at", now)
            },
        )
        prune(now)
        changed()
    }

    /** 保持期間と件数の上限を超えたものを消す。 */
    fun prune(now: Long) {
        writableDatabase.delete("record", "created_at < ?", arrayOf((now - Records.KEEP_MS).toString()))
        writableDatabase.execSQL("DELETE FROM record WHERE id NOT IN (SELECT id FROM record ORDER BY id DESC LIMIT ${Records.MAX})")
    }

    /** 新しい順。 */
    fun all(): List<NotifRecord> =
        readableDatabase.rawQuery("SELECT * FROM record ORDER BY id DESC", null).use { c ->
            buildList { while (c.moveToNext()) c.toRecord()?.let(::add) }
        }

    fun setWrong(id: Long, wrong: Boolean) {
        writableDatabase.update("record", ContentValues().apply { put("wrong", if (wrong) 1 else 0) }, "id = ?", arrayOf(id.toString()))
        changed()
    }

    fun deletePackage(packageName: String) {
        writableDatabase.delete("record", "package = ?", arrayOf(packageName))
        changed()
    }

    fun deleteSender(packageName: String, sender: String) {
        writableDatabase.delete("record", "package = ? AND sender = ?", arrayOf(packageName, sender))
        changed()
    }

    fun clear() {
        writableDatabase.delete("record", null, null)
        changed()
    }

    private fun changed() = _changes.update { it + 1 }

    private fun Cursor.toRecord(): NotifRecord? {
        fun string(name: String) = getColumnIndexOrThrow(name).let { if (isNull(it)) null else getString(it) }
        fun long(name: String) = getLong(getColumnIndexOrThrow(name))
        // 知らない理由(新しい版が書いたもの)は読み飛ばす。
        val reason = Reason.entries.firstOrNull { it.name == string("reason") } ?: return null
        return NotifRecord(
            id = long("id"),
            key = string("key").orEmpty(),
            packageName = string("package").orEmpty(),
            channel = string("channel"),
            title = string("title"),
            text = string("text"),
            sender = string("sender"),
            postedAt = long("posted_at"),
            reason = reason,
            candidate = Lane.entries.firstOrNull { it.name == string("candidate") },
            contentHash = long("content_hash").toInt(),
            signature = string("signature"),
            wrong = long("wrong") != 0L,
        )
    }
}
