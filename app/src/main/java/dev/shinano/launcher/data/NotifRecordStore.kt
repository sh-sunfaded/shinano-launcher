package dev.shinano.launcher.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dev.shinano.launcher.domain.DigestState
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
class NotifRecordStore(context: Context) : SQLiteOpenHelper(context, "notif_editor.db", null, 2) {
    private val _changes = MutableStateFlow(0)

    /** 中身が変わるたびに増える(一覧の読み直しのきっかけ)。 */
    val changes: StateFlow<Int> = _changes

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE record (id INTEGER PRIMARY KEY AUTOINCREMENT, key TEXT NOT NULL, package TEXT NOT NULL, channel TEXT, " +
                "title TEXT, text TEXT, sender TEXT, posted_at INTEGER NOT NULL, reason TEXT NOT NULL, candidate TEXT, " +
                "content_hash INTEGER NOT NULL, signature TEXT, wrong INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL)",
        )
        addLaneColumns(db)
        db.execSQL("CREATE INDEX record_key ON record (key)")
        db.execSQL("CREATE INDEX record_signature ON record (package, signature, created_at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) addLaneColumns(db)
    }

    /** M19〜M21 で足した列(版 2)。 */
    private fun addLaneColumns(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE record ADD COLUMN lane TEXT NOT NULL DEFAULT 'PASS'")
        db.execSQL("ALTER TABLE record ADD COLUMN applied INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE record ADD COLUMN digest TEXT NOT NULL DEFAULT 'NONE'")
        db.execSQL("ALTER TABLE record ADD COLUMN seen INTEGER NOT NULL DEFAULT 0")
    }

    fun lastOf(key: String): NotifRecord? =
        readableDatabase.rawQuery("SELECT * FROM record WHERE key = ? ORDER BY id DESC LIMIT 1", arrayOf(key)).use {
            if (it.moveToFirst()) it.toRecord() else null
        }

    fun countSame(packageName: String, signature: String, since: Long): Int =
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM record WHERE package = ? AND signature = ? AND created_at >= ?",
            arrayOf(packageName, signature, since.toString()),
        ).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /** @return 書けたら id */
    fun insert(r: NotifRecord, now: Long): Long {
        val id = writableDatabase.insertOrThrow(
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
                put("lane", r.lane.name)
                put("applied", if (r.applied) 1 else 0)
                put("digest", r.digest.name)
                put("seen", if (r.seen) 1 else 0)
            },
        )
        prune(now)
        changed()
        return id
    }

    /** 控えに書いてから [remove] で通知を消す。消せなかったら「実行していない」に直す。[r] が null なら、控えはすでにある。 */
    fun withRecord(r: NotifRecord?, now: Long, remove: () -> Boolean): Boolean {
        val id = r?.let { insert(it, now) }
        val removed = remove()
        if (!removed && id != null) {
            writableDatabase.execSQL("UPDATE record SET applied = 0, digest = 'NONE' WHERE id = ?", arrayOf(id))
            changed()
        }
        return removed
    }

    /** 配信を待っている控え(新しい順)。 */
    fun waiting(): List<NotifRecord> = query("SELECT * FROM record WHERE digest = 'WAITING' ORDER BY id DESC")

    fun markDelivered(ids: List<Long>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEach { db.execSQL("UPDATE record SET digest = 'DELIVERED' WHERE id = ?", arrayOf(it)) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        changed()
    }

    fun markSeen(key: String) {
        writableDatabase.execSQL("UPDATE record SET seen = 1 WHERE key = ? AND seen = 0", arrayOf(key))
        changed()
    }

    /** まだ見ていない言い換え(古い順。[limit] は新しいものから数える)。 */
    fun unseenMirrors(since: Long, limit: Int): List<NotifRecord> =
        query("SELECT * FROM record WHERE lane = 'REPLACE' AND applied = 1 AND seen = 0 AND created_at >= $since ORDER BY id DESC LIMIT $limit").reversed()

    /** 保持期間と件数の上限を超えたものを消す。 */
    fun prune(now: Long) {
        val db = writableDatabase
        for ((applied, keep, max) in listOf(Triple(0, Records.KEEP_MS, Records.MAX), Triple(1, Records.KEEP_APPLIED_MS, Records.MAX_APPLIED))) {
            db.execSQL("DELETE FROM record WHERE applied = $applied AND created_at < ${now - keep}")
            db.execSQL("DELETE FROM record WHERE applied = $applied AND id NOT IN (SELECT id FROM record WHERE applied = $applied ORDER BY id DESC LIMIT $max)")
        }
    }

    /** 新しい順。 */
    fun all(): List<NotifRecord> = query("SELECT * FROM record ORDER BY id DESC")

    private fun query(sql: String): List<NotifRecord> = readableDatabase.rawQuery(sql, null).use { c ->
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
            lane = Lane.entries.firstOrNull { it.name == string("lane") } ?: Lane.PASS,
            applied = long("applied") != 0L,
            digest = DigestState.entries.firstOrNull { it.name == string("digest") } ?: DigestState.NONE,
            seen = long("seen") != 0L,
            createdAt = long("created_at"),
        )
    }
}
