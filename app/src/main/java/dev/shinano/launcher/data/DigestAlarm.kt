package dev.shinano.launcher.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import dev.shinano.launcher.domain.DigestSchedule
import dev.shinano.launcher.service.DigestReceiver
import java.time.ZonedDateTime

/** ダイジェストの時刻の予約(SPEC-M18 C6)。正確でないアラームなので、権限は要らない(数分ずれることがある)。 */
class DigestAlarm(private val context: Context) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    fun schedule(times: List<Int>) {
        val pending = PendingIntent.getBroadcast(
            context, 0, Intent(context, DigestReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val next = DigestSchedule.next(ZonedDateTime.now(), times)
        if (next == null) alarms.cancel(pending) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), pending)
    }
}
