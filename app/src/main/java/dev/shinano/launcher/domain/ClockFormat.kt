package dev.shinano.launcher.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Home 最上部の時計の整形(S2)。日付は `M/d`、時刻は 24 時間表記の `HH:mm`。 */
object ClockFormat {
    private val date = DateTimeFormatter.ofPattern("M/d", Locale.ROOT)
    private val time = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

    fun date(now: Long, zone: ZoneId): String = date.format(Instant.ofEpochMilli(now).atZone(zone))

    fun time(now: Long, zone: ZoneId): String = time.format(Instant.ofEpochMilli(now).atZone(zone))

    /** 次の「分の境目」までのミリ秒。1 分ごとの更新を、分の境目に合わせるために使う(1〜60000)。 */
    fun millisUntilNextMinute(now: Long, zone: ZoneId): Long {
        val t = Instant.ofEpochMilli(now).atZone(zone)
        val intoMinute = t.second * 1000L + t.nano / 1_000_000
        return 60_000L - intoMinute
    }
}
