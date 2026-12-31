package dev.shinano.launcher.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings as SystemSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.DigestState
import dev.shinano.launcher.domain.EditorRule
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

/** 通知履歴(SPEC-M18 M20): 検索・区分の絞り込み・元アプリを開く。押して詳細、長押しでルールを作る(M21)。 */
@Composable
internal fun NotifHistoryPage(settings: Settings, update: UpdateSettings, initialQuery: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val editor = AppContainer.notifEditor
    val changes by editor.changes.collectAsStateWithLifecycle()
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    val label = rememberAppLabels()
    val changeMode = rememberModeChanger(update)
    val query = rememberTextFieldState(initialQuery)
    var filter by remember { mutableStateOf(HistoryFilter()) }
    var records by remember { mutableStateOf<List<NotifRecord>?>(null) }
    var selected by remember { mutableStateOf<NotifRecord?>(null) }
    var ruleFor by remember { mutableStateOf<NotifRecord?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    LaunchedEffect(changes) { records = editor.records() }

    val text = query.text.toString()
    val all = records.orEmpty()
    val days = remember(records, filter, text, label) {
        val zone = ZoneId.systemDefault()
        all.filter { filter.copy(query = text).accepts(it, label(it.packageName)) }.groupBy { Instant.ofEpochMilli(it.postedAt).atZone(zone).toLocalDate() }
    }

    Box(Modifier.fillMaxSize()) {
        EditorScaffold("履歴", onBack) {
            item(key = "search") { InputField(null, query, hint = "アプリ名や内容で探す") }
            item(key = "filter") {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip("すべて", filter.lane == null && !filter.wrongOnly) { filter = HistoryFilter() }
                    Lane.entries.forEach { lane -> Chip(lane.label, filter.lane == lane) { filter = HistoryFilter(lane = lane) } }
                    Chip("違うと印を付けた", filter.wrongOnly) { filter = HistoryFilter(wrongOnly = true) }
                }
            }
            when {
                records == null -> Unit
                all.isEmpty() -> item(key = "empty") { Hint("まだ記録がありません。モードを「見るだけ」以上にすると、次の通知から記録されます。") }
                days.isEmpty() -> item(key = "none") { Hint("当てはまる通知はありません") }
            }
            days.forEach { (day, list) ->
                item(key = "day:$day") { Heading(dayText(day)) }
                items(list, key = { it.id }) { r -> RecordRow(r, label(r.packageName), onClick = { selected = r }, onLongClick = { if (r.canHaveRule) ruleFor = r else selected = r }) }
            }
            if (all.isNotEmpty()) {
                item(key = "clear") { Box(Modifier.padding(top = 20.dp)) { ActionButton("すべての記録を消す", primary = false, danger = true) { confirmClear = true } } }
            }
        }

        selected?.let { r ->
            RecordSheet(
                r, label(r.packageName), config.rules.firstOrNull { rule -> r.reason == Reason.RULE && rule.packageName == r.packageName && rule.lane == r.lane && covers(rule, r) },
                onRule = { selected = null; ruleFor = r },
                onClose = { selected = null },
            )
        }
        ruleFor?.let { r -> RuleSheet(r, settings, changeMode, null) { ruleFor = null } }
        if (confirmClear) {
            EditorSheet("すべての記録を消しますか?", onClose = { confirmClear = false }) {
                Hint("${all.size} 件の記録と、まだ届けていないまとめ待ちの通知も消えます。元には戻せません。")
                ActionButton("やめる") { confirmClear = false }
                ActionButton("消す", primary = false, danger = true) {
                    confirmClear = false
                    scope.launch { editor.clear() }
                }
            }
        }
    }
}

private fun dayText(day: LocalDate): String {
    val today = LocalDate.now()
    return when (day) {
        today -> "今日"
        today.minusDays(1) -> "昨日"
        else -> "${day.monthValue}月${day.dayOfMonth}日"
    }
}

private fun covers(rule: EditorRule, r: NotifRecord): Boolean =
    (rule.channel == null || rule.channel == r.channel) && (rule.sender == null || rule.sender == r.sender) && (rule.signature == null || rule.signature == r.signature)

/** ハードルールに当たった通知は、ルールで変えられない。 */
internal val NotifRecord.canHaveRule: Boolean get() = reason.storeText || reason == Reason.CONVERSATION

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp)).background(if (selected) ACCENT else CARD)
            .clickable(role = Role.RadioButton, onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Txt(text, color = if (selected) BG else TEXT, size = 15.sp) }
}

@Composable
private fun RecordRow(r: NotifRecord, app: String, onClick: () -> Unit, onLongClick: () -> Unit) {
    val time = remember(r.postedAt) { DateTimeFormatter.ofPattern("H:mm").format(Instant.ofEpochMilli(r.postedAt).atZone(ZoneId.systemDefault())) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CARD).combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(14.dp),
    ) {
        SettingsAppIcon(r.packageName, 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(app, Modifier.weight(1f), size = 14.sp, color = SUB, maxLines = 1)
                Txt(time, color = SUB, size = 13.sp)
            }
            Txt(r.content(), size = 15.sp, maxLines = 2)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LaneBadge(r.lane)
                r.state()?.let { Txt(it, Modifier.weight(1f), color = SUB, size = 13.sp, maxLines = 1) }
            }
        }
    }
}

internal fun NotifRecord.content(): String = listOfNotNull(title, text).filter { it.isNotEmpty() }.joinToString("\n").ifEmpty { sender?.let { "$it からのメッセージ" } ?: "内容は記録していません" }

/** 区分の札に添える、今の状態。 */
private fun NotifRecord.state(): String? = listOfNotNull(
    "元の通知を残しました".takeIf { lane != Lane.PASS && !applied },
    "まとめ待ち".takeIf { digest == DigestState.WAITING },
    "お届け済み".takeIf { digest == DigestState.DELIVERED },
    "確認済み".takeIf { applied && lane == Lane.REPLACE && seen },
    "違うと印を付けた".takeIf { wrong },
).joinToString("、").ifEmpty { null }

/** 1 件の詳細と操作。 */
@Composable
private fun RecordSheet(r: NotifRecord, app: String, rule: EditorRule?, onRule: () -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val editor = AppContainer.notifEditor
    var confirmMute by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    confirmMute?.let { (name, run) ->
        EditorSheet("$name を記録しない", onClose = { confirmMute = null }) {
            Hint("今ある記録も消え、これからは判定も記録もせず、そのまま届けます。あとで「記録しない相手」から戻せます。")
            ActionButton("やめる") { confirmMute = null }
            ActionButton("記録しない", primary = false, danger = true) { onClose(); run() }
        }
        return
    }
    EditorSheet(app, onClose, icon = { SettingsAppIcon(r.packageName, 36.dp) }) {
        Panel {
            Txt(r.content())
            LaneBadge(r.lane)
            Txt("理由: ${r.reason.label}" + (rule?.let { "(${it.scopeText() ?: "アプリ全体"})" } ?: ""), color = SUB, size = 14.sp)
            r.state()?.let { Txt(it, color = SUB, size = 14.sp) }
            r.candidate?.let { Txt("「${it.label}」にもできそうです", color = it.color, size = 14.sp) }
        }
        if (r.canHaveRule) ActionButton("次からの扱いを決める", onClick = onRule) else Hint("大事な通知の可能性があるので、いつもそのまま届けます。設定では変えられません。")
        ActionButton("$app を開く", primary = false) { AppContainer.appRepository.launch(r.packageName); onClose() }
        ItemRow("この判定は違う", "印を付けると、Muse への集計に件数だけ入ります", trailing = { Switch(r.wrong) }) {
            scope.launch { editor.setWrong(r.id, !r.wrong) }
            onClose()
        }
        r.sender?.let { sender ->
            ItemRow("この相手を記録しない", sender, trailing = { Arrow() }) { confirmMute = sender to { AppContainer.launchInApp { editor.protectSender(r.packageName, sender) } } }
        }
        ItemRow("このアプリを記録しない", app, trailing = { Arrow() }) { confirmMute = app to { AppContainer.launchInApp { editor.protectApp(r.packageName) } } }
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
