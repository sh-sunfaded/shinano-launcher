package dev.shinano.launcher.settings

import android.content.Intent
import android.provider.Settings as SystemSettings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.NotifFormat
import dev.shinano.launcher.domain.NotifMode
import dev.shinano.launcher.domain.NotifRecord
import dev.shinano.launcher.domain.Settings
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * 「通知の編集長」のページ(SPEC-M18 M18): モードの選択、判定の一覧(理由つき)、「この判定は違う」の印、
 * 記録しないアプリ・送信者の指定と解除、全削除。
 */
@Composable
internal fun NotifEditorPage(settings: Settings, update: ((Settings) -> Settings) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val editor = AppContainer.notifEditor
    val changes by editor.changes.collectAsStateWithLifecycle()
    val apps by AppContainer.appRepository.apps.collectAsStateWithLifecycle()
    val labels = remember(apps) { apps.associate { it.packageName to it.label } }
    var records by remember { mutableStateOf<List<NotifRecord>>(emptyList()) }
    var selected by remember { mutableStateOf<NotifRecord?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    LaunchedEffect(changes) { records = editor.records() }

    fun label(packageName: String) = labels[packageName] ?: packageName

    Box(Modifier.fillMaxSize()) {
        PageScaffold("Notification Editor") {
            item { SectionTitle("Mode") }
            item { RadioRow("Off", "Do nothing", settings.notifMode == NotifMode.OFF) { update { it.copy(notifMode = NotifMode.OFF) } } }
            item {
                RadioRow("Watch only", "Record a decision for each notification. Nothing is changed", settings.notifMode == NotifMode.WATCH) {
                    update { it.copy(notifMode = NotifMode.WATCH) }
                    if (context.packageName !in NotificationManagerCompat.getEnabledListenerPackages(context)) {
                        runCatching {
                            context.startActivity(Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }
                }
            }
            if (settings.notifProtectedApps.isNotEmpty() || settings.notifProtectedSenders.isNotEmpty()) {
                item { SectionTitle("Never recorded (tap to allow again)") }
                settings.notifProtectedApps.sortedBy { label(it) }.forEach { pkg ->
                    item(key = "app:$pkg") { NavRow(label(pkg), null, icon = false) { update { it.copy(notifProtectedApps = it.notifProtectedApps - pkg) } } }
                }
                settings.notifProtectedSenders.sorted().forEach { key ->
                    item(key = "sender:$key") {
                        val pkg = key.substringBefore('\n')
                        NavRow(key.substringAfter('\n'), label(pkg), icon = false) { update { it.copy(notifProtectedSenders = it.notifProtectedSenders - key) } }
                    }
                }
            }
            item { SectionTitle("Decisions, last 14 days (${records.size})") }
            if (records.isEmpty()) {
                item { Note("No decisions yet. Choose Watch only, then wait for notifications.") }
            } else {
                item { NavRow("Delete all records", null, icon = false) { confirmClear = true } }
                records.forEach { r -> item(key = r.id) { RecordRow(r, label(r.packageName)) { selected = r } } }
            }
        }

        selected?.let { r ->
            EditorSheet(label(r.packageName), onClose = { selected = null }) {
                SheetCard("Wrong decision", "Mark it for review", r.wrong) {
                    scope.launch { editor.setWrong(r.id, !r.wrong) }
                    selected = r.copy(wrong = !r.wrong)
                }
                SheetCard("Never record this app", "Also deletes its records", null) {
                    selected = null
                    scope.launch { editor.protectApp(r.packageName) }
                }
                r.sender?.let { sender ->
                    SheetCard("Never record this sender", sender, null) {
                        selected = null
                        scope.launch { editor.protectSender(r.packageName, sender) }
                    }
                }
            }
        }
        if (confirmClear) {
            EditorSheet("Delete all records?", onClose = { confirmClear = false }) {
                SheetCard("Delete", "This cannot be undone", null) {
                    confirmClear = false
                    scope.launch { editor.clear() }
                }
                SheetCard("Cancel", "Keep the records", null) { confirmClear = false }
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    BasicText(text = text, style = TextStyle(color = SUB, fontSize = 16.sp), modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
}

@Composable
private fun RecordRow(r: NotifRecord, app: String, onClick: () -> Unit) {
    val noIndication = remember { MutableInteractionSource() }
    val time = remember(r.postedAt) { NotifFormat.postedAt(r.postedAt, System.currentTimeMillis(), ZoneId.systemDefault()) }
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource = noIndication, indication = null, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText(text = app, style = TextStyle(color = TEXT, fontSize = 17.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            BasicText(text = time, style = TextStyle(color = SUB, fontSize = 13.sp))
        }
        val content = listOfNotNull(r.title, r.text).joinToString(" — ").ifEmpty { r.sender ?: "(content not recorded)" }
        BasicText(text = content, style = TextStyle(color = SUB, fontSize = 14.sp, lineHeight = 19.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        val verdict = buildString {
            append("Pass · ").append(r.reason.label)
            r.candidate?.let { append(" · could be: ").append(it.label) }
            if (r.wrong) append(" · marked wrong")
        }
        BasicText(text = verdict, style = TextStyle(color = ACCENT, fontSize = 13.sp))
    }
}

@Composable
private fun EditorSheet(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).pointerInput(Unit) { detectTapGestures { onClose() } })
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .background(BG)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(start = 32.dp, end = 32.dp, top = 28.dp, bottom = navInset + 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            BasicText(text = title, style = TextStyle(color = TEXT, fontSize = 24.sp, fontWeight = FontWeight.Medium), modifier = Modifier.padding(bottom = 12.dp))
            content()
        }
    }
}
