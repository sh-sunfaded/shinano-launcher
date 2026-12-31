package dev.shinano.launcher.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.DigestState
import dev.shinano.launcher.domain.HistoryFilter
import dev.shinano.launcher.domain.Lane
import dev.shinano.launcher.domain.NotifRecord
import dev.shinano.launcher.domain.Reason
import dev.shinano.launcher.domain.Settings
import dev.shinano.launcher.ui.SettingsAppIcon
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 履歴(SPEC-M18 M20): 検索と絞り込み。押して詳細、長押しで扱いを決める(M21)。 */
@Composable
internal fun HistoryPage(settings: Settings, update: UpdateSettings, initialQuery: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val editor = AppContainer.notifEditor
    val changes by editor.changes.collectAsStateWithLifecycle()
    val label = rememberAppLabels()
    val changeMode = rememberModeChanger(update)
    val query = rememberTextFieldState(initialQuery)
    var filter by remember { mutableStateOf(HistoryFilter()) }
    var records by remember { mutableStateOf<List<NotifRecord>?>(null) }
    var selected by remember { mutableStateOf<NotifRecord?>(null) }
    var deciding by remember { mutableStateOf<NotifRecord?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    LaunchedEffect(changes) { records = editor.records() }

    val text = query.text.toString()
    val all = records.orEmpty()
    val days = remember(records, filter, text, label) {
        val zone = ZoneId.systemDefault()
        all.filter { filter.copy(query = text).accepts(it, label(it.packageName)) }.groupBy { Instant.ofEpochMilli(it.postedAt).atZone(zone).toLocalDate() }
    }

    Box(Modifier.fillMaxSize()) {
        PageFrame(Page.History.title, onBack) {
            item(key = "search") { Group { InputItem(null, query, hint = "通知を検索") } }
            item(key = "filter") {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("すべて", filter.lane == null && !filter.wrongOnly) { filter = HistoryFilter() }
                    Lane.entries.forEach { lane -> Chip(lane.label, filter.lane == lane) { filter = HistoryFilter(lane = lane) } }
                    Chip(WRONG, filter.wrongOnly) { filter = HistoryFilter(wrongOnly = true) }
                }
            }
            when {
                records == null -> Unit
                all.isEmpty() -> item(key = "empty") { Note("通知履歴はありません。「使用する機能」で「履歴のみ」などを選ぶと、以降の通知が保存されます。") }
                days.isEmpty() -> item(key = "none") { Note("該当する通知はありません。") }
            }
            days.forEach { (day, list) ->
                item(key = "day:$day") { Heading(dayText(day)) }
                groupItems(list, key = { it.id }) { r ->
                    Item(
                        r.title?.takeIf { it.isNotEmpty() } ?: r.content(),
                        listOfNotNull(r.text?.takeIf { it.isNotEmpty() && !r.title.isNullOrEmpty() }, "${label(r.packageName)} · ${timeText(r.postedAt)} · ${r.state()}").joinToString("\n"),
                        lead = { SettingsAppIcon(r.packageName, 40.dp) },
                        valueLines = 4,
                        onLongClick = { if (r.canHaveRule) deciding = r else selected = r },
                    ) { selected = r }
                }
            }
            if (all.isNotEmpty()) item(key = "clear") { Box(Modifier.padding(top = 28.dp)) { Button("履歴をすべて削除", primary = false, danger = true) { confirmClear = true } } }
        }

        selected?.let { r -> RecordSheet(r, label(r.packageName), onDecide = { selected = null; deciding = r }) { selected = null } }
        deciding?.let { r -> TreatmentSheet(r, settings, changeMode, null) { deciding = null } }
        if (confirmClear) {
            ConfirmSheet("履歴をすべて削除しますか?", "${all.size} 件の履歴を削除します。未配信の通知も削除されます。この操作は取り消せません。", "削除", onClose = { confirmClear = false }) {
                scope.launch { editor.clear() }
            }
        }
    }
}

private const val WRONG = "通知方法の誤り"

private fun dayText(day: LocalDate): String {
    val today = LocalDate.now()
    return when (day) {
        today -> "今日"
        today.minusDays(1) -> "昨日"
        else -> "${day.monthValue}月${day.dayOfMonth}日"
    }
}

internal fun timeText(at: Long): String = DateTimeFormatter.ofPattern("H:mm").format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))

/** 必ずそのまま届ける通知は、扱いを変えられない。 */
internal val NotifRecord.canHaveRule: Boolean get() = reason.storeText || reason == Reason.CONVERSATION

private fun NotifRecord.content(): String = listOfNotNull(title, text).filter { it.isNotEmpty() }.joinToString("\n").ifEmpty { sender?.let { "$it からのメッセージ" } ?: "内容は保存されていません" }

/** 扱いと、今どうなっているか。 */
private fun NotifRecord.state(): String = lane.label + when {
    lane != Lane.PASS && !applied -> "(元の通知を表示)"
    digest == DigestState.WAITING -> "(未配信)"
    digest == DigestState.DELIVERED -> "(配信済み)"
    else -> ""
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).clip(CircleShape).background(if (selected) colors.accent else colors.card).selectable(selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Txt(text, color = if (selected) colors.onAccent else colors.text) }
}

/** 1 件の詳細と操作。 */
@Composable
private fun RecordSheet(r: NotifRecord, app: String, onDecide: () -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val editor = AppContainer.notifEditor
    var exclude by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    exclude?.let { (name, run) ->
        ConfirmSheet("$name を履歴から除外しますか?", "保存済みの履歴も削除されます。以降の通知は通常どおり届きます。「${Page.Excluded.title}」で解除できます。", "除外", onClose = { exclude = null }) { onClose(); run() }
        return
    }
    Sheet(app, onClose) {
        Group {
            Item(r.content(), timeText(r.postedAt), lead = { SettingsAppIcon(r.packageName, 40.dp) })
            Item(r.state(), "理由: ${r.reason.label}" + (r.candidate?.let { "\nおすすめ: ${it.label}" } ?: ""))
        }
        if (r.canHaveRule) {
            Box(Modifier.padding(vertical = 8.dp)) { Button("今後の通知方法を変更", onClick = onDecide) }
        } else {
            Note("重要な通知の可能性があるため、通知方法は変更できません。")
        }
        Group {
            Item("$app を開く") { AppContainer.appRepository.launch(r.packageName); onClose() }
            SwitchItem(WRONG, "印を付けて、後で確認できるようにします", r.wrong) { on ->
                scope.launch { editor.setWrong(r.id, on) }
                onClose()
            }
            r.sender?.let { sender -> Item("この送信者を履歴から除外", sender) { exclude = sender to { AppContainer.launchInApp { editor.protectSender(r.packageName, sender) } } } }
            Item("このアプリを履歴から除外") { exclude = app to { AppContainer.launchInApp { editor.protectApp(r.packageName) } } }
        }
    }
}
