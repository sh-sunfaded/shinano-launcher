package dev.shinano.launcher.minisaki.autonomy

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * 実測回収カテゴリ(ENG-22 第10節)。
 * D0 / D1 / D2 は初回ポリシーから既定有効(2027-01-01 プロデューサー決定)。
 * D3 は一切収集しない(スキーマ・バリデータ双方で強制拒否)。
 */
@Serializable
enum class MeasurementCategory(val label: String, val summary: String) {
    D0("D0 運用実測", "ルーチン成功/失敗・介入・承認/wrong・クラッシュ・同期・Shinano自体の電池/メモリ帯"),
    D1("D1 生活集計", "起床/就寝時刻帯・画面ON時間帯別・通知レーン件数・キャプチャ件数・ストリーク・充電"),
    D2("D2 端末実測", "バッテリー消耗/充電速度帯・ストレージ帯・ネットワーク種別時間・アプリ使用分数・休眠アプリ数");
}

/** 初回承認および Muse 提案の計測ポリシー(ENG-22)。 */
@Serializable
data class MeasurementPolicy(
    val version: Int = 1,
    val note: String = "初回計測ポリシー: D0(運用実測)・D1(生活集計)・D2(端末実測)を有効化。D3(生データ)は収集しません。",
    @SerialName("d0_enabled") val d0Enabled: Boolean = true,
    @SerialName("d1_enabled") val d1Enabled: Boolean = true,
    @SerialName("d2_enabled") val d2Enabled: Boolean = true,
) {
    fun isEnabled(cat: MeasurementCategory): Boolean = when (cat) {
        MeasurementCategory.D0 -> d0Enabled
        MeasurementCategory.D1 -> d1Enabled
        MeasurementCategory.D2 -> d2Enabled
    }

    fun withCategory(cat: MeasurementCategory, enabled: Boolean): MeasurementPolicy = when (cat) {
        MeasurementCategory.D0 -> copy(d0Enabled = enabled)
        MeasurementCategory.D1 -> copy(d1Enabled = enabled)
        MeasurementCategory.D2 -> copy(d2Enabled = enabled)
    }

    /** 過去にオフにしたカテゴリを再提案・再有効化しない(ENG-22 受け入れ条件)。 */
    fun respectDisabled(disabledCategories: Set<String>): MeasurementPolicy = copy(
        d0Enabled = d0Enabled && "D0" !in disabledCategories,
        d1Enabled = d1Enabled && "D1" !in disabledCategories,
        d2Enabled = d2Enabled && "D2" !in disabledCategories,
    )
}

/** D0: 運用実測(固定スキーマ、自由文字列なし)。 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class D0Metrics(
    @EncodeDefault @SerialName("routine_success") val routineSuccess: Int = 0,
    @EncodeDefault @SerialName("routine_recovered") val routineRecovered: Int = 0,
    @EncodeDefault @SerialName("routine_failed") val routineFailed: Int = 0,
    @EncodeDefault val interventions: Int = 0,
    @EncodeDefault @SerialName("a2_approved") val a2Approved: Int = 0,
    @EncodeDefault @SerialName("a2_rejected") val a2Rejected: Int = 0,
    @EncodeDefault @SerialName("a2_deferred") val a2Deferred: Int = 0,
    @EncodeDefault @SerialName("wrong_marks") val wrongMarks: Int = 0,
    @EncodeDefault val crashes: Int = 0,
    @EncodeDefault @SerialName("sync_batches") val syncBatches: Int = 0,
    @EncodeDefault @SerialName("sync_bytes_kb") val syncBytesKb: Int = 0,
    @EncodeDefault @SerialName("wakeup_count") val wakeupCount: Int = 0,
    @EncodeDefault @SerialName("routine_latency_band") val routineLatencyBand: String = "fast_lt_50ms",
    @EncodeDefault @SerialName("shinano_battery_band") val shinanoBatteryBand: String = "lt_0_5pct",
    @EncodeDefault @SerialName("shinano_memory_band") val shinanoMemoryBand: String = "100_200mb",
)

/** D1: 生活集計(時刻は帯、数値は丸め/件数のみ)。 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class D1Metrics(
    @EncodeDefault @SerialName("wake_band") val wakeBand: String = "unknown",
    @EncodeDefault @SerialName("sleep_band") val sleepBand: String = "unknown",
    @EncodeDefault @SerialName("screen_on_by_band") val screenOnByBand: Map<String, Int> = emptyMap(),
    @EncodeDefault @SerialName("notif_lane_counts") val notifLaneCounts: Map<String, Int> = emptyMap(),
    @EncodeDefault @SerialName("capture_count") val captureCount: Int = 0,
    @EncodeDefault @SerialName("streak_best") val streakBest: Int = 0,
    @EncodeDefault @SerialName("charging_sessions") val chargingSessions: Int = 0,
)

/** D2: 端末実測(帯と丸め数値のみ)。 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class D2Metrics(
    @EncodeDefault @SerialName("battery_drain_band") val batteryDrainBand: String = "normal",
    @EncodeDefault @SerialName("charge_speed_band") val chargeSpeedBand: String = "normal",
    @EncodeDefault @SerialName("storage_free_band") val storageFreeBand: String = "gt_10gb",
    @EncodeDefault @SerialName("wifi_hours_rounded") val wifiHoursRounded: Int = 0,
    @EncodeDefault @SerialName("cellular_hours_rounded") val cellularHoursRounded: Int = 0,
    @EncodeDefault @SerialName("app_usage_by_category_min") val appUsageByCategoryMin: Map<String, Int> = emptyMap(),
    @EncodeDefault @SerialName("top_app_minutes_bucketed") val topAppMinutesBucketed: Map<String, Int> = emptyMap(),
    @EncodeDefault @SerialName("dormant_app_count") val dormantAppCount: Int = 0,
)

/** `mini_saki_measurement_v1` 送信ペイロード(冪等キー = 日付 × カテゴリ × 版、上限 50KB)。 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class MeasurementPayload(
    @EncodeDefault val schema: String = MeasurementValidator.SCHEMA_V1,
    @SerialName("idempotency_key") val idempotencyKey: String,
    /** YYYY-MM-DD */
    val date: String,
    val category: MeasurementCategory,
    @SerialName("policy_version") val policyVersion: Int,
    @SerialName("generated_at") val generatedAt: String,
    val d0: D0Metrics? = null,
    val d1: D1Metrics? = null,
    val d2: D2Metrics? = null,
) {
    fun toJson(pretty: Boolean = false): String =
        (if (pretty) MeasurementValidator.prettyJson else MeasurementValidator.compactJson).encodeToString(serializer(), this)
}

sealed interface MeasurementCheckResult {
    data class Ok(val payload: MeasurementPayload) : MeasurementCheckResult
    data class Rejected(val code: String, val detail: String = "") : MeasurementCheckResult
}

/** 計測ペイロードの厳格検証(ENG-22: D3 項目と生データの混入を確実に拒否)。 */
object MeasurementValidator {
    const val SCHEMA_V1 = "mini_saki_measurement_v1"
    const val MAX_DAILY_BYTES = 50 * 1024

    @OptIn(ExperimentalSerializationApi::class)
    val compactJson = Json { encodeDefaults = true; explicitNulls = false; ignoreUnknownKeys = false }
    @OptIn(ExperimentalSerializationApi::class)
    val prettyJson = Json { encodeDefaults = true; explicitNulls = false; prettyPrint = true; ignoreUnknownKeys = false }

    /** D3 禁止キー一覧(ENG-22)。1 つでも含まれていれば即拒否。 */
    val FORBIDDEN_D3_KEYS: Set<String> = setOf(
        "d3",
        "notification_body",
        "notif_text",
        "coordinates",
        "location_history",
        "latitude",
        "longitude",
        "lat",
        "lon",
        "contacts",
        "payment_details",
        "keystrokes",
        "screen_content",
        "health_raw",
        "minute_timeline",
    )

    private val datePattern = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    private val keyPattern = Regex("^\\d{4}-\\d{2}-\\d{2}:D[012]:\\d+$")
    private val coordLikePattern = Regex("-?\\d{1,2}\\.\\d{4,}\\s*,\\s*-?\\d{1,3}\\.\\d{4,}")

    fun idempotencyKey(date: String, category: MeasurementCategory, policyVersion: Int): String =
        "$date:${category.name}:$policyVersion"

    fun validate(rawJson: String): MeasurementCheckResult {
        val bytes = rawJson.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_DAILY_BYTES) return MeasurementCheckResult.Rejected("TOO_LARGE")

        val elem = runCatching { compactJson.parseToJsonElement(rawJson) as? JsonObject }.getOrNull()
            ?: return MeasurementCheckResult.Rejected("INVALID_JSON")

        if (hasForbiddenD3Key(elem)) return MeasurementCheckResult.Rejected("D3_FORBIDDEN")
        if (coordLikePattern.containsMatchIn(rawJson)) return MeasurementCheckResult.Rejected("COORDINATES_FORBIDDEN")

        val payload = runCatching { compactJson.decodeFromString(MeasurementPayload.serializer(), rawJson) }.getOrNull()
            ?: return MeasurementCheckResult.Rejected("UNKNOWN_OR_INVALID_FIELD")

        if (payload.schema != SCHEMA_V1) return MeasurementCheckResult.Rejected("UNKNOWN_SCHEMA")
        if (!datePattern.matches(payload.date)) return MeasurementCheckResult.Rejected("INVALID_DATE")
        val expectedKey = idempotencyKey(payload.date, payload.category, payload.policyVersion)
        if (!keyPattern.matches(payload.idempotencyKey) || payload.idempotencyKey != expectedKey) {
            return MeasurementCheckResult.Rejected("INVALID_IDEMPOTENCY_KEY")
        }
        val matchesCategory = when (payload.category) {
            MeasurementCategory.D0 -> payload.d0 != null && payload.d1 == null && payload.d2 == null
            MeasurementCategory.D1 -> payload.d1 != null && payload.d0 == null && payload.d2 == null
            MeasurementCategory.D2 -> payload.d2 != null && payload.d0 == null && payload.d1 == null
        }
        if (!matchesCategory) return MeasurementCheckResult.Rejected("CATEGORY_PAYLOAD_MISMATCH")
        return MeasurementCheckResult.Ok(payload)
    }

    private fun hasForbiddenD3Key(obj: JsonObject): Boolean {
        for ((k, v) in obj) {
            if (k.lowercase() in FORBIDDEN_D3_KEYS) return true
            if (v is JsonObject && hasForbiddenD3Key(v)) return true
        }
        return false
    }

    // ---- 粒度丸め/帯化ヘルパ(ENG-22) ----

    fun timeBand(hour: Int): String = when (hour) {
        in 4..6 -> "early_morning"
        in 7..10 -> "morning"
        in 11..13 -> "noon"
        in 14..17 -> "afternoon"
        in 18..21 -> "evening"
        in 22..23 -> "night"
        else -> "late_night"
    }

    fun memoryBandMb(pssMb: Int): String = when {
        pssMb < 100 -> "lt_100mb"
        pssMb < 200 -> "100_200mb"
        pssMb < 300 -> "200_300mb"
        else -> "gt_300mb"
    }

    fun storageFreeBandGb(freeGb: Long): String = when {
        freeGb < 2 -> "lt_2gb"
        freeGb < 5 -> "2_5gb"
        freeGb < 10 -> "5_10gb"
        else -> "gt_10gb"
    }

    fun latencyBandMs(ms: Long): String = when {
        ms < 50 -> "fast_lt_50ms"
        ms < 200 -> "normal_50_200ms"
        ms < 1000 -> "slow_200_1000ms"
        else -> "very_slow_gt_1s"
    }

    fun batteryDeltaBand(pct: Double): String = when {
        pct < 0.5 -> "lt_0_5pct"
        pct < 1.0 -> "0_5_1_0pct"
        pct < 2.0 -> "1_0_2_0pct"
        else -> "gt_2_0pct"
    }

    /** アプリ使用分数を 5 分単位に丸める(個人行動の詳細復元を防ぐ)。 */
    fun roundMinutes5(minutes: Int): Int = ((minutes.coerceAtLeast(0) + 2) / 5) * 5
}
