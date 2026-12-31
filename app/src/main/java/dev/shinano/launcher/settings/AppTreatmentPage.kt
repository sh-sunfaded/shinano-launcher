package dev.shinano.launcher.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings as SystemSettings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.EditorConfig
import dev.shinano.launcher.domain.EditorRule
import dev.shinano.launcher.domain.EditorRules
import dev.shinano.launcher.domain.Lane
import dev.shinano.launcher.domain.NotifFacts
import dev.shinano.launcher.domain.NotifMode
import dev.shinano.launcher.domain.NotifRecord
import dev.shinano.launcher.domain.PersonaSettings
import dev.shinano.launcher.domain.PersonaText
import dev.shinano.launcher.domain.Rendered
import dev.shinano.launcher.domain.Settings
import dev.shinano.launcher.ui.SettingsAppIcon
import java.util.UUID

/*
 * アプリと通知の「扱い」(そのまま・言い換え・まとめ・履歴のみ)を決める画面。
 * 画面では、保存している EditorRule も「扱い」と呼ぶ(docs/words.md)。
 */

internal fun saveEditor(transform: (EditorConfig) -> EditorConfig) = AppContainer.launchInApp { AppContainer.editorConfig.update(transform) }

private val Lane.note: String
    get() = when (this) {
        Lane.PASS -> "アプリの通知をそのまま表示します"
        Lane.REPLACE -> "キャラクターのメッセージで表示します"
        Lane.DIGEST -> "指定した時刻にまとめて表示します"
        Lane.DROP_LOG -> "通知を表示せず、履歴にのみ保存します"
    }

/** 扱いの効く範囲。アプリ全体なら null。 */
internal fun EditorRule.scopeText(): String? = listOfNotNull(
    channel?.let { "通知カテゴリ: $it" },
    sender?.let { "送信者: $it" },
    signature?.let { "似た通知: ${it.replace('\n', ' ')}" },
).joinToString("、").ifEmpty { null }

internal fun EditorConfig.appRule(packageName: String): EditorRule? = rules.firstOrNull { it.packageName == packageName && it.scopeText() == null }

/** 扱いを決めるアプリを選ぶ: 検索、最近通知が届いたアプリ、すべてのアプリ。 */
@Composable
internal fun EditorAddPage(settings: Settings, update: UpdateSettings, openHistory: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val editor = AppContainer.notifEditor
    val changes by editor.changes.collectAsStateWithLifecycle()
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    val apps by AppContainer.appRepository.apps.collectAsStateWithLifecycle()
    val changeMode = rememberModeChanger(update)
    val query = rememberTextFieldState()
    val listState = rememberLazyListState()
    var records by remember { mutableStateOf<List<NotifRecord>>(emptyList()) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(changes) { records = editor.records() }

    selected?.let { pkg ->
        val name = apps.firstOrNull { it.packageName == pkg }?.label ?: pkg
        AppTreatmentPage(pkg, settings, changeMode, onHistory = { openHistory(name) }) { selected = null }
        return
    }

    val text = query.text.toString().trim()
    val all = remember(apps) { apps.filter { it.packageName != context.packageName && !EditorRules.isProtectedPackage(it.packageName) }.sortedBy { it.label.lowercase() } }
    val counts = remember(records) { records.groupingBy { it.packageName }.eachCount() }
    val recent = if (text.isEmpty()) all.filter { it.packageName in counts }.sortedByDescending { counts[it.packageName] } else emptyList()
    val rest = if (text.isEmpty()) all - recent.toSet() else all.filter { app -> app.label.contains(text, ignoreCase = true) || app.searchWords.any { it.startsWith(text, ignoreCase = true) } }

    PageFrame(Page.EditorAdd.title, onBack, listState) {
        item(key = "search") { Group { InputItem(null, query, hint = "アプリを検索") } }
        listOf("最近通知が届いたアプリ" to recent, (if (text.isEmpty()) "その他のアプリ" else "検索結果") to rest).forEach { (title, list) ->
            if (list.isNotEmpty()) item(key = title) { Heading(title) }
            groupItems(list, key = { "a:${it.packageName}" }) { app ->
                Item(app.label, config.appRule(app.packageName)?.lane?.label, lead = { SettingsAppIcon(app.packageName, 40.dp) }) { selected = app.packageName }
            }
        }
        if (text.isNotEmpty() && rest.isEmpty()) item(key = "none") { Note("該当するアプリはありません。") }
        item(key = "note") { Note("金融・認証アプリの通知は常に通常どおり届くため、表示されません。") }
    }
}

/** 扱いの選択肢。今のモードで足りないときは、選ぶとモードも変わることを添える。 */
@Composable
private fun LaneChoices(mode: NotifMode, selected: Lane?, onSelect: (Lane) -> Unit) = Group {
    Lane.entries.forEach { lane ->
        val needed = mode.raisedFor(lane)
        RadioItem(lane.label, lane.note + if (needed == mode) "" else "\n「使用する機能」も変更されます", lane == selected) { onSelect(lane) }
    }
}

/** 1 つのアプリの扱い: アプリ全体、言い換えの見本、一部の通知だけの扱い。 */
@Composable
internal fun AppTreatmentPage(packageName: String, settings: Settings, changeMode: (NotifMode) -> Unit, onHistory: () -> Unit, onClose: () -> Unit) {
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
    BackHandler(onBack = onClose)

    fun raiseMode(lane: Lane) = mode.raisedFor(lane).let { if (it != mode) changeMode(it) }

    Box(Modifier.fillMaxSize()) {
        PageFrame(label, onClose) {
            item(key = "lanes-title") { Heading("通知方法") }
            item(key = "lanes") {
                LaneChoices(mode, whole?.lane) { lane ->
                    saveEditor { it.withRule(EditorRule(whole?.id ?: UUID.randomUUID().toString(), packageName, lane)) }
                    raiseMode(lane)
                }
            }
            if (whole == null) item(key = "none") { Note("未設定です。通知は通常どおり届きます。") }

            if (whole?.lane == Lane.REPLACE) {
                item(key = "preview-title") { Heading("プレビュー") }
                item(key = "preview") { NotificationPreview(preview(config, packageName, label, records.firstOrNull { it.title != null || it.text != null }), config.persona, label) }
            }

            val details = config.rules.filter { it.packageName == packageName && it.scopeText() != null }
            if (details.isNotEmpty()) {
                item(key = "details-title") { Heading("個別の設定") }
                groupItems(details, key = { it.id }) { r -> Item(r.lane.label, r.scopeText(), next = true) { detail = r } }
                item(key = "details-note") { Note("アプリの通知方法より優先されます。") }
            }

            item(key = "more-title") { Heading("その他") }
            item(key = "more") {
                Group {
                    Item(Page.History.title, "${records.size} 件", next = true, onClick = onHistory)
                    Item("アプリの通知設定", "元の通知音などを変更", next = true) { openAppNotificationSettings(context, packageName) }
                    if (whole != null) Item("設定を削除", danger = true) { saveEditor { c -> c.copy(rules = c.rules.filterNot { it.id == whole.id }) } }
                }
            }
        }
        detail?.let { rule ->
            Sheet("個別の設定", onClose = { detail = null }) {
                Note(rule.scopeText().orEmpty())
                LaneChoices(mode, rule.lane) { lane ->
                    saveEditor { it.withRule(rule.copy(lane = lane)) }
                    raiseMode(lane)
                    detail = null
                }
                Spacer(Modifier.padding(4.dp))
                Button("設定を削除", primary = false, danger = true) {
                    saveEditor { c -> c.copy(rules = c.rules.filterNot { it.id == rule.id }) }
                    detail = null
                }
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

/** 言い換えた通知の見本。 */
@Composable
internal fun NotificationPreview(rendered: Rendered, persona: PersonaSettings, app: String) {
    val image by AppContainer.personaAvatar.image.collectAsStateWithLifecycle()
    Group {
        Row(Modifier.fillMaxWidth().background(colors.card).padding(16.dp)) {
            Avatar(image, persona.name, 40.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Txt("${persona.name} · $app", weight = FontWeight.Bold, maxLines = 1)
                val m = rendered.message
                if (m == null) Txt(rendered.text)
                else {
                    if (m.line.isNotEmpty()) Txt(m.line)
                    if (m.title.isNotEmpty()) Txt(m.title, weight = FontWeight.Bold)
                    if (m.body.isNotEmpty()) Txt(m.body)
                }
                rendered.original?.let { Txt("元の通知: $it", color = colors.sub, maxLines = 3) }
            }
        }
    }
}

/** 1 件の通知から扱いを作る(M21): 扱いを選び、次に範囲を選ぶ。[initial] があれば範囲の選択から。 */
@Composable
internal fun TreatmentSheet(r: NotifRecord, settings: Settings, changeMode: (NotifMode) -> Unit, initial: Lane?, onClose: () -> Unit) {
    val app = rememberAppLabels()(r.packageName)
    val id = remember { UUID.randomUUID().toString() }
    var lane by remember { mutableStateOf(initial) }
    val mode = settings.notifMode
    val chosen = lane
    if (chosen == null) {
        Sheet("今後の通知方法", onClose) { LaneChoices(mode, null) { lane = it } }
        return
    }
    fun save(rule: EditorRule) {
        saveEditor { it.withRule(rule) }
        mode.raisedFor(chosen).let { if (it != mode) changeMode(it) }
        onClose()
    }
    val base = EditorRule(id, r.packageName, chosen)
    Sheet("${chosen.label}の対象", onClose) {
        Group {
            r.signature?.let { s -> Item("似た通知のみ", s.replace('\n', ' ') + if ('#' in s) "\n# はすべての数字に一致します" else "") { save(base.copy(signature = s)) } }
            r.sender?.let { s -> Item("この送信者のみ", s) { save(base.copy(sender = s)) } }
            r.channel?.let { c -> Item("同じ通知カテゴリのみ", c) { save(base.copy(channel = c)) } }
            Item("$app のすべての通知") { save(base) }
        }
        val needed = mode.raisedFor(chosen)
        if (needed != mode) Note("「使用する機能」も「${needed.title}」に変更されます。")
    }
}

/** 元の通知の、システムの設定画面。 */
internal fun openAppNotificationSettings(context: Context, packageName: String) =
    startSafely(context, Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, packageName))
