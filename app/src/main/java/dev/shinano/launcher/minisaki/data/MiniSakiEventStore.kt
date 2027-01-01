package dev.shinano.launcher.minisaki.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dev.shinano.launcher.minisaki.domain.MiniSakiEventType
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant

/**
 * Muse へ送るイベント集計レポート(ENG-12 4 / ENG-15)。
 * 件数と種別のみを送り、通知本文・生座標・使用アプリ生ログ・個人識別子は一切含めない。
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class PersonaEventReport(
    @SerialName("schema_version") val schemaVersion: Int = 1,
    @SerialName("generated_at") val generatedAt: String,
    @SerialName("period_days") val periodDays: Int = 7,
    @EncodeDefault @SerialName("applied_pack_version") val appliedPackVersion: Int = 0,
    @SerialName("rejected_packs") val rejectedPacks: List<RejectedPack> = emptyList(),
    val counts: Map<String, Int> = emptyMap(),
    @SerialName("wrong_counts") val wrongCounts: Map<String, Int> = emptyMap(),
    val streaks: Map<String, Int> = emptyMap(),
    @SerialName("focus_completed") val focusCompleted: Int = 0,
) {
    @Serializable
    data class RejectedPack(val version: Int, val code: String)

    fun toJson(pretty: Boolean = false): String = (if (pretty) prettyJson else compactJson).encodeToString(serializer(), this)

    companion object {
        private val compactJson = Json { encodeDefaults = true }
        private val prettyJson = Json { prettyPrint = true; encodeDefaults = true }
    }
}

/**
 * ミニ咲季のイベント集計ストア(SQLite)。
 * 種別・時刻・wrong 印だけを記録し、生テキストや位置座標は列自体を持たない。バックアップ対象外。
 */
class MiniSakiEventStore(context: Context) : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE event_log (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                event_type TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                wrong INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_event_log_time ON event_log(created_at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    @Synchronized
    fun record(type: MiniSakiEventType, nowMs: Long = System.currentTimeMillis(), wrong: Boolean = false) {
        writableDatabase.insert(
            "event_log",
            null,
            ContentValues().apply {
                put("event_type", type.code)
                put("created_at", nowMs)
                put("wrong", if (wrong) 1 else 0)
            },
        )
        prune(nowMs)
    }

    @Synchronized
    fun markLastWrong(type: MiniSakiEventType, nowMs: Long = System.currentTimeMillis()) {
        val updated = writableDatabase.rawQuery(
            "SELECT id FROM event_log WHERE event_type = ? ORDER BY id DESC LIMIT 1",
            arrayOf(type.code),
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        if (updated != null) {
            writableDatabase.update(
                "event_log",
                ContentValues().apply { put("wrong", 1) },
                "id = ?",
                arrayOf(updated.toString()),
            )
        } else {
            record(type, nowMs, wrong = true)
        }
    }

    @Synchronized
    fun aggregate(
        nowMs: Long,
        periodDays: Int = 7,
        appliedPackVersion: Int = 0,
        rejectedPacks: Map<Int, String> = emptyMap(),
        streaks: Map<String, Int> = emptyMap(),
        focusCompleted: Int = 0,
    ): PersonaEventReport {
        prune(nowMs)
        val since = nowMs - periodDays * DAY_MS
        val counts = LinkedHashMap<String, Int>()
        val wrongs = LinkedHashMap<String, Int>()
        readableDatabase.rawQuery(
            "SELECT event_type, COUNT(*), SUM(wrong) FROM event_log WHERE created_at >= ? GROUP BY event_type ORDER BY event_type",
            arrayOf(since.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                val code = c.getString(0)
                val total = c.getInt(1)
                val wrong = c.getInt(2)
                if (total > 0) counts[code] = total
                if (wrong > 0) wrongs[code] = wrong
            }
        }
        return PersonaEventReport(
            schemaVersion = 1,
            generatedAt = Instant.ofEpochMilli(nowMs).toString(),
            periodDays = periodDays,
            appliedPackVersion = appliedPackVersion,
            rejectedPacks = rejectedPacks.entries.sortedBy { it.key }.takeLast(20).map { PersonaEventReport.RejectedPack(it.key, it.value) },
            counts = counts,
            wrongCounts = wrongs,
            streaks = streaks,
            focusCompleted = focusCompleted.coerceAtLeast(0),
        )
    }

    @Synchronized
    fun clear() {
        writableDatabase.delete("event_log", null, null)
    }

    private fun prune(nowMs: Long) {
        val cutoff = nowMs - KEEP_DAYS * DAY_MS
        writableDatabase.delete("event_log", "created_at < ?", arrayOf(cutoff.toString()))
    }

    companion object {
        const val DB_NAME = "mini_saki_events.db"
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val KEEP_DAYS = 30
    }
}
