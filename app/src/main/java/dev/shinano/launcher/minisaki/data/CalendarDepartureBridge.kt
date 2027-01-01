package dev.shinano.launcher.minisaki.data

import android.Manifest
import android.annotation.SuppressLint
import android.app.usage.UsageStatsManager
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import dev.shinano.launcher.minisaki.domain.CalendarEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * カレンダー予定・単発測位・UsageStats の安全な読み出し口(ENG-12 7・8 / ENG-16)。
 *
 * - 権限が未許可なら例外を投げず空結果を返す(すべてオプトイン)。
 * - 位置情報は予定駆動の単発測位のみ(常時追跡・ジオフェンス・背景位置情報は一切使わない)。
 * - 取得した座標は呼び出し元で即座に使い切り、保存・送信しない。
 */
class CalendarDepartureBridge(private val context: Context) {
    private val appContext = context.applicationContext

    fun hasCalendarPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun hasCoarseLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** これから [windowMinutes] 分以内に始まる予定を読み取る。 */
    suspend fun upcomingEvents(nowMs: Long, windowMinutes: Int = 120): List<CalendarEvent> = withContext(Dispatchers.IO) {
        if (!hasCalendarPermission()) return@withContext emptyList()
        val endMs = nowMs + windowMinutes * 60_000L
        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(builder, nowMs - 5 * 60_000L)
        ContentUris.appendId(builder, endMs)
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.ALL_DAY,
        )
        runCatching {
            appContext.contentResolver.query(
                builder.build(),
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { c ->
                buildList {
                    while (c.moveToNext() && size < 20) {
                        add(
                            CalendarEvent(
                                id = c.getLong(0),
                                title = c.getString(1).orEmpty(),
                                startMs = c.getLong(2),
                                endMs = c.getLong(3),
                                location = c.getString(4),
                                allDay = c.getInt(5) != 0,
                            ),
                        )
                    }
                }
            }.orEmpty()
        }.getOrDefault(emptyList())
    }

    /**
     * 予定駆動の単発測位(ENG-12 8)。座標はメモリ上でのみ扱い、保存・送信しない。
     * タイムアウトまたは未許可なら null を返す。
     */
    @SuppressLint("MissingPermission")
    suspend fun singleShotLocation(): Pair<Double, Double>? {
        if (!hasCoarseLocationPermission()) return null
        val lm = appContext.getSystemService(LocationManager::class.java) ?: return null
        val provider = when {
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            else -> return null
        }
        val location: Location? = if (Build.VERSION.SDK_INT >= 30) {
            withTimeoutOrNull(LOCATION_TIMEOUT_MS) {
                suspendCancellableCoroutine { cont ->
                    val signal = CancellationSignal()
                    cont.invokeOnCancellation { signal.cancel() }
                    runCatching {
                        lm.getCurrentLocation(provider, signal, appContext.mainExecutor) { loc ->
                            if (cont.isActive) cont.resume(loc)
                        }
                    }.onFailure { if (cont.isActive) cont.resume(null) }
                }
            }
        } else {
            runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
        }
        return location?.let { it.latitude to it.longitude }
    }

    /**
     * 任意の UsageStats 集計(アプリ別最終使用時刻・直近 1 時間の最大単一アプリ使用分数)。
     * 使用状況へのアクセスが未許可なら空を返す(画面点灯時間ベースの酷使スコアと Launcher 使用記録にフォールバック)。
     */
    suspend fun queryUsageSummary(nowMs: Long, days: Int = 60): Pair<Map<String, Long>, Int> = withContext(Dispatchers.IO) {
        val usm = appContext.getSystemService(UsageStatsManager::class.java) ?: return@withContext (emptyMap<String, Long>() to 0)
        runCatching {
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, nowMs - days * DAY_MS, nowMs).orEmpty()
            val lastUsed = HashMap<String, Long>()
            for (s in stats) {
                if (s.lastTimeUsed > (lastUsed[s.packageName] ?: 0L)) lastUsed[s.packageName] = s.lastTimeUsed
            }
            val recent = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, nowMs - HOUR_MS, nowMs).orEmpty()
            val maxRecentMin = recent.maxOfOrNull { (it.totalTimeInForeground / 60_000L).toInt() } ?: 0
            lastUsed to maxRecentMin
        }.getOrDefault(emptyMap<String, Long>() to 0)
    }

    private companion object {
        const val LOCATION_TIMEOUT_MS = 4_000L
        const val HOUR_MS = 60L * 60 * 1000
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
