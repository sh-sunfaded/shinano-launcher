package dev.shinano.launcher.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings as SystemSettings
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.data.RestoreResult
import dev.shinano.launcher.domain.IconShape
import dev.shinano.launcher.domain.LimitedRead
import dev.shinano.launcher.domain.Settings
import dev.shinano.launcher.domain.TextToneSetting
import dev.shinano.launcher.ui.SettingsAppIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal typealias UpdateSettings = ((Settings) -> Settings) -> Unit

/** 設定のページ。[title] は、そのページを開く行の名前と必ず同じにする。 */
internal enum class Page(val title: String, val parent: Page?) {
    Top("ホームの設定", null),
    Home("ホーム画面", Top),
    Apps("アプリ一覧と検索", Top),
    Hidden("非表示のアプリ", Apps),
    Look("デザイン", Top),
    System("その他", Top),
    Editor("通知の管理", Top),
    EditorMode("使用する機能", Editor),
    EditorAdd("アプリを追加", Editor),
    History("通知履歴", Editor),
    Persona("キャラクター", Editor),
    Times("通知のスケジュール", Editor),
    Excluded("履歴から除外", Editor),
    Muse("Muse 連携", Editor),
    MiniSaki("ミニ咲季", Top),
}

private val TextToneSetting.title: String
    get() = when (this) {
        TextToneSetting.Auto -> "自動"
        TextToneSetting.Light -> "白"
        TextToneSetting.Dark -> "黒"
    }

private val IconShape.title: String
    get() = when (this) {
        IconShape.DEFAULT -> "デフォルト"
        IconShape.CIRCLE -> "丸"
        IconShape.ROUNDED_SQUARE -> "四角"
        IconShape.DOTS -> "ドット"
    }

/** 設定画面の本体。変えた設定はすぐ保存し、ホームにもすぐ反映する。BACK で 1 階層戻り、トップで BACK すると閉じる。 */
@Composable
fun SettingsHost(historyRequests: Int, onExit: () -> Unit) {
    val scope = rememberCoroutineScope()
    val repo = AppContainer.settingsRepository
    val settings by repo.settings.collectAsStateWithLifecycle()
    var pageName by rememberSaveable { mutableStateOf(if (historyRequests > 0) Page.History.name else Page.Top.name) }
    var historyQuery by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(historyRequests) {
        if (historyRequests > 0) {
            historyQuery = ""
            pageName = Page.History.name
        }
    }
    // 知らない名前(版が変わる前の保存状態)なら、トップにする。
    val page = Page.entries.firstOrNull { it.name == pageName } ?: Page.Top

    fun open(target: Page) {
        historyQuery = ""
        pageName = target.name
    }
    fun openHistory(query: String) {
        historyQuery = query
        pageName = Page.History.name
    }
    fun back() { page.parent?.let { pageName = it.name } ?: onExit() }
    fun update(transform: (Settings) -> Settings) { scope.launch { repo.update(transform) } }
    BackHandler(onBack = ::back)

    Box(Modifier.fillMaxSize().background(colors.bg)) {
        when (page) {
            Page.Top -> TopPage(settings, ::open, ::back)
            Page.Home -> HomePage(settings, ::update, ::back)
            Page.Apps -> AppsPage(settings, ::update, ::open, ::back)
            Page.Hidden -> HiddenPage(::back)
            Page.Look -> LookPage(settings, ::update, ::back)
            Page.System -> SystemPage(settings, ::update, ::back)
            Page.Editor -> EditorPage(settings, ::update, ::open, ::openHistory, ::back)
            Page.EditorMode -> EditorModePage(settings, ::update, ::back)
            Page.EditorAdd -> EditorAddPage(settings, ::update, ::openHistory, ::back)
            Page.History -> HistoryPage(settings, ::update, historyQuery, ::back)
            Page.Persona -> PersonaPage(::back)
            Page.Times -> TimesPage(::back)
            Page.Excluded -> ExcludedPage(settings, ::update, ::back)
            Page.Muse -> MusePage(::back)
            Page.MiniSaki -> MiniSakiPage(::back)
        }
    }
}

@Composable
private fun TopPage(settings: Settings, open: (Page) -> Unit, onBack: () -> Unit) {
    val hidden by AppContainer.hiddenAppsRepository.hidden.collectAsStateWithLifecycle()
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    val miniCfg by AppContainer.miniSakiConfig.config.collectAsStateWithLifecycle()
    val miniUi by AppContainer.miniSaki.uiState.collectAsStateWithLifecycle()
    @Composable
    fun Link(page: Page, value: String, glyph: Glyph) = Item(page.title, value, lead = { GlyphCircle(glyph) }) { open(page) }

    PageFrame(Page.Top.title, onBack) {
        item {
            Group {
                Link(
                    Page.MiniSaki,
                    when {
                        miniUi.safeMode -> "セーフモードで停止中"
                        miniUi.hasPendingPlaybook -> "新しい行動パックの提案があります"
                        miniUi.hasPendingPack -> "新しい台詞パックの提案があります"
                        miniUi.needsMeasurementConsent -> "実測回収ポリシーの確認があります"
                        miniCfg.enabled -> "稼働中 · ${miniUi.focusPhase.label}"
                        else -> "オフ"
                    },
                    Glyph.Muse,
                )
                Link(Page.Editor, if (config.pendingPolicy != null) "Muse から新しい提案があります" else settings.notifMode.title, Glyph.Bell)
            }
        }
        item {
            Box(Modifier.padding(top = 16.dp)) {
                Group {
                    Link(Page.Home, if (settings.homeNotifications) "通知: オン" else "通知: オフ", Glyph.Home)
                    Link(Page.Apps, if (hidden.isEmpty()) "並べ替え、検索" else "非表示のアプリ ${hidden.size} 件", Glyph.Apps)
                    Link(Page.Look, "文字の色: ${settings.textTone.title}、アイコン: ${settings.iconShape.title}", Glyph.Look)
                    Link(Page.System, "バイブレーション、バックアップなど", Glyph.Device)
                }
            }
        }
    }
}

@Composable
private fun HomePage(settings: Settings, update: UpdateSettings, onBack: () -> Unit) {
    val context = LocalContext.current
    PageFrame(Page.Home.title, onBack) {
        item {
            Group {
                SwitchItem("通知", "お気に入りの下に、最新の通知を表示", settings.homeNotifications) { on ->
                    update { it.copy(homeNotifications = on) }
                    // オンにしたとき、通知へのアクセスが未許可なら、許可の画面を開く(F10)。
                    if (on && !hasNotificationAccess(context)) openNotificationAccess(context)
                }
                SwitchItem("音楽プレーヤー", "再生中に表示", settings.mediaPlayer) { on -> update { it.copy(mediaPlayer = on) } }
                SwitchItem("おすすめのアプリ", "よく使うアプリを、お気に入りの下に 1 つ表示", settings.suggestOftenUsed) { on -> update { it.copy(suggestOftenUsed = on) } }
                SwitchItem("バッテリー残量", "日付の横に表示", settings.showBattery) { on -> update { it.copy(showBattery = on) } }
            }
        }
    }
}

@Composable
private fun AppsPage(settings: Settings, update: UpdateSettings, open: (Page) -> Unit, onBack: () -> Unit) {
    val hidden by AppContainer.hiddenAppsRepository.hidden.collectAsStateWithLifecycle()
    PageFrame(Page.Apps.title, onBack) {
        item { Heading("アプリ一覧") }
        item {
            Group {
                SwitchItem("使用頻度順に並べ替え", if (settings.sortByUsage) "使用頻度順" else "名前順", settings.sortByUsage) { on -> update { it.copy(sortByUsage = on) } }
                Item(Page.Hidden.title, if (hidden.isEmpty()) "なし" else "${hidden.size} 件", next = true) { open(Page.Hidden) }
            }
        }
        item { Heading("検索") }
        item {
            Group {
                SwitchItem("上にスワイプして検索", "ホーム画面からすばやく検索", settings.swipeUpSmartSearch) { on -> update { it.copy(swipeUpSmartSearch = on) } }
                SwitchItem("アプリの候補", "検索前におすすめのアプリを表示", settings.smartSuggestions) { on -> update { it.copy(smartSuggestions = on) } }
            }
        }
        item { Note("検索欄に計算式を入力すると、計算結果が表示されます。") }
    }
}

/** 非表示にしたアプリの一覧(LP6)。 */
@Composable
private fun HiddenPage(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val hidden by AppContainer.hiddenAppsRepository.hidden.collectAsStateWithLifecycle()
    val apps by AppContainer.appRepository.apps.collectAsStateWithLifecycle()
    val rows = remember(hidden, apps) { apps.filter { it.packageName in hidden }.sortedBy { it.label.lowercase() } }
    PageFrame(Page.Hidden.title, onBack) {
        if (rows.isEmpty()) item { Note("非表示のアプリはありません。アプリを長押しして非表示にできます。") }
        groupItems(rows, key = { it.packageName }) { app ->
            Item(app.label, lead = { SettingsAppIcon(app.packageName, 40.dp) }, trail = { TextButton("再表示") { scope.launch { AppContainer.hiddenAppsRepository.unhide(app.packageName) } } })
        }
    }
}

@Composable
private fun LookPage(settings: Settings, update: UpdateSettings, onBack: () -> Unit) = PageFrame(Page.Look.title, onBack) {
    item { Heading("ホーム画面の文字の色") }
    item {
        Group {
            TextToneSetting.entries.forEach { tone ->
                val note = when (tone) {
                    TextToneSetting.Auto -> "壁紙に合わせて変更"
                    TextToneSetting.Light -> null
                    TextToneSetting.Dark -> "明るい壁紙におすすめ"
                }
                RadioItem(tone.title, note, settings.textTone == tone) { update { it.copy(textTone = tone) } }
            }
        }
    }
    item { Heading("アイコンの形") }
    item {
        Group {
            IconShape.entries.forEach { shape ->
                RadioItem(shape.title, if (shape == IconShape.DOTS) "アイコンの代わりにドットを表示" else null, settings.iconShape == shape) { update { it.copy(iconShape = shape) } }
            }
        }
    }
}

@Composable
private fun SystemPage(settings: Settings, update: UpdateSettings, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmRestore by remember { mutableStateOf(false) }

    // バックアップ(BK1): ファイルは Storage Access Framework で選ぶ(権限なし、ネットワークなし)。
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            message = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(AppContainer.backupManager.create().toByteArray()) } }
            }.fold(onSuccess = { "バックアップを作成しました" }, onFailure = { "バックアップを作成できませんでした" })
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)!!.use { LimitedRead.readAtMost(it, MAX_BACKUP_BYTES)?.let(::String) } }.getOrNull()
            }
            message = when (AppContainer.backupManager.restore(text)) {
                is RestoreResult.Restored -> "復元しました"
                RestoreResult.NotBackup -> "Shinano Launcher のバックアップファイルではありません"
                RestoreResult.TooNew -> "新しいバージョンで作成されたため、復元できません"
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        PageFrame(Page.System.title, onBack) {
            item { Heading("操作") }
            item {
                Group {
                    SwitchItem("操作時のバイブレーション", "端末の設定に従います", settings.allowHaptics) { on -> update { it.copy(allowHaptics = on) } }
                    SwitchItem("ホーム画面の自動回転", if (settings.allowRotation) "端末の向きに合わせて回転" else "縦向きに固定", settings.allowRotation) { on -> update { it.copy(allowRotation = on) } }
                    Item("デフォルトのホームアプリ", next = true) { startSafely(context, Intent(SystemSettings.ACTION_HOME_SETTINGS)) }
                }
            }
            item { Heading("バックアップ") }
            item {
                Group {
                    Item("バックアップを作成", "お気に入りや設定をファイルに保存") { message = null; create.launch("shinano-backup-${java.time.LocalDate.now()}.json") }
                    Item("バックアップから復元", "保存したファイルを選択") { message = null; confirmRestore = true }
                }
            }
            item { Note(message ?: "壁紙、ショートカット、ウィジェット、Muse 連携の接続情報は含まれません。", if (message == null) colors.sub else colors.accent) }
            item { Heading("アプリについて") }
            item {
                Group {
                    Item("アプリ情報", "バージョン ${versionName()}", next = true) {
                        startSafely(context, Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                    }
                }
            }
        }
        if (confirmRestore) {
            ConfirmSheet("バックアップから復元しますか?", "現在の設定は、バックアップの内容で上書きされます。", "ファイルを選択", onClose = { confirmRestore = false }) {
                restore.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            }
        }
    }
}

internal fun hasNotificationAccess(context: Context) = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

internal fun openNotificationAccess(context: Context) = startSafely(context, Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

internal fun startSafely(context: Context, intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Log.w("SettingsHost", "no activity for ${intent.action}", e)
    }
}

@Composable
private fun versionName(): String {
    val context = LocalContext.current
    return remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "" }
}

/** 読み込むバックアップの上限(普通は数十 KB。壊れた・無関係な大きなファイルを読まないため)。 */
private const val MAX_BACKUP_BYTES = 32 * 1024 * 1024
