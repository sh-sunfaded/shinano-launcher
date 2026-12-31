package dev.shinano.launcher.domain

import java.time.ZonedDateTime

/** ダイジェストの時刻と睡眠時間(SPEC-M18 M20)。時刻は 0 時からの分。 */
object DigestSchedule {
    fun inSleep(minute: Int, start: Int, end: Int): Boolean = when {
        start == end -> false
        start < end -> minute in start until end
        else -> minute >= start || minute < end
    }

    fun isSleeping(minute: Int, config: EditorConfig): Boolean = config.sleepOn && inSleep(minute, config.sleepStart, config.sleepEnd)

    /** [now] より後の、最も近い配信時刻。時刻の指定がなければ null。 */
    fun next(now: ZonedDateTime, times: List<Int>): ZonedDateTime? =
        slots(now, times).filter { it.isAfter(now) }.minOrNull()

    /** [now] 以前の、最も近い配信時刻。これより前に控えたものは、配信が済んでいるはず。 */
    fun last(now: ZonedDateTime, times: List<Int>): ZonedDateTime? =
        slots(now, times).filter { !it.isAfter(now) }.maxOrNull()

    private fun slots(now: ZonedDateTime, times: List<Int>): List<ZonedDateTime> =
        (-1L..1L).flatMap { day ->
            times.filter { it in 0 until 24 * 60 }.map { m ->
                now.toLocalDate().plusDays(day).atTime(m / 60, m % 60).atZone(now.zone)
            }
        }

    fun format(minute: Int): String = "%02d:%02d".format(minute / 60, minute % 60)

    /** `4:30, 12:00` のような入力。1 つでも読めなければ null。 */
    fun parse(text: String): List<Int>? {
        val parts = text.split(',', '、', ' ').filter { it.isNotBlank() }
        val times = parts.mapNotNull { p ->
            Regex("(\\d{1,2}):(\\d{2})").matchEntire(p.trim())?.destructured?.let { (h, m) -> (h.toInt() * 60 + m.toInt()).takeIf { h.toInt() < 24 && m.toInt() < 60 } }
        }
        return times.takeIf { it.size == parts.size }?.distinct()?.sorted()
    }
}
