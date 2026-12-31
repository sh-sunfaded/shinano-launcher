package dev.shinano.launcher.settings

import android.app.TimePickerDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.DigestSchedule
import dev.shinano.launcher.domain.Settings
import dev.shinano.launcher.ui.SettingsAppIcon

/** まとめを届ける時刻と、静かな時間(SPEC-M18 M20)。時刻は、端末の時刻の選択画面で選ぶ。 */
@Composable
internal fun TimesPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    fun pick(initial: Int, onPick: (Int) -> Unit) = TimePickerDialog(context, { _, h, m -> onPick(h * 60 + m) }, initial / 60, initial % 60, true).show()

    PageFrame(Page.Times.title, onBack) {
        item(key = "digest") { Heading("まとめて通知する時刻") }
        groupItems(config.digestTimes + ADD, key = { it }) { time ->
            if (time == ADD) {
                Item("時刻を追加", lead = { GlyphCircle(Glyph.Plus) }, accent = true) { pick(12 * 60) { new -> saveEditor { it.copy(digestTimes = (it.digestTimes + new).distinct().sorted()) } } }
            } else {
                Item(DigestSchedule.format(time), trail = {
                    // 1 つもないと、まとめが届かなくなる。
                    if (config.digestTimes.size > 1) TextButton("削除") { saveEditor { if (it.digestTimes.size > 1) it.copy(digestTimes = it.digestTimes - time) else it } }
                }) { pick(time) { new -> saveEditor { it.copy(digestTimes = (it.digestTimes - time + new).distinct().sorted()) } } }
            }
        }
        item(key = "digest-note") { Note("実際の通知は数分前後することがあります。") }
        item(key = "quiet") { Heading("おやすみ時間") }
        item(key = "quiet-group") {
            Group {
                SwitchItem("おやすみ時間", "指定した時間帯は通知音を鳴らしません", config.sleepOn) { on -> saveEditor { it.copy(sleepOn = on) } }
                if (config.sleepOn) {
                    Item("開始時刻", DigestSchedule.format(config.sleepStart)) { pick(config.sleepStart) { t -> saveEditor { it.copy(sleepStart = t) } } }
                    Item("終了時刻", DigestSchedule.format(config.sleepEnd)) { pick(config.sleepEnd) { t -> saveEditor { it.copy(sleepEnd = t) } } }
                }
            }
        }
    }
}

private const val ADD = -1

/** 履歴に残さないアプリと相手。 */
@Composable
internal fun ExcludedPage(settings: Settings, update: UpdateSettings, onBack: () -> Unit) {
    val label = rememberAppLabels()
    val apps = settings.notifProtectedApps.sortedBy(label)
    val senders = settings.notifProtectedSenders.sorted()
    PageFrame(Page.Excluded.title, onBack) {
        item(key = "note") { Note(if (apps.isEmpty() && senders.isEmpty()) "除外しているアプリや送信者はありません。" else "通知は通常どおり届き、履歴には保存されません。") }
        if (apps.isNotEmpty()) item(key = "apps") { Heading("アプリ") }
        groupItems(apps, key = { "app:$it" }) { pkg ->
            Item(label(pkg), lead = { SettingsAppIcon(pkg, 40.dp) }, trail = { TextButton("解除") { update { it.copy(notifProtectedApps = it.notifProtectedApps - pkg) } } })
        }
        if (senders.isNotEmpty()) item(key = "senders") { Heading("送信者") }
        groupItems(senders, key = { "sender:$it" }) { key ->
            val pkg = key.substringBefore('\n')
            Item(key.substringAfter('\n'), label(pkg), lead = { SettingsAppIcon(pkg, 40.dp) }, trail = { TextButton("解除") { update { it.copy(notifProtectedSenders = it.notifProtectedSenders - key) } } })
        }
    }
}
