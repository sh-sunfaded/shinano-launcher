package dev.shinano.launcher.minisaki.autonomy

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate

/**
 * 日次実測集計(D0/D1/D2)のローカル SQLite ストア(ENG-22)。
 * - 集計は 90 日保持、冪等キー単位で送信済み管理(二重送信で二重計上しない)
 * - 送信前プレビュー([previewAll])・いつでも全削除([clearAll])を提供
 * - バックアップ・端末移行から除外する
 */
class MeasurementStore(context: Context) : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, 1) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE daily_measurements (
                date TEXT NOT NULL,
                category TEXT NOT NULL,
                payload_json TEXT NOT NULL,
                updated_at INTEGER NOT NULL,
                sent_key TEXT,
                PRIMARY KEY (date, category)
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    @Synchronized
    fun updateD0(date: String, nowMs: Long = System.currentTimeMillis(), transform: (D0Metrics) -> D0Metrics) {
        val current = readCategory(date, MeasurementCategory.D0)?.let {
            runCatching { json.decodeFromString(D0Metrics.serializer(), it) }.getOrNull()
        } ?: D0Metrics()
        saveCategory(date, MeasurementCategory.D0, json.encodeToString(D0Metrics.serializer(), transform(current)), nowMs)
    }

    @Synchronized
    fun updateD1(date: String, nowMs: Long = System.currentTimeMillis(), transform: (D1Metrics) -> D1Metrics) {
        val current = readCategory(date, MeasurementCategory.D1)?.let {
            runCatching { json.decodeFromString(D1Metrics.serializer(), it) }.getOrNull()
        } ?: D1Metrics()
        saveCategory(date, MeasurementCategory.D1, json.encodeToString(D1Metrics.serializer(), transform(current)), nowMs)
    }

    @Synchronized
    fun updateD2(date: String, nowMs: Long = System.currentTimeMillis(), transform: (D2Metrics) -> D2Metrics) {
        val current = readCategory(date, MeasurementCategory.D2)?.let {
            runCatching { json.decodeFromString(D2Metrics.serializer(), it) }.getOrNull()
        } ?: D2Metrics()
        saveCategory(date, MeasurementCategory.D2, json.encodeToString(D2Metrics.serializer(), transform(current)), nowMs)
    }

    /** 送信対象ペイロード一覧を組み立てる(有効カテゴリのみ、すでに同じ冪等キーで送ったものはスキップ)。 */
    @Synchronized
    fun buildPendingPayloads(
        policy: MeasurementPolicy,
        nowMs: Long = System.currentTimeMillis(),
        includeAlreadySent: Boolean = false,
    ): List<MeasurementPayload> {
        prune(nowMs)
        val genAt = Instant.ofEpochMilli(nowMs).toString()
        val result = mutableListOf<MeasurementPayload>()
        readableDatabase.rawQuery(
            "SELECT date, category, payload_json, sent_key FROM daily_measurements ORDER BY date DESC, category ASC LIMIT 30",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val date = c.getString(0)
                val cat = runCatching { MeasurementCategory.valueOf(c.getString(1)) }.getOrNull() ?: continue
                if (!policy.isEnabled(cat)) continue
                val raw = c.getString(2)
                val sentKey = c.getString(3)
                val key = MeasurementValidator.idempotencyKey(date, cat, policy.version)
                if (!includeAlreadySent && sentKey == key) continue
                val payload = when (cat) {
                    MeasurementCategory.D0 -> runCatching { json.decodeFromString(D0Metrics.serializer(), raw) }.getOrNull()?.let {
                        MeasurementPayload(idempotencyKey = key, date = date, category = cat, policyVersion = policy.version, generatedAt = genAt, d0 = it)
                    }
                    MeasurementCategory.D1 -> runCatching { json.decodeFromString(D1Metrics.serializer(), raw) }.getOrNull()?.let {
                        MeasurementPayload(idempotencyKey = key, date = date, category = cat, policyVersion = policy.version, generatedAt = genAt, d1 = it)
                    }
                    MeasurementCategory.D2 -> runCatching { json.decodeFromString(D2Metrics.serializer(), raw) }.getOrNull()?.let {
                        MeasurementPayload(idempotencyKey = key, date = date, category = cat, policyVersion = policy.version, generatedAt = genAt, d2 = it)
                    }
                } ?: continue
                if (MeasurementValidator.validate(payload.toJson()) is MeasurementCheckResult.Ok) {
                    result += payload
                }
            }
        }
        return result
    }

    @Synchronized
    fun markSent(payload: MeasurementPayload) {
        writableDatabase.update(
            "daily_measurements",
            ContentValues().apply { put("sent_key", payload.idempotencyKey) },
            "date = ? AND category = ?",
            arrayOf(payload.date, payload.category.name),
        )
    }

    /** 送信前プレビュー用 JSON(ENG-22)。 */
    @Synchronized
    fun previewJson(policy: MeasurementPolicy, nowMs: Long = System.currentTimeMillis()): String {
        val list = buildPendingPayloads(policy, nowMs, includeAlreadySent = true).take(9)
        if (list.isEmpty()) return "送信対象の実測データはまだありません。"
        return list.joinToString("\n\n") { it.toJson(pretty = true) }
    }

    @Synchronized
    fun clearAll() {
        writableDatabase.delete("daily_measurements", null, null)
    }

    private fun readCategory(date: String, cat: MeasurementCategory): String? =
        readableDatabase.rawQuery(
            "SELECT payload_json FROM daily_measurements WHERE date = ? AND category = ?",
            arrayOf(date, cat.name),
        ).use { c -> if (c.moveToFirst()) c.getString(0) else null }

    private fun saveCategory(date: String, cat: MeasurementCategory, body: String, nowMs: Long) {
        writableDatabase.insertWithOnConflict(
            "daily_measurements",
            null,
            ContentValues().apply {
                put("date", date)
                put("category", cat.name)
                put("payload_json", body)
                put("updated_at", nowMs)
                putNull("sent_key") // 更新されたら次バッチで差分送信
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
        prune(nowMs)
    }

    private fun prune(nowMs: Long) {
        val cutoffDate = LocalDate.now().minusDays(KEEP_DAYS.toLong()).toString()
        writableDatabase.delete("daily_measurements", "date < ?", arrayOf(cutoffDate))
    }

    companion object {
        const val DB_NAME = "mini_saki_measurements.db"
        private const val KEEP_DAYS = 90
    }
}
