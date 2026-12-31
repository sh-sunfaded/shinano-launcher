package dev.shinano.launcher.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.EditorConfig
import dev.shinano.launcher.domain.EditorRule
import dev.shinano.launcher.domain.EditorRules
import dev.shinano.launcher.domain.Lane
import dev.shinano.launcher.domain.NotifFacts
import dev.shinano.launcher.domain.NotifMode
import dev.shinano.launcher.domain.NotifRecord
import dev.shinano.launcher.domain.PersonaText
import dev.shinano.launcher.domain.Rendered
import dev.shinano.launcher.domain.Settings
import dev.shinano.launcher.ui.SettingsAppIcon
import java.util.UUID

internal fun saveEditor(transform: (EditorConfig) -> EditorConfig) = AppContainer.launchInApp { AppContainer.editorConfig.update(transform) }

/** 扱いを決めるアプリを選ぶ(SPEC-M18 M19): 検索、最近通知が届いたアプリ、すべてのアプリ。 */
@Composable
internal fun NotifAppsPage(settings: Settings, update: UpdateSettings, open: (EditorPage, String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val editor = AppContainer.notifEditor
    val changes by editor.changes.collectAsStateWithLifecycle()
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    val apps by AppContainer.appRepository.apps.collectAsStateWithLifecycle()
    val changeMode = rememberModeChanger(update)
    val query = rememberTextFieldState()
    var records by remember { mutableStateOf<List<NotifRecord>>(emptyList()) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(changes) { records = editor.records() }

    val text = query.text.toString().trim()
    val all = remember(apps) { apps.filter { it.packageName != context.packageName && !EditorRules.isProtectedPackage(it.packageName) }.sortedBy { it.label.lowercase() } }
    val counts = remember(records) { records.groupingBy { it.packageName }.eachCount() }
    val shown = all.filter { app -> text.isEmpty() || app.label.contains(text, ignoreCase = true) || app.searchWords.any { it.startsWith(text, ignoreCase = true) } }
    val recent = if (text.isEmpty()) all.filter { it.packageName in counts }.sortedByDescending { counts[it.packageName] } else emptyList()

    @Composable
    fun Row(app: AppEntry, note: String?) = ItemRow(
        app.label, note, leading = { SettingsAppIcon(app.packageName, 40.dp) },
        trailing = { config.appRule(app.packageName)?.let { LaneBadge(it.lane) } },
    ) { selected = app.packageName }

    Box(Modifier.fillMaxSize()) {
        EditorScaffold("アプリを追加", onBack) {
            item(key = "search") { InputField(null, query, hint = "アプリを探す") }
            if (recent.isNotEmpty()) {
                item(key = "recent") { Heading("最近、通知が届いたアプリ") }
                items(recent, key = { "r:${it.packageName}" }) { Row(it, "${counts[it.packageName]} 件") }
            }
            item(key = "all") { Heading(if (text.isEmpty()) "すべてのアプリ" else "見つかったアプリ", "銀行や認証のアプリは出ません。いつもそのまま届きます") }
            if (shown.isEmpty()) item(key = "none") { Hint("見つかりませんでした") }
            items(shown, key = { "a:${it.packageName}" }) { Row(it, null) }
        }
        selected?.let { pkg ->
            AppSheet(pkg, settings, changeMode, onHistory = { open(EditorPage.History, all.firstOrNull { it.packageName == pkg }?.label ?: pkg) }) { selected = null }
        }
    }
}

/** 区分の選択肢。今のモードで足りないときは、選ぶとモードも変わることを添える。 */
@Composable
private fun LaneOptions(mode: NotifMode, selected: Lane?, onSelect: (Lane) -> Unit) {
    Lane.entries.forEach { lane ->
        val needed = mode.raisedFor(lane)
        val note = if (needed == mode) "" else "\n選ぶと、モードが「${needed.title}」に変わります"
        Option(lane.choice.first, lane.choice.second + note, lane == selected, if (lane == Lane.PASS) TEXT else lane.color) { onSelect(lane) }
    }
}

/** 1 つのアプリの扱いを決める: アプリ全体の区分、言い換えの見本、細かい設定。 */
@Composable
internal fun AppSheet(packageName: String, settings: Settings, changeMode: (NotifMode) -> Unit, onHistory: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val editor = AppContainer.notifEditor
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    val changes by editor.changes.collectAsStateWithLifecycle()
    val label = rememberAppLabels()(packageName)
    var records by remember { mutableStateOf<List<NotifRecord>>(emptyList()) }
    var detail by remember { mutableStateOf<EditorRule?>(null) }
    LaunchedEffect(changes) { records = editor.records().filter { it.packageName == packageName } }
    val whole = config.appRule(packageName)
    val mode = settings.notifMode

    val rule = detail
    if (rule != null) {
        EditorSheet(label, onClose = { detail = null }, icon = { SettingsAppIcon(packageName, 36.dp) }) {
            Hint(rule.scopeText().orEmpty())
            LaneOptions(mode, rule.lane) { lane ->
                saveEditor { it.withRule(rule.copy(lane = lane)) }
                mode.raisedFor(lane).let { if (it != mode) changeMode(it) }
                detail = null
            }
            ActionButton("この設定を消す", primary = false, danger = true) {
                saveEditor { c -> c.copy(rules = c.rules.filterNot { it.id == rule.id }) }
                detail = null
            }
        }
        return
    }

    EditorSheet(label, onClose, icon = { SettingsAppIcon(packageName, 36.dp) }) {
        Hint("このアプリの通知を、どうしますか?")
        LaneOptions(mode, whole?.lane) { lane ->
            saveEditor { it.withRule(EditorRule(whole?.id ?: UUID.randomUUID().toString(), packageName, lane)) }
            mode.raisedFor(lane).let { if (it != mode) changeMode(it) }
            onClose()
        }

        Heading("言い換えると、こう届きます")
        val sample = records.firstOrNull { it.title != null || it.text != null }
        NotificationPreview(preview(config, packageName, label, sample), config.persona, label)

        val details = config.rules.filter { it.packageName == packageName && it.scopeText() != null }
        if (details.isNotEmpty()) {
            Heading("細かい設定", "アプリ全体の設定より優先します")
            details.forEach { r -> ItemRow(r.scopeText().orEmpty(), trailing = { LaneBadge(r.lane) }) { detail = r } }
        }

        Heading("このアプリの操作")
        ItemRow("履歴を見る", if (records.isEmpty()) "まだ記録がありません" else "${records.size} 件。1 件ずつ細かく決めることもできます", trailing = { Arrow() }) { onClose(); onHistory() }
        ItemRow("元の通知の音を消す", "二重に鳴るときに、開いた画面で無音にします", trailing = { Arrow() }) { openChannelSettings(context, packageName, null) }
        if (whole != null) {
            ActionButton("このアプリの設定を消す", primary = false, danger = true) {
                saveEditor { c -> c.copy(rules = c.rules.filterNot { it.id == whole.id }) }
                onClose()
            }
        }
    }
}

/** 最近の通知(なければ例文)を、今の設定で言い換えた見本。 */
private fun preview(config: EditorConfig, packageName: String, label: String, sample: NotifRecord?): Rendered {
    val title = if (sample == null) "お知らせ" else sample.title
    val text = if (sample == null) "新しいお知らせが届きました" else sample.text
    val variants = config.variantsFor(EditorRule("preview", packageName, Lane.REPLACE), NotifFacts(packageName, title, text), sample?.channel)
    return PersonaText.render(title, text, label, config.persona, variants, (title to text).hashCode())
}

/** 1 件の通知からルールを作る(M21): 区分を選び、次に範囲を選ぶ。[initial] があれば範囲の選択から。 */
@Composable
internal fun RuleSheet(r: NotifRecord, settings: Settings, changeMode: (NotifMode) -> Unit, initial: Lane?, onClose: () -> Unit) {
    val app = rememberAppLabels()(r.packageName)
    val id = remember { UUID.randomUUID().toString() }
    var lane by remember { mutableStateOf(initial) }
    val mode = settings.notifMode
    val chosen = lane
    EditorSheet(app, onClose, icon = { SettingsAppIcon(r.packageName, 36.dp) }) {
        Txt(r.content(), maxLines = 3)
        if (chosen == null) {
            Hint("次から、こういう通知をどうしますか?")
            LaneOptions(mode, null) { lane = it }
            return@EditorSheet
        }
        fun save(rule: EditorRule) {
            saveEditor { it.withRule(rule) }
            mode.raisedFor(chosen).let { if (it != mode) changeMode(it) }
            onClose()
        }
        val base = EditorRule(id, r.packageName, chosen)
        Hint("「${chosen.choice.first}」を、どこまで使いますか?")
        r.signature?.let { s -> Option("この形の通知だけ", s.replace('\n', ' ') + if ('#' in s) "\n(# はどんな数字でも)" else "") { save(base.copy(signature = s)) } }
        r.sender?.let { s -> Option("この相手だけ", s) { save(base.copy(sender = s)) } }
        r.channel?.let { c -> Option("この種類の通知だけ", "アプリが付けた種類の名前: $c") { save(base.copy(channel = c)) } }
        Option("$app のすべての通知", "アプリ全体の設定になります") { save(base) }
        ActionButton("扱いを選び直す", primary = false) { lane = null }
    }
}
