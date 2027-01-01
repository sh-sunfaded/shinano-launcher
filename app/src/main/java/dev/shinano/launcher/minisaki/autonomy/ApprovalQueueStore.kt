package dev.shinano.launcher.minisaki.autonomy

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * M27b 承認キューの端末側 SQLite 保存(ENG-26)。
 * サーバから取得した承認待ちカードと、未送信の承認/修正/破棄の決定を保持する(オフライン耐性)。
 * バックアップ・端末移行からは `res/xml` で除外する。
 */
class ApprovalQueueStore(context: Context) : SQLiteOpenHelper(context, "mini_saki_approvals.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE approval_item (
                id TEXT PRIMARY KEY,
                capture_id TEXT NOT NULL,
                json TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE approval_decision (
                approval_id TEXT PRIMARY KEY,
                capture_id TEXT NOT NULL,
                decision TEXT NOT NULL,
                json TEXT NOT NULL,
                decided_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /**
     * サーバの承認待ち一覧でローカルを置換する。
     * ローカルで既に決定済み(未送信含む)または却下記憶済みのキャプチャは再表示しない。
     */
    @Synchronized
    fun replacePending(items: List<ApprovalQueueItem>, rejectedIds: Set<String>) {
        val db = writableDatabase
        val decidedIds = HashSet<String>()
        db.rawQuery("SELECT approval_id FROM approval_decision", null).use { c ->
            while (c.moveToNext()) decidedIds += c.getString(0)
        }
        val filtered = items.filter { it.id !in decidedIds && it.id !in rejectedIds && it.captureId !in rejectedIds }
        db.beginTransaction()
        try {
            db.delete("approval_item", null, null)
            for (item in filtered) {
                db.insert(
                    "approval_item",
                    null,
                    ContentValues().apply {
                        put("id", item.id)
                        put("capture_id", item.captureId)
                        put("json", ApprovalQueueCodec.encodeItem(item))
                        put("created_at", item.createdAt)
                    },
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun pendingItems(): List<ApprovalQueueItem> =
        readableDatabase.rawQuery("SELECT json FROM approval_item ORDER BY created_at ASC", null).use { c ->
            buildList {
                while (c.moveToNext()) ApprovalQueueCodec.decodeItem(c.getString(0))?.let(::add)
            }
        }

    /** 承認/修正/破棄をローカルへ保存し、表示中カードから即座に外す。 */
    @Synchronized
    fun recordDecision(item: ApprovalQueueItem, payload: ApprovalDecisionPayload) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("approval_item", "id = ?", arrayOf(item.id))
            db.insertWithOnConflict(
                "approval_decision",
                null,
                ContentValues().apply {
                    put("approval_id", payload.approvalId)
                    put("capture_id", item.captureId)
                    put("decision", payload.decision)
                    put("json", ApprovalQueueCodec.encodeDecision(payload))
                    put("decided_at", payload.decidedAt)
                },
                SQLiteDatabase.CONFLICT_REPLACE,
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun pendingDecisions(): List<ApprovalDecisionPayload> =
        readableDatabase.rawQuery("SELECT json FROM approval_decision ORDER BY decided_at ASC", null).use { c ->
            buildList {
                while (c.moveToNext()) ApprovalQueueCodec.decodeDecision(c.getString(0))?.let(::add)
            }
        }

    @Synchronized
    fun deleteDecisions(acceptedIds: Collection<String>) {
        if (acceptedIds.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            acceptedIds.forEach { db.delete("approval_decision", "approval_id = ?", arrayOf(it)) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun clearAll() {
        writableDatabase.delete("approval_item", null, null)
        writableDatabase.delete("approval_decision", null, null)
    }
}
