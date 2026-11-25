package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ClockFormatTest {
    private val tokyo = ZoneId.of("Asia/Tokyo")

    private fun ms(mo: Int, d: Int, h: Int, mi: Int, s: Int = 0, nanos: Int = 0, zone: ZoneId = tokyo) =
        ZonedDateTime.of(2026, mo, d, h, mi, s, nanos, zone).toInstant().toEpochMilli()

    @Test fun date_isMd_withoutZeroPadding() {
        assertEquals("11/25", ClockFormat.date(ms(11, 25, 9, 41), tokyo))
        assertEquals("1/5", ClockFormat.date(ms(1, 5, 9, 41), tokyo))
        assertEquals("12/31", ClockFormat.date(ms(12, 31, 23, 59), tokyo))
    }

    @Test fun time_is24Hour_zeroPadded() {
        assertEquals("09:41", ClockFormat.time(ms(11, 25, 9, 41), tokyo))
        assertEquals("00:05", ClockFormat.time(ms(11, 25, 0, 5), tokyo))
        assertEquals("13:00", ClockFormat.time(ms(11, 25, 13, 0), tokyo))
        assertEquals("23:59", ClockFormat.time(ms(11, 25, 23, 59), tokyo))
    }

    @Test fun dateAndTime_followTheZone() {
        val t = ms(11, 25, 23, 30, zone = tokyo) // 東京 23:30 = UTC 14:30
        assertEquals("14:30", ClockFormat.time(t, ZoneId.of("UTC")))
        assertEquals("11/25", ClockFormat.date(t, ZoneId.of("UTC")))
        // 東京 11/25 23:30 は、UTC+13 では翌日
        assertEquals("11/26", ClockFormat.date(t, ZoneId.of("Pacific/Auckland")))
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
