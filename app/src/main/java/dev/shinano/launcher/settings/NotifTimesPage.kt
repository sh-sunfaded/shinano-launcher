package dev.shinano.launcher.settings

import android.app.TimePickerDialog
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.DigestSchedule
import dev.shinano.launcher.domain.Settings
import dev.shinano.launcher.ui.SettingsAppIcon
import androidx.compose.ui.unit.dp

/** まとめを届ける時刻と、静かな時間(SPEC-M18 M20)。時刻は、端末の時刻の選択画面で選ぶ。 */
@Composable
internal fun NotifTimesPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    fun pick(initial: Int, onPick: (Int) -> Unit) =
        TimePickerDialog(context, android.R.style.Theme_DeviceDefault_Dialog_Alert, { _, h, m -> onPick(h * 60 + m) }, initial / 60, initial % 60, true).show()

    EditorScaffold("まとめの時刻と静かな時間", onBack) {
        item(key = "digest") { Heading("まとめを届ける時刻", "数分ずれることがあります。押すと変えられます") }
        items(config.digestTimes, key = { it }) { time ->
            ItemRow(DigestSchedule.format(time), trailing = {
                // 1 つもないと、まとめが届かなくなる。
                if (config.digestTimes.size > 1) SmallButton("消す") { saveEditor { it.copy(digestTimes = it.digestTimes - time) } }
            }) { pick(time) { new -> saveEditor { it.copy(digestTimes = (it.digestTimes - time + new).distinct().sorted()) } } }
        }
        item(key = "add") { ActionButton("時刻を追加", primary = false) { pick(12 * 60) { new -> saveEditor { it.copy(digestTimes = (it.digestTimes + new).distinct().sorted()) } } } }
        item(key = "quiet") { Heading("静かな時間", "この間、ペルソナの通知は音を出しません") }
        item(key = "on") { ItemRow("静かな時間を使う", trailing = { Switch(config.sleepOn) }) { saveEditor { it.copy(sleepOn = !it.sleepOn) } } }
        if (config.sleepOn) {
            item(key = "from") { ItemRow("始まり", trailing = { Txt(DigestSchedule.format(config.sleepStart), color = ACCENT, size = 18.sp) }) { pick(config.sleepStart) { t -> saveEditor { it.copy(sleepStart = t) } } } }
            item(key = "to") { ItemRow("終わり", trailing = { Txt(DigestSchedule.format(config.sleepEnd), color = ACCENT, size = 18.sp) }) { pick(config.sleepEnd) { t -> saveEditor { it.copy(sleepEnd = t) } } } }
        }
    }
}

/** 記録しないアプリと送信者。 */
@Composable
internal fun NotifMutedPage(settings: Settings, update: UpdateSettings, onBack: () -> Unit) {
    val label = rememberAppLabels()
    EditorScaffold("記録しない相手", onBack) {
        item(key = "note") { Hint("ここにある相手の通知は、判定も記録もせず、そのまま届けます。") }
        items(settings.notifProtectedApps.sortedBy(label), key = { "app:$it" }) { pkg ->
            ItemRow(label(pkg), "アプリ全体", leading = { SettingsAppIcon(pkg, 40.dp) }, trailing = { SmallButton("戻す") { update { it.copy(notifProtectedApps = it.notifProtectedApps - pkg) } } })
        }
        items(settings.notifProtectedSenders.sorted(), key = { "sender:$it" }) { key ->
            val pkg = key.substringBefore('\n')
            ItemRow(key.substringAfter('\n'), label(pkg), leading = { SettingsAppIcon(pkg, 40.dp) }, trailing = { SmallButton("戻す") { update { it.copy(notifProtectedSenders = it.notifProtectedSenders - key) } } })
        }
    }
}
