package dev.shinano.launcher.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings as SystemSettings
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.rememberTextFieldState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.DigestState
import dev.shinano.launcher.domain.EditorRule
import dev.shinano.launcher.domain.HistoryFilter
import dev.shinano.launcher.domain.Lane
import dev.shinano.launcher.domain.NotifFormat
import dev.shinano.launcher.domain.NotifRecord
import dev.shinano.launcher.domain.Reason
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.util.UUID

/** 通知履歴(SPEC-M18 M20): 検索・区分の絞り込み・元アプリを開く。項目の長押しでルールを作る(M21)。 */
@Composable
internal fun NotifHistoryPage() {
    val scope = rememberCoroutineScope()
    val editor = AppContainer.notifEditor
    val changes by editor.changes.collectAsStateWithLifecycle()
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    val label = rememberAppLabels()
    val query = rememberTextFieldState()
    var filter by remember { mutableStateOf(HistoryFilter()) }
    var records by remember { mutableStateOf<List<NotifRecord>>(emptyList()) }
    var selected by remember { mutableStateOf<NotifRecord?>(null) }
    var ruleFor by remember { mutableStateOf<NotifRecord?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    LaunchedEffect(changes) { records = editor.records() }

    val text = query.text.toString()
    val shown = remember(records, filter, text, label) { records.filter { filter.copy(query = text).accepts(it, label(it.packageName)) } }
    val reasons = remember(config) { config.rules.associate { it.id to it } }

    Box(Modifier.fillMaxSize()) {
        PageScaffold("History") {
            item { InputField("Search", query) }
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("All", filter.lane == null && !filter.wrongOnly) { filter = HistoryFilter() }
                    Lane.entries.forEach { lane -> Chip(lane.label, filter.lane == lane) { filter = HistoryFilter(lane = lane) } }
                    Chip("Wrong", filter.wrongOnly) { filter = HistoryFilter(wrongOnly = true) }
                }
            }
            item { Note(if (records.isEmpty()) "Nothing yet. Choose a mode, then wait for notifications." else "${shown.size} of ${records.size}. Touch and hold an item to make a rule.") }
            items(shown, key = { it.id }) { r -> RecordRow(r, label(r.packageName), onClick = { selected = r }, onLongClick = { if (r.canHaveRule) ruleFor = r else selected = r }) }
            if (records.isNotEmpty()) item { NavRow("Delete all records", "Digests that are waiting are deleted too", icon = false) { confirmClear = true } }
        }

        selected?.let { r ->
            RecordSheet(
                r, label(r.packageName), reasons.values.firstOrNull { rule -> r.reason == Reason.RULE && rule.packageName == r.packageName && rule.lane == r.lane && covers(rule, r) },
                onRule = { selected = null; ruleFor = r },
                onClose = { selected = null },
            )
        }
        ruleFor?.let { r -> RuleSheet(r, label(r.packageName), null) { ruleFor = null } }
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

private fun covers(rule: EditorRule, r: NotifRecord): Boolean =
    (rule.channel == null || rule.channel == r.channel) && (rule.sender == null || rule.sender == r.sender) && (rule.signature == null || rule.signature == r.signature)

/** ハードルールに当たった通知は、ルールで変えられない。 */
internal val NotifRecord.canHaveRule: Boolean get() = reason.storeText || reason == Reason.CONVERSATION

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val noIndication = remember { MutableInteractionSource() }
    BasicText(
        text = text,
        style = TextStyle(color = if (selected) BG else TEXT, fontSize = 15.sp),
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) ACCENT else CARD)
            .clickable(interactionSource = noIndication, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecordRow(r: NotifRecord, app: String, onClick: () -> Unit, onLongClick: () -> Unit) {
    val noIndication = remember { MutableInteractionSource() }
    val time = remember(r.postedAt) { NotifFormat.postedAt(r.postedAt, System.currentTimeMillis(), ZoneId.systemDefault()) }
    Column(
        Modifier
            .fillMaxWidth()
            .combinedClickable(interactionSource = noIndication, indication = null, onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 24.dp, vertical = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText(text = app, style = TextStyle(color = TEXT, fontSize = 17.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            BasicText(text = time, style = TextStyle(color = SUB, fontSize = 13.sp))
        }
        BasicText(text = r.content(), style = TextStyle(color = SUB, fontSize = 14.sp, lineHeight = 19.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        BasicText(text = r.verdict(), style = TextStyle(color = ACCENT, fontSize = 13.sp))
    }
}

private fun NotifRecord.content(): String = listOfNotNull(title, text).joinToString(" — ").ifEmpty { sender ?: "(content not recorded)" }

private fun NotifRecord.verdict(): String = buildString {
    append(lane.label).append(" · ").append(reason.label)
    candidate?.let { append(" · could be: ").append(it.label) }
    if (lane != Lane.PASS && !applied) append(" · original kept")
    when (digest) {
        DigestState.WAITING -> append(" · waiting for digest")
        DigestState.DELIVERED -> append(" · delivered")
        DigestState.NONE -> Unit
    }
    if (applied && lane == Lane.REPLACE && seen) append(" · seen")
    if (wrong) append(" · marked wrong")
}

/** 1 件の詳細と操作。 */
@Composable
private fun RecordSheet(r: NotifRecord, app: String, rule: EditorRule?, onRule: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val editor = AppContainer.notifEditor
    EditorSheet(app, onClose) {
        BasicText(text = r.content(), style = TextStyle(color = TEXT, fontSize = 15.sp, lineHeight = 21.sp))
        BasicText(text = r.verdict(), style = TextStyle(color = ACCENT, fontSize = 13.sp))
        if (rule != null) BasicText(text = "Rule: ${rule.lane.choice.first} · ${rule.scopeText()}", style = TextStyle(color = ACCENT, fontSize = 13.sp), modifier = Modifier.padding(bottom = 8.dp))
        SheetCard("Open the app", r.packageName, null) { AppContainer.appRepository.launch(r.packageName); onClose() }
        if (r.canHaveRule) SheetCard("Make a rule", "Decide what happens next time", null, onRule)
        SheetCard("Wrong decision", "Mark it for review", r.wrong) {
            scope.launch { editor.setWrong(r.id, !r.wrong) }
            onClose()
        }
        SheetCard("Original notification settings", "Silence its sound here, so only your persona rings", null) { openChannelSettings(context, r.packageName, r.channel) }
        SheetCard("Never record this app", "Also deletes its records", null) {
            onClose()
            AppContainer.launchInApp { editor.protectApp(r.packageName) }
        }
        r.sender?.let { sender ->
            SheetCard("Never record this sender", sender, null) {
                onClose()
                AppContainer.launchInApp { editor.protectSender(r.packageName, sender) }
            }
        }
    }
}

/** ルールを作る(M21): 区分を選び、次に範囲を選ぶ。[initial] があれば範囲の選択から。 */
@Composable
internal fun RuleSheet(r: NotifRecord, app: String, initial: Lane?, onClose: () -> Unit) {
    var lane by remember { mutableStateOf(initial) }
    val chosen = lane
    EditorSheet(if (chosen == null) app else "${chosen.choice.first}: which ones?", onClose) {
        if (chosen == null) {
            Lane.entries.forEach { l -> SheetCard(l.choice.first, l.choice.second, null) { lane = l } }
        } else {
            fun save(rule: EditorRule) {
                onClose()
                AppContainer.launchInApp { AppContainer.editorConfig.update { it.withRule(rule) } }
            }
            val base = EditorRule(id = remember { UUID.randomUUID().toString() }, packageName = r.packageName, lane = chosen)
            r.signature?.let { s -> SheetCard("This pattern", s.replace('\n', ' '), null) { save(base.copy(signature = s)) } }
            r.sender?.let { s -> SheetCard("This sender", s, null) { save(base.copy(sender = s)) } }
            r.channel?.let { c -> SheetCard("This channel", c, null) { save(base.copy(channel = c)) } }
            SheetCard("Whole app", app, null) { save(base) }
        }
    }
}

/** 元の通知の、システムの設定画面(セットアップガイド)。[channel] が分からなければアプリの画面。 */
internal fun openChannelSettings(context: Context, packageName: String, channel: String?) {
    val app = Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, packageName)
    val intent = if (channel == null) app else {
        Intent(SystemSettings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(SystemSettings.EXTRA_APP_PACKAGE, packageName).putExtra(SystemSettings.EXTRA_CHANNEL_ID, channel)
    }
    startSafely(context, intent)
}
