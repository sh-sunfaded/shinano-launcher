package dev.shinano.launcher.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.EditorConfig
import dev.shinano.launcher.domain.NotifFormat
import dev.shinano.launcher.domain.PolicyChange
import dev.shinano.launcher.domain.PolicyContent
import kotlinx.coroutines.launch
import java.time.ZoneId

/** Muse との接続(SPEC-M18 M22): 接続先とキー、手動の更新、送る内容の確認、方針の差分の承認と、直前の版へ戻す。 */
@Composable
internal fun MusePage() {
    val scope = rememberCoroutineScope()
    val sync = AppContainer.museSync
    val status by sync.status.collectAsStateWithLifecycle()
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    val label = rememberAppLabels()
    val url = rememberTextFieldState()
    // キーは、画面の保存状態(端末に書かれることがある)に入れない。
    val key = remember { TextFieldState() }
    var message by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<String?>(null) }
    var confirmRollback by remember { mutableStateOf(false) }
    LaunchedEffect(status.url) { if (status.url != null) key.clearText() }
    fun update(transform: (EditorConfig) -> EditorConfig) = AppContainer.launchInApp { AppContainer.editorConfig.update(transform) }

    Box(Modifier.fillMaxSize()) {
        PageScaffold("Muse connection") {
            val connected = status.url
            if (connected == null) {
                item { Note("Off. Nothing is sent until you enter your own server and its launcher key. Notification titles, texts and senders are never sent.") }
                item { InputField("Server URL (https://…)", url) }
                item { InputField("Launcher key", key, secure = true) }
                item {
                    NavRow("Connect", message, icon = false) {
                        scope.launch {
                            if (sync.connect(url.text.toString(), key.text.toString().trim())) {
                                message = null
                                AppContainer.launchInApp { sync.sync() }
                            } else {
                                message = "Check the URL (https only) and the key"
                            }
                        }
                    }
                }
            } else {
                item { Note(connected) }
                val last = if (status.lastAt > 0) NotifFormat.postedAt(status.lastAt, System.currentTimeMillis(), ZoneId.systemDefault()) + " · " else ""
                item { NavRow(if (status.busy) "Checking…" else "Check now", last + (status.message ?: "Not checked yet"), icon = false) { if (!status.busy) AppContainer.launchInApp { sync.sync() } } }
                item { NavRow("Disconnect", "Deletes the URL and the key. Approved rules stay", icon = false) { AppContainer.launchInApp { sync.disconnect() } } }
            }
            item { NavRow("See what is sent", "Counts per app only", icon = false) { scope.launch { preview = AppContainer.notifEditor.report().toJson(pretty = true) } } }

            config.pendingPolicy?.let { p ->
                val changes = PolicyChange.between(config.policy?.content ?: PolicyContent(), p.content, label)
                item { SectionTitle("Waiting for approval: version ${p.version}") }
                if (p.note.isNotBlank()) item { Note(p.note) }
                if (changes.isEmpty()) item { Note("No changes to rules or words") }
                items(changes) { c -> Note("${c.kind.mark} ${c.title}\n${c.detail}") }
                item { NavRow("Approve version ${p.version}", "Used from the next notification", icon = false) { update { c -> if (c.pendingPolicy == p) c.approve() else c } } }
                item { NavRow("Decline", "It won't be offered again", icon = false) { update { c -> if (c.pendingPolicy == p) c.decline() else c } } }
            }
            item { SectionTitle("In use") }
            val policy = config.policy
            if (policy == null) {
                item { Note("No policy from Muse. Only your own rules are used") }
            } else {
                item { Note("Version ${policy.version}: ${policy.content.rules.size} rules, ${policy.content.templates.size} templates\n${policy.note}") }
                item { NavRow("Go back", config.previousPolicy?.let { "To version ${it.version}" } ?: "Stop using it", icon = false) { confirmRollback = true } }
            }
        }
        preview?.let { text -> EditorSheet("What is sent", onClose = { preview = null }) { Note(text) } }
        if (confirmRollback) {
            EditorSheet("Go back?", onClose = { confirmRollback = false }) {
                SheetCard("Go back", config.previousPolicy?.let { "Use version ${it.version} again" } ?: "Use only your own rules", null) {
                    confirmRollback = false
                    update { it.rollback() }
                }
                SheetCard("Cancel", "Keep the current version", null) { confirmRollback = false }
            }
        }
    }
}
