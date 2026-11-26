package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class ClockFormatTest {
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private val us = Locale.US

    private fun ms(mo: Int, d: Int, h: Int, mi: Int, s: Int = 0, nanos: Int = 0, zone: ZoneId = tokyo) =
        ZonedDateTime.of(2026, mo, d, h, mi, s, nanos, zone).toInstant().toEpochMilli()

    @Test fun date_enUs_isWeekdayMonthDay() {
        // SPEC-v0.2 HM3: `Thu, Nov 26` 形式。2026-11-26 は木曜日。
        assertEquals("Thu, Nov 26", ClockFormat.date(ms(11, 26, 10, 4), tokyo, "EEE, MMM d", us))
        assertEquals("Fri, Jan 2", ClockFormat.date(ms(1, 2, 9, 0), tokyo, "EEE, MMM d", us))
    }

    @Test fun date_followsThePatternAndLocale() {
        // 日本語ロケールでは、端末が返す並び(例: M月d日(EEE))がそのまま使われる。
        assertEquals("11月26日(木)", ClockFormat.date(ms(11, 26, 10, 4), tokyo, "M月d日(EEE)", Locale.JAPAN))
    }

    @Test fun time_24Hour_zeroPadded() {
        assertEquals("09:41", ClockFormat.time(ms(11, 25, 9, 41), tokyo, true, us))
        assertEquals("00:05", ClockFormat.time(ms(11, 25, 0, 5), tokyo, true, us))
        assertEquals("13:00", ClockFormat.time(ms(11, 25, 13, 0), tokyo, true, us))
        assertEquals("23:59", ClockFormat.time(ms(11, 25, 23, 59), tokyo, true, us))
    }

    @Test fun time_12Hour_hasNoAmPmAndNoLeadingZero() {
        assertEquals("9:41", ClockFormat.time(ms(11, 25, 9, 41), tokyo, false, us))
        assertEquals("12:05", ClockFormat.time(ms(11, 25, 0, 5), tokyo, false, us)) // 午前 0 時は 12:05
        assertEquals("1:00", ClockFormat.time(ms(11, 25, 13, 0), tokyo, false, us))
        assertEquals("11:59", ClockFormat.time(ms(11, 25, 23, 59), tokyo, false, us))
    }

    @Test fun dateAndTime_followTheZone() {
        val t = ms(11, 25, 23, 30, zone = tokyo) // 東京 23:30 = UTC 14:30
        assertEquals("14:30", ClockFormat.time(t, ZoneId.of("UTC"), true, us))
        assertEquals("Wed, Nov 25", ClockFormat.date(t, ZoneId.of("UTC"), "EEE, MMM d", us))
        // 東京 11/25 23:30 は、UTC+13 では翌日
        assertEquals("Thu, Nov 26", ClockFormat.date(t, ZoneId.of("Pacific/Auckland"), "EEE, MMM d", us))
    }

    @Test fun untilNextMinute_atMinuteStart_isFullMinute() =
        assertEquals(60_000L, ClockFormat.millisUntilNextMinute(ms(11, 25, 9, 41, 0), tokyo))

    @Test fun untilNextMinute_midMinute() =
        assertEquals(30_000L, ClockFormat.millisUntilNextMinute(ms(11, 25, 9, 41, 30), tokyo))

    @Test fun untilNextMinute_justBeforeBoundary() =
        assertEquals(500L, ClockFormat.millisUntilNextMinute(ms(11, 25, 9, 41, 59, 500_000_000), tokyo))

    @Test fun untilNextMinute_neverZero() {
        for (s in 0..59) {
            val v = ClockFormat.millisUntilNextMinute(ms(11, 25, 9, 41, s), tokyo)
            assert(v in 1..60_000) { "s=$s v=$v" }
        }
    }
}
