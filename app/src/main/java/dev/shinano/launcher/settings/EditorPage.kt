package dev.shinano.launcher.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings as SystemSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.DigestSchedule
import dev.shinano.launcher.domain.DigestState
import dev.shinano.launcher.domain.NotifMode
import dev.shinano.launcher.domain.NotifRecord
import dev.shinano.launcher.domain.RuleSuggestion
import dev.shinano.launcher.domain.Settings
import dev.shinano.launcher.ui.SettingsAppIcon

/** モードの表示名。 */
internal val NotifMode.title: String
    get() = when (this) {
        NotifMode.OFF -> "オフ"
        NotifMode.WATCH -> "見るだけ"
        NotifMode.REWRITE -> "言い換え"
        NotifMode.FULL -> "言い換えとまとめ"
    }

private val NotifMode.note: String
    get() = when (this) {
        NotifMode.OFF -> "何もしません"
        NotifMode.WATCH -> "履歴に残すだけで、通知は変えません"
        NotifMode.REWRITE -> "「言い換え」にしたアプリの通知を変えます"
        NotifMode.FULL -> "「まとめ」と「履歴のみ」も使います"
    }

private fun canNotify(context: Context) = NotificationManagerCompat.from(context).areNotificationsEnabled()

/** モードを変え、足りない許可を求める。 */
@Composable
internal fun rememberModeChanger(update: UpdateSettings): (NotifMode) -> Unit {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return { mode ->
        update { it.copy(notifMode = mode) }
        when {
            mode == NotifMode.OFF -> Unit
            !hasNotificationAccess(context) -> openNotificationAccess(context)
            mode != NotifMode.WATCH && Build.VERSION.SDK_INT >= 33 && !canNotify(context) -> permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

/** 「通知の編集長」の入り口(SPEC-M18): 対応が要ること(1 つだけ)、モード、アプリの扱い、おすすめ、そのほか。 */
@Composable
internal fun EditorPage(settings: Settings, update: UpdateSettings, open: (Page) -> Unit, openHistory: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val editor = AppContainer.notifEditor
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    val connection by AppContainer.museSync.status.collectAsStateWithLifecycle()
    val changes by editor.changes.collectAsStateWithLifecycle()
    val label = rememberAppLabels()
    val changeMode = rememberModeChanger(update)
    var notifiable by remember { mutableStateOf(canNotify(context)) }
    var access by remember { mutableStateOf(hasNotificationAccess(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { notifiable = canNotify(context); access = hasNotificationAccess(context) }

    var records by remember { mutableStateOf<List<NotifRecord>>(emptyList()) }
    LaunchedEffect(changes) { records = editor.records() }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var approving by remember { mutableStateOf<RuleSuggestion?>(null) }
    val listState = rememberLazyListState()

    editing?.let { pkg ->
        AppTreatmentPage(pkg, settings, changeMode, onHistory = { openHistory(label(pkg)) }) { editing = null }
        return
    }

    val mode = settings.notifMode
    val byApp = remember(config.rules, label) { config.rules.groupBy { it.packageName }.toList().sortedBy { label(it.first).lowercase() } }
    val idle = config.rules.filter { mode != NotifMode.OFF && mode.raisedFor(it.lane) != mode }
    val suggestions = remember(records, config.rules) { RuleSuggestion.from(records, config.rules).take(MAX_SUGGESTIONS) }

    Box(Modifier.fillMaxSize()) {
        PageFrame(Page.Editor.title, onBack, listState) {
            // 案内は、先に直すべきもの 1 つだけ。
            when {
                mode != NotifMode.OFF && !access -> item(key = "notice") {
                    Notice("まだ動いていません", "通知へのアクセスを許可してください。開いた画面で「Shinano Launcher」をオンにします。", "許可の画面を開く") { openNotificationAccess(context) }
                }
                mode > NotifMode.WATCH && !notifiable -> item(key = "notice") {
                    Notice("まだ動いていません", "Shinano が通知を出せるように、許可してください。", "許可の画面を開く") {
                        startSafely(context, Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName))
                    }
                }
                config.pendingPolicy != null -> item(key = "notice") {
                    Notice("Muse の提案が届いています", "使うと決めるまで、通知の扱いは変わりません。", "提案を見る") { open(Page.Muse) }
                }
                idle.isNotEmpty() -> item(key = "notice") {
                    val needed = idle.map { mode.raisedFor(it.lane) }.maxBy { it.ordinal }
                    Notice("使われていない扱いがあります", "${idle.size} 件の扱いは、モードが「${needed.title}」のときに使われます。", "モードを変える") { changeMode(needed) }
                }
            }
            item(key = "mode") { Group { Item(Page.EditorMode.title, mode.title, lead = { GlyphCircle(Glyph.Mode) }, next = true) { open(Page.EditorMode) } } }

            item(key = "apps-title") { Heading("アプリの扱い") }
            groupItems(byApp + (ADD to emptyList()), key = { "app:${it.first}" }) { (pkg, rules) ->
                if (pkg == ADD) {
                    Item(Page.EditorAdd.title, if (byApp.isEmpty()) "追加するまで、通知はいつもどおり届きます" else null, lead = { GlyphCircle(Glyph.Plus) }, accent = true) { open(Page.EditorAdd) }
                } else {
                    val whole = config.appRule(pkg)
                    val details = rules.count { it.scopeText() != null }
                    val value = listOfNotNull(whole?.lane?.label, if (details > 0) "一部の通知 $details 件" else null).joinToString("、")
                    Item(label(pkg), value, lead = { SettingsAppIcon(pkg, 40.dp) }, next = true) { editing = pkg }
                }
            }

            if (suggestions.isNotEmpty()) {
                item(key = "suggest-title") { Heading("おすすめの扱い") }
                groupItems(suggestions, key = { "s:${it.sample.packageName}:${it.sample.signature}" }) { s ->
                    Item("「${s.lane.label}」にする", "${label(s.sample.packageName)}「${s.sample.title ?: s.sample.text.orEmpty()}」など ${s.count} 件", lead = { SettingsAppIcon(s.sample.packageName, 40.dp) }) { approving = s }
                }
            }

            item(key = "more-title") { Heading("そのほか") }
            item(key = "more") {
                val waiting = records.count { it.digest == DigestState.WAITING }
                val excluded = settings.notifProtectedApps.size + settings.notifProtectedSenders.size
                Group {
                    Item(Page.History.title, if (waiting > 0) "まとめ待ち $waiting 件" else "${records.size} 件", lead = { GlyphCircle(Glyph.History) }) { open(Page.History) }
                    Item(Page.Persona.title, config.persona.name, lead = { GlyphCircle(Glyph.Person) }) { open(Page.Persona) }
                    Item(Page.Times.title, config.digestTimes.joinToString("、", transform = DigestSchedule::format), lead = { GlyphCircle(Glyph.Moon) }) { open(Page.Times) }
                    Item(
                        Page.Muse.title,
                        when {
                            config.pendingPolicy != null -> "新しい提案があります"
                            connection.url == null -> "未接続"
                            else -> "接続済み"
                        },
                        lead = { GlyphCircle(Glyph.Muse) },
                    ) { open(Page.Muse) }
                    if (excluded > 0) Item(Page.Excluded.title, "$excluded 件", lead = { GlyphCircle(Glyph.Block) }) { open(Page.Excluded) }
                }
            }
        }
        approving?.let { s -> TreatmentSheet(s.sample, settings, changeMode, s.lane) { approving = null } }
    }
}

@Composable
internal fun EditorModePage(settings: Settings, update: UpdateSettings, onBack: () -> Unit) {
    val changeMode = rememberModeChanger(update)
    PageFrame(Page.EditorMode.title, onBack) {
        item { Group { NotifMode.entries.forEach { m -> RadioItem(m.title, m.note, settings.notifMode == m) { changeMode(m) } } } }
        item { Note("認証コード、お金、電話、アラーム、予定の通知は、どのモードでもそのまま届きます。") }
    }
}

private const val ADD = "+"
private const val MAX_SUGGESTIONS = 3
