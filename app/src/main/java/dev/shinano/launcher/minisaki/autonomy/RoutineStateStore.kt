package dev.shinano.launcher.minisaki.autonomy

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.serialization.json.Json

/**
 * 自律実行系のローカル SQLite ストア(ENG-19 / ENG-21)。
 * - `routine_runs`: ステップ状態・冪等キー・再開位置
 * - `action_log`: 行動ログ＋provenance＋1 行理由(7 日保持)
 * - `routine_outcomes`: ルーチン別成功/失敗/承認/却下/あとで/wrong 履歴(信頼昇降格用)
 * バックアップ・端末移行から除外する。
 */
class AutonomyStateStore(context: Context) : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, 1) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE routine_runs (
                idempotency_key TEXT PRIMARY KEY,
                run_id TEXT NOT NULL,
                routine_id TEXT NOT NULL,
                state_json TEXT NOT NULL,
                status TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE action_log (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                routine_id TEXT NOT NULL,
                step_id TEXT NOT NULL,
                action TEXT NOT NULL,
                level TEXT NOT NULL,
                outcome TEXT NOT NULL,
                provenance TEXT NOT NULL,
                reason_line TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE routine_outcomes (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                routine_id TEXT NOT NULL,
                kind TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_action_log_time ON action_log(created_at)")
        db.execSQL("CREATE INDEX idx_outcomes_time ON routine_outcomes(created_at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    @Synchronized
    fun findRun(idempotencyKey: String): RoutineRunState? =
        readableDatabase.rawQuery("SELECT state_json FROM routine_runs WHERE idempotency_key = ?", arrayOf(idempotencyKey)).use { c ->
            if (c.moveToFirst()) runCatching { json.decodeFromString(RoutineRunState.serializer(), c.getString(0)) }.getOrNull() else null
        }

    @Synchronized
    fun saveRun(state: RoutineRunState) {
        writableDatabase.insertWithOnConflict(
            "routine_runs",
            null,
            ContentValues().apply {
                put("idempotency_key", state.idempotencyKey)
                put("run_id", state.runId)
                put("routine_id", state.routineId)
                put("state_json", json.encodeToString(RoutineRunState.serializer(), state))
                put("status", state.status.name)
                put("updated_at", state.updatedAtMs)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    /** クラッシュ等で途中終了した RUNNING / QUEUED ルーチンを取得して再開に使う。 */
    @Synchronized
    fun incompleteRuns(): List<RoutineRunState> =
        readableDatabase.rawQuery(
            "SELECT state_json FROM routine_runs WHERE status IN ('RUNNING', 'QUEUED') ORDER BY updated_at ASC LIMIT 10",
            null,
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    runCatching { json.decodeFromString(RoutineRunState.serializer(), c.getString(0)) }.getOrNull()?.let(::add)
                }
            }
        }

    @Synchronized
    fun appendLog(entry: ActionLogEntry) {
        writableDatabase.insert(
            "action_log",
            null,
            ContentValues().apply {
                put("routine_id", entry.routineId)
                put("step_id", entry.stepId)
                put("action", entry.action)
                put("level", entry.level.name)
                put("outcome", entry.outcome)
                put("provenance", entry.provenance)
                put("reason_line", entry.reasonLine)
                put("created_at", entry.createdAtMs)
            },
        )
        prune(entry.createdAtMs)
    }

    @Synchronized
    fun recentLogs(limit: Int = 30): List<ActionLogEntry> =
        readableDatabase.rawQuery(
            "SELECT id, routine_id, step_id, action, level, outcome, provenance, reason_line, created_at FROM action_log ORDER BY id DESC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        ActionLogEntry(
                            id = c.getLong(0),
                            routineId = c.getString(1),
                            stepId = c.getString(2),
                            action = c.getString(3),
                            level = runCatching { AutonomyLevel.valueOf(c.getString(4)) }.getOrDefault(AutonomyLevel.A0),
                            outcome = c.getString(5),
                            provenance = c.getString(6),
                            reasonLine = c.getString(7),
                            createdAtMs = c.getLong(8),
                        ),
                    )
                }
            }
        }

    @Synchronized
    fun recordOutcome(routineId: String, kind: OutcomeKind, nowMs: Long = System.currentTimeMillis()) {
        writableDatabase.insert(
            "routine_outcomes",
            null,
            ContentValues().apply {
                put("routine_id", routineId)
                put("kind", kind.name)
                put("created_at", nowMs)
            },
        )
        prune(nowMs)
    }

    @Synchronized
    fun outcomeSummary(sinceMs: Long): Map<String, RoutineOutcomeStats> {
        val map = LinkedHashMap<String, MutableMap<OutcomeKind, Int>>()
        readableDatabase.rawQuery(
            "SELECT routine_id, kind, COUNT(*) FROM routine_outcomes WHERE created_at >= ? GROUP BY routine_id, kind",
            arrayOf(sinceMs.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                val rid = c.getString(0)
                val kind = runCatching { OutcomeKind.valueOf(c.getString(1)) }.getOrNull() ?: continue
                val cnt = c.getInt(2)
                map.getOrPut(rid) { LinkedHashMap() }[kind] = cnt
            }
        }
        return map.mapValues { (rid, counts) ->
            RoutineOutcomeStats(
                routineId = rid,
                success = counts[OutcomeKind.SUCCESS] ?: 0,
                recovered = counts[OutcomeKind.RECOVERED] ?: 0,
                failed = counts[OutcomeKind.FAILED] ?: 0,
                approved = counts[OutcomeKind.APPROVED] ?: 0,
                rejected = counts[OutcomeKind.REJECTED] ?: 0,
                deferred = counts[OutcomeKind.DEFERRED] ?: 0,
                wrong = counts[OutcomeKind.WRONG] ?: 0,
            )
        }
    }

    @Synchronized
    fun clearAll() {
        writableDatabase.delete("routine_runs", null, null)
        writableDatabase.delete("action_log", null, null)
        writableDatabase.delete("routine_outcomes", null, null)
    }

    private fun prune(nowMs: Long) {
        val rawCutoff = nowMs - RAW_KEEP_DAYS * DAY_MS
        val aggCutoff = nowMs - OUTCOME_KEEP_DAYS * DAY_MS
        writableDatabase.delete("action_log", "created_at < ?", arrayOf(rawCutoff.toString()))
        writableDatabase.delete("routine_runs", "updated_at < ? AND status NOT IN ('RUNNING', 'QUEUED', 'WAITING_A2')", arrayOf(rawCutoff.toString()))
        writableDatabase.delete("routine_outcomes", "created_at < ?", arrayOf(aggCutoff.toString()))
    }

    companion object {
        const val DB_NAME = "mini_saki_autonomy.db"
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val RAW_KEEP_DAYS = 7
        private const val OUTCOME_KEEP_DAYS = 90
    }
}
