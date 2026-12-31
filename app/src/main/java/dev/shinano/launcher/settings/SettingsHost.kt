package dev.shinano.launcher.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings as SystemSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.domain.LimitedRead
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.IconShape
import dev.shinano.launcher.domain.Settings
import dev.shinano.launcher.domain.TextToneSetting
import dev.shinano.launcher.data.RestoreResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 通知の編集長の下のページ。 */
internal enum class EditorPage { Main, Apps, History, Persona, Times, Muted, Muse }

private enum class Page(val title: String) {
    Top("Shinano settings"),
    Productivity("Productivity"),
    Look("Look"),
    Advanced("Advanced"),
    HideApps("Hide Apps"),
    NotifEditor("通知の編集長"),
    NotifApps("アプリを追加"),
    NotifHistory("履歴"),
    NotifPersona("ペルソナ"),
    NotifTimes("時刻"),
    NotifMuted("記録しない相手"),
    NotifMuse("Muse"),
    ;

    val parent: Page?
        get() = when (this) {
            Top -> null
            Productivity, Look, Advanced -> Top
            HideApps, NotifEditor -> Productivity
            NotifApps, NotifHistory, NotifPersona, NotifTimes, NotifMuted, NotifMuse -> NotifEditor
        }
}

/**
 * 設定画面の本体(ST1〜ST4)。背景は濃紺(`#0A122A`)、文字は明るい青みの白。各ページは大きな見出し(ページ名)を中央に置き、
 * スクロールすると小さな角丸の帯になって上に固定される。トップは、上の約 200 dp を空ける。**反映は即時**(スイッチを押したらすぐ保存し、
 * ホームが同じ Flow を読む)。BACK で 1 階層戻り、トップで BACK すると閉じる(ホーム/全アプリ一覧に戻る。ST5)。
 */
@Composable
fun SettingsHost(openHistory: Boolean = false, onExit: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = AppContainer.settingsRepository
    val settings by repo.settings.collectAsStateWithLifecycle()
    var pageName by rememberSaveable { mutableStateOf(if (openHistory) Page.NotifHistory.name else Page.Top.name) }
    var smartSearchOpen by rememberSaveable { mutableStateOf(false) }
    var backupOpen by rememberSaveable { mutableStateOf(false) }
    var backupMessage by rememberSaveable { mutableStateOf<String?>(null) }

    // バックアップ(BK1): ファイルは Storage Access Framework で選ぶ(権限なし、ネットワークなし)。
    val createLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            scope.launch {
                backupMessage = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(AppContainer.backupManager.create().toByteArray()) }
                    }.fold(onSuccess = { "Backup saved" }, onFailure = { "Couldn't save the backup" })
                }
            }
        }
    }
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)!!.use { input ->
                            LimitedRead.readAtMost(input, MAX_BACKUP_BYTES)?.let(::String)
                        }
                    }.getOrNull()
                }
                backupMessage = when (AppContainer.backupManager.restore(text)) {
                    is RestoreResult.Restored -> "Backup restored"
                    RestoreResult.NotBackup -> "This is not a Shinano backup"
                    RestoreResult.TooNew -> "This backup is from a newer version"
                }
            }
        }
    }
    // 知らない名前(版が変わる前の保存状態)なら、トップにする。
    val page = Page.entries.firstOrNull { it.name == pageName } ?: Page.Top
    var historyQuery by rememberSaveable { mutableStateOf("") }

    fun back() { page.parent?.let { pageName = it.name } ?: onExit() }

    fun openEditor(target: EditorPage, query: String = "") {
        historyQuery = query
        pageName = when (target) {
            EditorPage.Main -> Page.NotifEditor
            EditorPage.Apps -> Page.NotifApps
            EditorPage.History -> Page.NotifHistory
            EditorPage.Persona -> Page.NotifPersona
            EditorPage.Times -> Page.NotifTimes
            EditorPage.Muted -> Page.NotifMuted
            EditorPage.Muse -> Page.NotifMuse
        }.name
    }

    BackHandler(enabled = true) {
        when {
            smartSearchOpen -> smartSearchOpen = false
            backupOpen -> backupOpen = false
            else -> back()
        }
    }

    fun update(transform: (Settings) -> Settings) {
        scope.launch { repo.update(transform) }
    }

    Box(Modifier.fillMaxSize().background(BG)) {
        when (page) {
            Page.Top -> PageScaffold(page.title, topSpace = 200.dp, subtitle = "Version ${versionName()}") {
                item { NavRow("Productivity", "Stay efficient and organized") { pageName = Page.Productivity.name } }
                item { NavRow("通知の編集長", "通知を言い換える・まとめる・そのまま届ける") { pageName = Page.NotifEditor.name } }
                item { NavRow("Look", "Give your home screen your personal touch") { pageName = Page.Look.name } }
                item { NavRow("Advanced", null) { pageName = Page.Advanced.name } }
            }
            Page.Productivity -> PageScaffold(page.title) {
                item { SectionTitle("Instant Access") }
                item {
                    SwitchRow("Home Screen Notifications", "Show your latest notifications under each favorite", settings.homeNotifications) { on ->
                        update { it.copy(homeNotifications = on) }
                        // ON にしたとき、通知アクセスが未許可なら、許可の設定画面を開く(F10)。
                        if (on && packageNameOf(context) !in NotificationManagerCompat.getEnabledListenerPackages(context)) {
                            startSafely(context, Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }
                    }
                }
                item { SwitchRow("Media Player", "Show a player when music is playing", settings.mediaPlayer) { on -> update { it.copy(mediaPlayer = on) } } }
                item { NavRow("通知の編集長", "アプリごとに、言い換える・まとめる・そのままを選ぶ", icon = false) { pageName = Page.NotifEditor.name } }
                item { SectionTitle("App Organization") }
                item { NavRow("Hide Apps", "Bring back apps you have hidden", icon = false) { pageName = Page.HideApps.name } }
                item { SwitchRow("Suggest Often-Used Apps", "Add one suggestion below your favorites", settings.suggestOftenUsed) { on -> update { it.copy(suggestOftenUsed = on) } } }
                item { SwitchRow("Sort App List by Usage", "Most used apps first", settings.sortByUsage) { on -> update { it.copy(sortByUsage = on) } } }
                item { SectionTitle("Search") }
                item { NavRow("Smart Search", "Suggestions, calculator and swipe up", icon = false) { smartSearchOpen = true } }
            }
            Page.Look -> PageScaffold(page.title) {
                // `Text color`(M16。SPEC-M16 第 4 節): アイコン形状の上。反映は即時。
                item { SettingRow("Text color", "Match your wallpaper", icon = false, onClick = null) }
                item { RadioRow("Auto", "Follow the brightness of your wallpaper", settings.textTone == TextToneSetting.Auto) { update { it.copy(textTone = TextToneSetting.Auto) } } }
                item { RadioRow("Light", "White text", settings.textTone == TextToneSetting.Light) { update { it.copy(textTone = TextToneSetting.Light) } } }
                item { RadioRow("Dark", "Dark text, for bright wallpapers", settings.textTone == TextToneSetting.Dark) { update { it.copy(textTone = TextToneSetting.Dark) } } }
                item { SectionTitle("App icons") }
                item { RadioRow("Default", "Use each app's own icon", settings.iconShape == IconShape.DEFAULT) { update { it.copy(iconShape = IconShape.DEFAULT) } } }
                item { RadioRow("Circle", null, settings.iconShape == IconShape.CIRCLE) { update { it.copy(iconShape = IconShape.CIRCLE) } } }
                item { RadioRow("Rounded square", null, settings.iconShape == IconShape.ROUNDED_SQUARE) { update { it.copy(iconShape = IconShape.ROUNDED_SQUARE) } } }
                item { RadioRow("Dots", "A small dot instead of an icon", settings.iconShape == IconShape.DOTS) { update { it.copy(iconShape = IconShape.DOTS) } } }
            }
            Page.Advanced -> PageScaffold(page.title) {
                item { SwitchRow("Show Battery Percentage", "Next to the date", settings.showBattery) { on -> update { it.copy(showBattery = on) } } }
                item { SwitchRow("Allow Home Screen Rotation", "When you turn your device", settings.allowRotation) { on -> update { it.copy(allowRotation = on) } } }
                item { SwitchRow("Allow Haptic Feedback", "Follow system", settings.allowHaptics) { on -> update { it.copy(allowHaptics = on) } } }
                item { NavRow("Backup & Restore", "Save and restore your setup", icon = false) { backupMessage = null; backupOpen = true } }
                item { NavRow("Change default launcher", null, icon = false) { startSafely(context, Intent(SystemSettings.ACTION_HOME_SETTINGS)) } }
                item {
                    NavRow("App info", "Version ${versionName()}", icon = false) {
                        startSafely(context, Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${packageNameOf(context)}")))
                    }
                }
            }
            Page.HideApps -> HideAppsPage()
            Page.NotifEditor -> NotifEditorPage(settings, ::update, open = ::openEditor, onBack = ::back)
            Page.NotifApps -> NotifAppsPage(settings, ::update, open = ::openEditor, onBack = ::back)
            Page.NotifHistory -> NotifHistoryPage(settings, ::update, initialQuery = historyQuery, onBack = ::back)
            Page.NotifPersona -> PersonaPage(onBack = ::back)
            Page.NotifTimes -> NotifTimesPage(onBack = ::back)
            Page.NotifMuted -> NotifMutedPage(settings, ::update, onBack = ::back)
            Page.NotifMuse -> MusePage(onBack = ::back)
        }

        if (backupOpen) {
            BackupSheet(
                message = backupMessage,
                onCreate = { backupMessage = null; createLauncher.launch("shinano-backup-${java.time.LocalDate.now()}.json") },
                onRestore = { backupMessage = null; openLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                onClose = { backupOpen = false },
            )
        }
        if (smartSearchOpen) {
            SmartSearchSheet(
                settings = settings,
                onSmartSuggestions = { on -> update { it.copy(smartSuggestions = on) } },
                onSwipeUp = { on -> update { it.copy(swipeUpSmartSearch = on) } },
                onClose = { smartSearchOpen = false },
            )
        }
    }
}

/** 見出しつきのページ: 大きな見出し(中央)が、スクロールすると小さな角丸の帯になって上に固定される。 */
@Composable
internal fun PageScaffold(
    title: String,
    topSpace: androidx.compose.ui.unit.Dp = 96.dp,
    subtitle: String? = null,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    val statusInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listState = rememberLazyListState()
    val collapsed by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 240 } }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = statusInset, bottom = navInset + 24.dp),
        ) {
            item {
                Column(Modifier.fillMaxWidth().padding(top = topSpace, bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    BasicText(text = title, style = TextStyle(color = TEXT, fontSize = 34.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center))
                    if (subtitle != null) {
                        Spacer(Modifier.height(6.dp))
                        BasicText(text = subtitle, style = TextStyle(color = SUB, fontSize = 16.sp, textAlign = TextAlign.Center))
                    }
                }
            }
            content()
        }
        if (collapsed) {
            Box(
                Modifier
                    .padding(top = statusInset + 8.dp)
                    .align(Alignment.TopCenter)
                    .clip(RoundedCornerShape(20.dp))
                    .background(CARD)
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                BasicText(text = title, style = TextStyle(color = TEXT, fontSize = 16.sp, fontWeight = FontWeight.Medium))
            }
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    BasicText(
        text = text,
        style = TextStyle(color = SUB, fontSize = 14.sp, fontWeight = FontWeight.Medium),
        modifier = Modifier.padding(start = 24.dp, top = 20.dp, bottom = 4.dp),
    )
}

/** 行の左の丸いアイコン(36 dp)。素材は使わず、自前の簡単な図。 */
@Composable
private fun IconCircle() {
    Box(Modifier.size(36.dp).clip(CircleShape).background(CARD), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(14.dp)) { drawCircle(TEXT, radius = size.width * 0.3f) }
    }
}

/** 項目の行: タイトルは x=80 dp(約 20 sp)、副題(約 16 sp)。 */
@Composable
private fun SettingRow(
    title: String,
    subtitle: String?,
    icon: Boolean,
    onClick: (() -> Unit)?,
    trailing: @Composable () -> Unit = {},
) {
    val noIndication = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(interactionSource = noIndication, indication = null, onClick = onClick) else Modifier)
            // 行の間隔(H-01): 副題 1 行で約 75 dp、副題なしで約 55 dp(タイトル 25.6 + 副題 19.2 + 上下 15 dp ずつ = 74.8)。
            .padding(horizontal = 24.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon) IconCircle() else Spacer(Modifier.size(36.dp))
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            BasicText(text = title, style = TextStyle(color = TEXT, fontSize = 20.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) BasicText(text = subtitle, style = TextStyle(color = SUB, fontSize = 15.sp, lineHeight = 20.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

@Composable
internal fun NavRow(title: String, subtitle: String?, icon: Boolean = true, onClick: () -> Unit) =
    SettingRow(title, subtitle, icon, onClick)

@Composable
internal fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) =
    SettingRow(title, subtitle, icon = false, onClick = { onChange(!checked) }) { Switch(checked) }

@Composable
internal fun RadioRow(title: String, subtitle: String?, selected: Boolean, onSelect: () -> Unit) =
    SettingRow(title, subtitle, icon = false, onClick = onSelect) {
        Canvas(Modifier.size(24.dp)) {
            drawCircle(if (selected) ACCENT else SUB, radius = size.width * 0.45f, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
            if (selected) drawCircle(ACCENT, radius = size.width * 0.24f)
        }
    }

/** スイッチ(52 × 32 dp)。material は使わず、自前で描く。 */
@Composable
internal fun Switch(checked: Boolean) {
    Box(
        Modifier
            .width(52.dp)
            .height(32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (checked) ACCENT else TRACK_OFF),
    ) {
        Box(
            Modifier
                .padding(4.dp)
                .size(24.dp)
                .align(if (checked) Alignment.CenterEnd else Alignment.CenterStart)
                .clip(CircleShape)
                .background(if (checked) Color(0xFF0A122A) else SUB),
        )
    }
}

/** `Smart Search` のシート(ST2): カード `Smart Suggestions`(スイッチ)/ `Calculator`(スイッチなし、常に有効)/ `Swipe Up for Smart Search`(スイッチ)。 */
@Composable
private fun SmartSearchSheet(settings: Settings, onSmartSuggestions: (Boolean) -> Unit, onSwipeUp: (Boolean) -> Unit, onClose: () -> Unit) {
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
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
            BasicText(text = "Smart Search", style = TextStyle(color = TEXT, fontSize = 24.sp, fontWeight = FontWeight.Medium), modifier = Modifier.padding(bottom = 12.dp))
            SheetCard("Smart Suggestions", "Show suggestions when the search field is empty", settings.smartSuggestions) { onSmartSuggestions(!settings.smartSuggestions) }
            SheetCard("Calculator", "Type a calculation to see the result", null, null)
            SheetCard("Swipe Up for Smart Search", "Swipe up on the home screen to search", settings.swipeUpSmartSearch) { onSwipeUp(!settings.swipeUpSmartSearch) }
        }
    }
}

/** `Backup & Restore` のシート(BK1): 説明、`Create backup` と `Restore backup`、結果のメッセージ。 */
@Composable
private fun BackupSheet(message: String?, onCreate: () -> Unit, onRestore: () -> Unit, onClose: () -> Unit) {
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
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
            BasicText(text = "Backup & Restore", style = TextStyle(color = TEXT, fontSize = 24.sp, fontWeight = FontWeight.Medium))
            BasicText(
                text = "Save your favorites, hidden apps, pop-ups, settings, usage, custom icons and notification rules to a file, and restore them later. Wallpaper, shortcuts and widgets are not included.",
                style = TextStyle(color = SUB, fontSize = 14.sp, lineHeight = 19.sp),
                modifier = Modifier.padding(bottom = 12.dp),
            )
            SheetCard("Create backup", "Save to a file you choose", null, onCreate)
            SheetCard("Restore backup", "Replace the current setup with a backup file", null, onRestore)
            if (message != null) {
                BasicText(text = message, style = TextStyle(color = ACCENT, fontSize = 15.sp, fontWeight = FontWeight.Medium), modifier = Modifier.padding(top = 12.dp))
            }
        }
    }
}

@Composable
internal fun SheetCard(title: String, subtitle: String, checked: Boolean?, onClick: (() -> Unit)?) {
    val noIndication = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(CARD)
            .then(if (onClick != null) Modifier.clickable(interactionSource = noIndication, indication = null, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(text = title, style = TextStyle(color = TEXT, fontSize = 17.sp, fontWeight = FontWeight.Medium))
            BasicText(text = subtitle, style = TextStyle(color = SUB, fontSize = 14.sp, lineHeight = 19.sp))
        }
        if (checked != null) {
            Spacer(Modifier.width(12.dp))
            Switch(checked)
        }
    }
}

/** `Hide Apps` の一覧(LP6): 非表示にしたアプリの行(アイコン + 名前)と `Unhide`。0 件のときは案内。 */
@Composable
private fun HideAppsPage() {
    val scope = rememberCoroutineScope()
    val hidden by AppContainer.hiddenAppsRepository.hidden.collectAsStateWithLifecycle()
    val apps by AppContainer.appRepository.apps.collectAsStateWithLifecycle()
    val byPkg = remember(apps) { apps.associateBy { it.packageName } }
    val rows = remember(hidden, byPkg) { hidden.mapNotNull { byPkg[it] }.sortedBy { it.label.lowercase() } }
    val noIndication = remember { MutableInteractionSource() }

    PageScaffold("Hide Apps") {
        if (rows.isEmpty()) {
            item {
                BasicText(
                    text = "No hidden apps. Hide an app from its long-press menu.",
                    style = TextStyle(color = SUB, fontSize = 16.sp),
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                )
            }
        }
        rows.forEach { app ->
            item(key = app.packageName) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    dev.shinano.launcher.ui.SettingsAppIcon(app.packageName, 40.dp)
                    Spacer(Modifier.width(16.dp))
                    BasicText(text = app.label, style = TextStyle(color = TEXT, fontSize = 18.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    BasicText(
                        text = "Unhide",
                        style = TextStyle(color = ACCENT, fontSize = 16.sp, fontWeight = FontWeight.Medium),
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(interactionSource = noIndication, indication = null) { scope.launch { AppContainer.hiddenAppsRepository.unhide(app.packageName) } }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

internal fun startSafely(context: android.content.Context, intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        android.util.Log.w("SettingsHost", "no activity for ${intent.action}", e)
    }
}

private fun packageNameOf(context: android.content.Context) = context.packageName

@Composable
private fun versionName(): String {
    val context = LocalContext.current
    return remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "" }
}

/** 読み込むバックアップの上限(普通は数十 KB。壊れた・無関係な大きなファイルを読まないため)。 */
private const val MAX_BACKUP_BYTES = 32 * 1024 * 1024

internal val BG = Color(0xFF0A122A)
internal val CARD = Color(0xFF222D47)
internal val TEXT = Color(0xFFEAF0FF)
internal val SUB = Color(0xFF9AA8CC)
internal val ACCENT = Color(0xFFA9B6FF)
private val TRACK_OFF = Color(0xFF39425E)
