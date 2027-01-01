package dev.shinano.launcher

import android.app.Application
import android.database.sqlite.SQLiteException
import android.util.Log
import dev.shinano.launcher.data.AppIconCache
import dev.shinano.launcher.data.AppRepository
import dev.shinano.launcher.data.CaptureStore
import dev.shinano.launcher.data.DigestAlarm
import dev.shinano.launcher.data.EditorConfigRepository
import dev.shinano.launcher.data.FavoritesRepository
import dev.shinano.launcher.data.ExpressionImages
import dev.shinano.launcher.data.MiniPersona
import dev.shinano.launcher.data.MuseSync
import dev.shinano.launcher.data.PersonaAvatar
import dev.shinano.launcher.data.PersonaNotifier
import dev.shinano.launcher.data.BackupManager
import dev.shinano.launcher.data.CustomIconStore
import dev.shinano.launcher.data.HiddenAppsRepository
import dev.shinano.launcher.data.MediaMonitor
import dev.shinano.launcher.data.NotifBridge
import dev.shinano.launcher.data.NotifEditor
import dev.shinano.launcher.data.NotifRecordStore
import dev.shinano.launcher.data.PopupConfigRepository
import dev.shinano.launcher.data.WidgetHostController
import dev.shinano.launcher.domain.Capture
import dev.shinano.launcher.domain.MemoResult
import dev.shinano.launcher.domain.PopupConfigs
import dev.shinano.launcher.data.SettingsRepository
import dev.shinano.launcher.data.ShortcutRepository
import dev.shinano.launcher.data.UsageRepository
import dev.shinano.launcher.data.WallpaperTone
import dev.shinano.launcher.minisaki.autonomy.ApprovalQueueStore
import dev.shinano.launcher.minisaki.autonomy.AutonomyStateStore
import dev.shinano.launcher.minisaki.autonomy.MeasurementStore
import dev.shinano.launcher.minisaki.autonomy.PlaybookStore
import dev.shinano.launcher.minisaki.data.MiniSakiConfigRepository
import dev.shinano.launcher.minisaki.data.MiniSakiEventStore
import dev.shinano.launcher.minisaki.data.MiniSakiLifestyleStore
import dev.shinano.launcher.minisaki.data.MiniSakiPackStore
import dev.shinano.launcher.minisaki.data.MiniSakiRuntime
import dev.shinano.launcher.minisaki.data.ShareShortcutPublisher
import dev.shinano.launcher.minisaki.domain.Expression as MiniSakiExpression
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 依存の手動組立(SPEC 6.1 / 6.2)。
 * `LauncherApp.onCreate` から必ず最初に呼ぶ(通知リスナーはプロセスごと先に起動されるため)。
 */
object AppContainer {
    private const val TAG = "AppContainer"

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var initialized = false

    lateinit var appRepository: AppRepository
        private set
    lateinit var iconCache: AppIconCache
        private set
    lateinit var customIcons: CustomIconStore
        private set
    lateinit var favoritesRepository: FavoritesRepository
        private set
    lateinit var notifBridge: NotifBridge
        private set
    lateinit var notifEditor: NotifEditor
        private set
    lateinit var editorConfig: EditorConfigRepository
        private set
    lateinit var personaAvatar: PersonaAvatar
        private set
    lateinit var expressionImages: ExpressionImages
        private set
    lateinit var miniPersona: MiniPersona
        private set
    lateinit var memos: CaptureStore
        private set
    lateinit var museSync: MuseSync
        private set
    lateinit var usageRepository: UsageRepository
        private set
    lateinit var hiddenAppsRepository: HiddenAppsRepository
        private set
    lateinit var shortcutRepository: ShortcutRepository
        private set
    lateinit var popupConfigRepository: PopupConfigRepository
        private set
    lateinit var widgetHost: WidgetHostController
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var backupManager: BackupManager
        private set
    lateinit var mediaMonitor: MediaMonitor
        private set
    lateinit var wallpaperTone: WallpaperTone
        private set
    lateinit var miniSakiConfig: MiniSakiConfigRepository
        private set
    lateinit var miniSaki: MiniSakiRuntime
        private set
    lateinit var shareShortcutPublisher: ShareShortcutPublisher
        private set

    val isInitialized: Boolean get() = initialized

    @Synchronized
    fun init(app: Application) {
        if (initialized) return
        val context = app.applicationContext
        appRepository = AppRepository(context)
        customIcons = CustomIconStore(context)
        iconCache = AppIconCache(context, appRepository, customIcons)
        favoritesRepository = FavoritesRepository(context, appScope)
        usageRepository = UsageRepository(context, appScope)
        hiddenAppsRepository = HiddenAppsRepository(context, appScope)
        shortcutRepository = ShortcutRepository(context)
        popupConfigRepository = PopupConfigRepository(context, appScope)
        widgetHost = WidgetHostController(context)
        settingsRepository = SettingsRepository(context, appScope)
        editorConfig = EditorConfigRepository(context, appScope)
        personaAvatar = PersonaAvatar(context, appScope)
        expressionImages = ExpressionImages(context)
        miniPersona = MiniPersona(context, editorConfig, expressionImages)
        notifBridge = NotifBridge(context, appScope)
        notifEditor = NotifEditor(
            context, settingsRepository, editorConfig, NotifRecordStore(context), PersonaNotifier(context, personaAvatar), notifBridge, DigestAlarm(context),
            labelOf = { pkg -> appRepository.apps.value.firstOrNull { it.packageName == pkg }?.label ?: pkg },
            miniPersona.shown,
            appScope,
        )
        memos = CaptureStore(context)
        appScope.launch(Dispatchers.IO) { runCatching { memos.refresh() }.onFailure { Log.w(TAG, "could not count memos: ${it.javaClass.simpleName}") } }
        miniSakiConfig = MiniSakiConfigRepository(context, appScope)
        miniSaki = MiniSakiRuntime(
            context = context,
            configRepo = miniSakiConfig,
            packStore = MiniSakiPackStore(context),
            playbookStore = PlaybookStore(context),
            autonomyStore = AutonomyStateStore(context),
            measurementStore = MeasurementStore(context),
            approvalStore = ApprovalQueueStore(context),
            eventStore = MiniSakiEventStore(context),
            lifestyleStore = MiniSakiLifestyleStore(context, appScope),
            appRepository = appRepository,
            favoritesRepository = favoritesRepository,
            usageRepository = usageRepository,
            captureStore = memos,
            onSendMemos = { appScope.launch { museSync.sendMemos() } },
            onSyncApprovals = { appScope.launch { museSync.syncApprovals() } },
        )
        museSync = MuseSync(context, editorConfig, notifEditor::report, memos, { settingsRepository.read().museMemo }, appScope, miniSaki)
        shareShortcutPublisher = ShareShortcutPublisher(context)
        observeShareShortcutIcon()
        backupManager = BackupManager(favoritesRepository, hiddenAppsRepository, popupConfigRepository, settingsRepository, usageRepository, appRepository, customIcons, editorConfig)
        wallpaperTone = WallpaperTone(context, appScope, settingsRepository.settings)
        mediaMonitor = MediaMonitor(context, appScope, settingsRepository.settings, notifBridge.listenerEnabled)
        notifBridge.refreshEnabled()
        appRepository.start(appScope)
        pruneUninstalledFavorites()
        initialized = true
        Log.i(TAG, "initialized")
    }

    /** 端末に保存し、できたら続けて送る(送信は待たない)。呼び出し側の画面が閉じても、最後まで行う。 */
    suspend fun saveMemo(memo: Capture): MemoResult = appScope.async(Dispatchers.IO) {
        val result = try {
            if (memos.add(memo)) MemoResult.Saved else MemoResult.Full
        } catch (e: SQLiteException) {
            Log.w(TAG, "could not save the memo: ${e.javaClass.simpleName}")
            MemoResult.Failed
        }
        if (result == MemoResult.Saved) appScope.launch { museSync.sendMemos() }
        result
    }.await()

    /** 画面を閉じても最後まで終わらせたい保存・通信。 */
    fun launchInApp(block: suspend () -> Unit) { appScope.launch { block() } }

    /**
     * ENG-29: Muse 連携パックの `share_icon` / `normal` 表情、またはユーザー選択画像の変化を監視し、
     * 共有シート(Direct Share)の「咲季に投げる」アイコンを自動更新する。
     */
    private fun observeShareShortcutIcon() {
        appScope.launch(Dispatchers.IO) {
            runCatching { expressionImages.load() }
            runCatching { miniSaki.packStore.load() }
            combine(
                miniSaki.packStore.shareIcon,
                miniSaki.packStore.expressions,
                expressionImages.images,
                personaAvatar.image,
                editorConfig.config,
            ) { packShareIcon, packExprs, userExprs, avatar, editorCfg ->
                ShareShortcutInputs(
                    packShareIcon = packShareIcon,
                    packNormal = packExprs[MiniSakiExpression.NORMAL],
                    userNormal = userExprs[dev.shinano.launcher.domain.Expression.NORMAL],
                    userAvatar = avatar,
                    personaName = editorCfg.persona.name,
                )
            }.collect { inputs ->
                shareShortcutPublisher.publish(
                    packShareIcon = inputs.packShareIcon,
                    packNormal = inputs.packNormal,
                    userNormal = inputs.userNormal,
                    userAvatar = inputs.userAvatar,
                    personaName = inputs.personaName,
                )
            }
        }
    }

    private data class ShareShortcutInputs(
        val packShareIcon: android.graphics.Bitmap?,
        val packNormal: android.graphics.Bitmap?,
        val userNormal: android.graphics.Bitmap?,
        val userAvatar: android.graphics.Bitmap?,
        val personaName: String,
    )

    /** 6.6: アンインストール済みの pkg は起動時に除外して保存し直す。 */
    private fun pruneUninstalledFavorites() {
        appScope.launch {
            appRepository.ready.first { it }
            val favorites = favoritesRepository.favorites.filterNotNull().first()
            val installed = appRepository.apps.value.mapTo(HashSet()) { it.packageName }
            // 列挙が空(一時的な失敗など)のときに全件消さないための保険。
            if (installed.isNotEmpty() && favorites.any { it !in installed }) {
                favoritesRepository.prune(installed)
                Log.i(TAG, "pruned uninstalled favorites")
            }
            // 使用頻度の記録も同じ条件で捨てる(SPEC-v0.2 6.2)。
            if (installed.isNotEmpty()) {
                usageRepository.prune(installed)
                hiddenAppsRepository.prune(installed)
                pruneWidgets(installed)
                customIcons.prune(installed)
            }
        }
    }

    /**
     * PU5: アンインストールされたアプリのポップアップ設定と、提供元が無くなったウィジェットを捨て、ウィジェットの ID を返す(`deleteAppWidgetId`)。
     */
    private suspend fun pruneWidgets(installed: Set<String>) {
        val toDelete = mutableListOf<Int>()
        popupConfigRepository.updateAll { configs ->
            val (afterApps, removedByApps) = PopupConfigs.prune(configs, installed)
            val (afterWidgets, dead) = PopupConfigs.dropDeadWidgets(afterApps, widgetHost::isAlive)
            toDelete += removedByApps + dead
            afterWidgets
        }
        toDelete.forEach(widgetHost::delete)
        if (toDelete.isNotEmpty()) Log.i(TAG, "deleted ${toDelete.size} widget ids")
    }
}
