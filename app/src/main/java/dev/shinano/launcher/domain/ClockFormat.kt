package dev.shinano.launcher.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * ホームの時計ブロックの整形(SPEC-v0.2 HM3)。ロケール追従。
 * - 日付: ロケールに合った「曜日 月 日」の並び(en-US では `Thu, Nov 26`)。パターンは Android の
 *   `DateFormat.getBestDateTimePattern(locale, DATE_SKELETON)` から UI 側で得て渡す(この object は Android に依存しない)。
 * - 時刻: システムの 12/24 時間設定に従う。24 時間は `HH:mm`、12 時間は午前午後を付けない `h:mm`(Niagara の表記)。
 */
object ClockFormat {
    /** `DateFormat.getBestDateTimePattern` に渡すスケルトン。en-US では `EEE, MMM d` になる。 */
    const val DATE_SKELETON = "EEEMMMd"

    fun date(now: Long, zone: ZoneId, pattern: String, locale: Locale): String =
        DateTimeFormatter.ofPattern(pattern, locale).format(Instant.ofEpochMilli(now).atZone(zone))

    fun time(now: Long, zone: ZoneId, is24Hour: Boolean, locale: Locale): String {
        val pattern = if (is24Hour) "HH:mm" else "h:mm"
        return DateTimeFormatter.ofPattern(pattern, locale).format(Instant.ofEpochMilli(now).atZone(zone))
    }

    /** 次の「分の境目」までのミリ秒。1 分ごとの更新を、分の境目に合わせるために使う(1〜60000)。 */
    fun millisUntilNextMinute(now: Long, zone: ZoneId): Long {
        val t = Instant.ofEpochMilli(now).atZone(zone)
        val intoMinute = t.second * 1000L + t.nano / 1_000_000
        return 60_000L - intoMinute
    }
}
