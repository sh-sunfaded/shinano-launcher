package dev.shinano.launcher.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings as SystemSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

internal typealias UpdateSettings = ((Settings) -> Settings) -> Unit

/** モードの表示名。 */
internal val NotifMode.title: String
    get() = when (this) {
        NotifMode.OFF -> "オフ"
        NotifMode.WATCH -> "見るだけ"
        NotifMode.REWRITE -> "言い換え"
        NotifMode.FULL -> "+まとめ"
    }

/** モードを変え、足りない許可を求める。 */
@Composable
internal fun rememberModeChanger(update: UpdateSettings): (NotifMode) -> Unit {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return { mode ->
        update { it.copy(notifMode = mode) }
        when {
            mode == NotifMode.OFF -> Unit
            context.packageName !in NotificationManagerCompat.getEnabledListenerPackages(context) ->
                startSafely(context, Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            mode != NotifMode.WATCH && Build.VERSION.SDK_INT >= 33 && !NotificationManagerCompat.from(context).areNotificationsEnabled() ->
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

/** 「通知の編集長」の入り口(SPEC-M18): 今の状態とモード、対応が要ること、アプリごとの扱い、おすすめ、そのほか。 */
@Composable
internal fun NotifEditorPage(settings: Settings, update: UpdateSettings, open: (EditorPage, String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val editor = AppContainer.notifEditor
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    val image by AppContainer.personaAvatar.image.collectAsStateWithLifecycle()
    val connection by AppContainer.museSync.status.collectAsStateWithLifecycle()
    val changes by editor.changes.collectAsStateWithLifecycle()
    val label = rememberAppLabels()
    val changeMode = rememberModeChanger(update)
    fun canNotify() = NotificationManagerCompat.from(context).areNotificationsEnabled()
    fun hasAccess() = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    var notifiable by remember { mutableStateOf(canNotify()) }
    var access by remember { mutableStateOf(hasAccess()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { notifiable = canNotify(); access = hasAccess() }

    var records by remember { mutableStateOf<List<NotifRecord>>(emptyList()) }
    LaunchedEffect(changes) { records = editor.records() }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var approving by remember { mutableStateOf<RuleSuggestion?>(null) }

    val mode = settings.notifMode
    val byApp = remember(config.rules, label) { config.rules.groupBy { it.packageName }.toList().sortedBy { label(it.first).lowercase() } }
    val idle = config.rules.filter { mode != NotifMode.OFF && mode.raisedFor(it.lane) != mode }
    val suggestions = remember(records, config.rules) { RuleSuggestion.from(records, config.rules).take(MAX_SUGGESTIONS) }

    Box(Modifier.fillMaxSize()) {
        EditorScaffold("通知の編集長", onBack) {
            item(key = "status") {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(image, config.persona.name, 52.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Txt(
                                when {
                                    mode == NotifMode.OFF -> "お休み中"
                                    !access -> "まだ動いていません"
                                    mode == NotifMode.WATCH -> "見ているだけ"
                                    else -> "働いています"
                                },
                                size = 20.sp, weight = FontWeight.Medium,
                            )
                            Txt(
                                when (mode) {
                                    NotifMode.OFF -> "通知はいつもどおり届きます"
                                    NotifMode.WATCH -> "判定を記録するだけで、通知は変えません"
                                    NotifMode.REWRITE -> "選んだアプリの通知を言い換えます"
                                    NotifMode.FULL -> "言い換え・まとめ・記録だけ を使います"
                                },
                                color = SUB, size = 14.sp,
                            )
                        }
                    }
                    Segments(NotifMode.entries.map { it.title }, mode.ordinal) { changeMode(NotifMode.entries[it]) }
                }
            }
            if (mode != NotifMode.OFF && !access) {
                item(key = "access") {
                    Attention("通知を読む許可が必要です", "開いた画面で「Shinano Launcher」をオンにしてください。", "許可の画面を開く") {
                        startSafely(context, Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }
                }
            }
            if (mode > NotifMode.WATCH && !notifiable) {
                item(key = "notify") {
                    Attention("通知を出す許可が必要です", "許可するまでは、元の通知をそのまま残します。", "許可の画面を開く") {
                        startSafely(context, Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName))
                    }
                }
            }
            if (config.pendingPolicy != null) {
                item(key = "pending") {
                    Attention("Muse から新しい提案があります", "中身を見て、使うかどうかを決めてください。", "提案を見る") { open(EditorPage.Muse, "") }
                }
            }
            if (idle.isNotEmpty()) {
                val needed = idle.map { mode.raisedFor(it.lane) }.maxBy { it.ordinal }
                item(key = "idle") {
                    Attention("今のモードで使われない設定が ${idle.size} 件あります", "モードを「${needed.title}」にすると使われます。", "「${needed.title}」にする") { changeMode(needed) }
                }
            }

            item(key = "apps-title") { Heading("アプリごとの扱い") }
            if (byApp.isEmpty()) item(key = "apps-empty") { Hint("まだ決めたアプリはありません。決めていないアプリの通知は、いつもどおり届きます。まずはゲームなど、見逃しても困らないアプリで試すのがおすすめです。") }
            items(byApp, key = { "app:${it.first}" }) { (pkg, rules) ->
                val whole = config.appRule(pkg)
                val details = rules.count { it.scopeText() != null }
                ItemRow(
                    label(pkg),
                    if (details == 0) null else if (whole == null) "一部の通知だけ $details 件" else "ほかに細かい設定 $details 件",
                    leading = { SettingsAppIcon(pkg, 40.dp) },
                    trailing = { LaneBadge((whole ?: rules.first()).lane) },
                ) { editing = pkg }
            }
            item(key = "add") { ActionButton("アプリを追加", primary = byApp.isEmpty()) { open(EditorPage.Apps, "") } }

            if (suggestions.isNotEmpty()) {
                item(key = "suggest-title") { Heading("おすすめ", "よく届く通知です。選ぶまで何も変わりません") }
                items(suggestions, key = { "s:${it.sample.packageName}:${it.sample.signature}" }) { s ->
                    ItemRow(
                        s.sample.title ?: s.sample.text.orEmpty(), "${label(s.sample.packageName)} · ${s.count} 件",
                        leading = { SettingsAppIcon(s.sample.packageName, 40.dp) },
                        trailing = { LaneBadge(s.lane) },
                    ) { approving = s }
                }
            }

            item(key = "more-title") { Heading("そのほか") }
            item(key = "history") {
                val waiting = records.count { it.digest == DigestState.WAITING }
                ItemRow("履歴", if (waiting > 0) "まとめ待ち $waiting 件" else "届いた通知と、消した通知を見る", trailing = { Arrow() }) { open(EditorPage.History, "") }
            }
            item(key = "persona") { ItemRow("ペルソナ", "${config.persona.name} · 画像、名前、口調、ホームのカード", trailing = { Arrow() }) { open(EditorPage.Persona, "") } }
            item(key = "times") {
                val quiet = if (config.sleepOn) "、${DigestSchedule.format(config.sleepStart)}〜${DigestSchedule.format(config.sleepEnd)} は無音" else ""
                ItemRow("まとめの時刻と静かな時間", config.digestTimes.joinToString("・", transform = DigestSchedule::format) + quiet, trailing = { Arrow() }) { open(EditorPage.Times, "") }
            }
            item(key = "muse") {
                val state = if (connection.url == null) "つながっていません" else config.policy?.let { "提案 ${it.version} を使用中" } ?: "接続済み"
                ItemRow("Muse", state, trailing = { Arrow() }) { open(EditorPage.Muse, "") }
            }
            val muted = settings.notifProtectedApps.size + settings.notifProtectedSenders.size
            if (muted > 0) item(key = "muted") { ItemRow("記録しない相手", "$muted 件", trailing = { Arrow() }) { open(EditorPage.Muted, "") } }
        }

        editing?.let { pkg -> AppSheet(pkg, settings, changeMode, onHistory = { open(EditorPage.History, label(pkg)) }) { editing = null } }
        approving?.let { s -> RuleSheet(s.sample, settings, changeMode, s.lane) { approving = null } }
    }
}

private const val MAX_SUGGESTIONS = 3
