package dev.shinano.launcher.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.shinano.launcher.AppContainer

/** ダイジェストの時刻(SPEC-M18 M20)。まとめて配信し、次の時刻を予約し直す。 */
class DigestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        AppContainer.notifEditor.deliverDigest { result.finish() }
    }
}
