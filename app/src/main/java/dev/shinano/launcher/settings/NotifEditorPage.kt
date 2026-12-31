package dev.shinano.launcher.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings as SystemSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.DigestSchedule
import dev.shinano.launcher.domain.EditorConfig
import dev.shinano.launcher.domain.NotifMode
import dev.shinano.launcher.domain.Settings

/** 「通知の編集長」の入り口(SPEC-M18): モードの選択、各ページへの行、時刻、記録しないアプリ・送信者。 */
@Composable
internal fun NotifEditorPage(settings: Settings, update: ((Settings) -> Settings) -> Unit, open: (EditorPage) -> Unit) {
    val context = LocalContext.current
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    val label = rememberAppLabels()
    fun canNotify() = NotificationManagerCompat.from(context).areNotificationsEnabled()
    fun hasAccess() = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    var notifiable by remember { mutableStateOf(canNotify()) }
    var access by remember { mutableStateOf(hasAccess()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { notifiable = canNotify(); access = hasAccess() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifiable = canNotify() }

    fun choose(mode: NotifMode) {
        update { it.copy(notifMode = mode) }
        if (mode == NotifMode.OFF) return
        if (!hasAccess()) startSafely(context, Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        else if (mode != NotifMode.WATCH && !canNotify() && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    PageScaffold("Notification Editor") {
        item { SectionTitle("Mode") }
        item { RadioRow("Off", "Do nothing", settings.notifMode == NotifMode.OFF) { choose(NotifMode.OFF) } }
        item { RadioRow("Watch only", "Record a decision for each notification. Nothing is changed", settings.notifMode == NotifMode.WATCH) { choose(NotifMode.WATCH) } }
        item { RadioRow("Rewrite", "Your persona retells the notifications you chose", settings.notifMode == NotifMode.REWRITE) { choose(NotifMode.REWRITE) } }
        item { RadioRow("Rewrite and bundle", "Also bundle or silence the ones you chose", settings.notifMode == NotifMode.FULL) { choose(NotifMode.FULL) } }
        if (settings.notifMode != NotifMode.OFF && !access) {
            item { NavRow("Allow notification access", "Needed for every mode", icon = false) { startSafely(context, Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
        }
        if (settings.notifMode > NotifMode.WATCH && !notifiable) {
            item {
                NavRow("Allow Shinano to notify", "Until then, the originals are left alone", icon = false) {
                    startSafely(context, Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName))
                }
            }
        }
        item { SectionTitle("Set up") }
        item { NavRow("Rules", if (config.rules.isEmpty()) "Choose the apps to rewrite" else "${config.rules.size} rules", icon = false) { open(EditorPage.Rules) } }
        item { NavRow("History", "Every decision, and what was removed", icon = false) { open(EditorPage.History) } }
        item { NavRow("Persona", config.persona.name, icon = false) { open(EditorPage.Persona) } }
        item { NavRow("Muse connection", if (config.pendingPolicy != null) "A new policy is waiting for approval" else "Let Muse improve the rules and words", icon = false) { open(EditorPage.Muse) } }
        item { SectionTitle("Quiet hours and digests") }
        item { TimesEditor(config) }
        if (settings.notifProtectedApps.isNotEmpty() || settings.notifProtectedSenders.isNotEmpty()) {
            item { SectionTitle("Never recorded (tap to allow again)") }
            settings.notifProtectedApps.sortedBy(label).forEach { pkg ->
                item(key = "app:$pkg") { NavRow(label(pkg), null, icon = false) { update { it.copy(notifProtectedApps = it.notifProtectedApps - pkg) } } }
            }
            settings.notifProtectedSenders.sorted().forEach { key ->
                item(key = "sender:$key") {
                    NavRow(key.substringAfter('\n'), label(key.substringBefore('\n')), icon = false) { update { it.copy(notifProtectedSenders = it.notifProtectedSenders - key) } }
                }
            }
        }
    }
}

@Composable
private fun TimesEditor(config: EditorConfig) {
    val digest = rememberTextFieldState(config.digestTimes.joinToString(", ", transform = DigestSchedule::format))
    val sleep = rememberTextFieldState("${DigestSchedule.format(config.sleepStart)}, ${DigestSchedule.format(config.sleepEnd)}")
    var message by remember { mutableStateOf<String?>(null) }
    fun save(transform: (EditorConfig) -> EditorConfig) = AppContainer.launchInApp { AppContainer.editorConfig.update(transform) }
    androidx.compose.foundation.layout.Column {
        SwitchRow("Quiet hours", "Persona notifications stay silent", config.sleepOn) { on -> save { it.copy(sleepOn = on) } }
        InputField("Quiet from, until (24-hour)", sleep)
        InputField("Digest times (24-hour)", digest)
        NavRow("Save times", message, icon = false) {
            val times = DigestSchedule.parse(digest.text.toString())
            val range = sleep.text.split(',', '、').map { DigestSchedule.parse(it.trim()) }
            if (times.isNullOrEmpty() || range.size != 2 || range.any { it?.size != 1 }) {
                message = "Use times like 20:00, 4:00"
            } else {
                save { it.copy(digestTimes = times, sleepStart = range[0]!!.single(), sleepEnd = range[1]!!.single()) }
                message = "Saved"
            }
        }
    }
}
