package dev.shinano.launcher.minisaki.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.BatteryManager
import android.service.notification.StatusBarNotification
import android.util.Log
import dev.shinano.launcher.R
import dev.shinano.launcher.data.AppRepository
import dev.shinano.launcher.data.CaptureStore
import dev.shinano.launcher.data.FavoritesRepository
import dev.shinano.launcher.data.UsageRepository
import dev.shinano.launcher.domain.Captures
import dev.shinano.launcher.minisaki.domain.BatteryAlertKind
import dev.shinano.launcher.minisaki.domain.BatteryGuarantee
import dev.shinano.launcher.minisaki.domain.BuiltInDialoguePack
import dev.shinano.launcher.minisaki.domain.CallEndLogic
import dev.shinano.launcher.minisaki.domain.CallTrackerState
import dev.shinano.launcher.minisaki.domain.DeparturePlanner
import dev.shinano.launcher.minisaki.domain.DialoguePack
import dev.shinano.launcher.minisaki.domain.DialoguePackValidator
import dev.shinano.launcher.minisaki.domain.DialogueSelector
import dev.shinano.launcher.minisaki.domain.DormantAppAuditor
import dev.shinano.launcher.minisaki.domain.DormantAppItem
import dev.shinano.launcher.minisaki.domain.Expression
import dev.shinano.launcher.minisaki.domain.FocusGoal
import dev.shinano.launcher.minisaki.domain.FocusPhase
import dev.shinano.launcher.minisaki.domain.LocationMode
import dev.shinano.launcher.minisaki.domain.MiniSakiConfig
import dev.shinano.launcher.minisaki.domain.MiniSakiEvent
import dev.shinano.launcher.minisaki.domain.MiniSakiEventType
import dev.shinano.launcher.minisaki.domain.MiniSakiState
import dev.shinano.launcher.minisaki.domain.MiniSakiStateMachine
import dev.shinano.launcher.minisaki.domain.MiniSakiUiState
import dev.shinano.launcher.minisaki.domain.NightDndRules
import dev.shinano.launcher.minisaki.domain.OveruseScorer
import dev.shinano.launcher.minisaki.domain.PackCheckResult
import dev.shinano.launcher.minisaki.domain.PendingScreenshot
import dev.shinano.launcher.minisaki.domain.PreflightPlanner
import dev.shinano.launcher.minisaki.domain.PreflightSummary
import dev.shinano.launcher.minisaki.domain.ReviewCard
import dev.shinano.launcher.minisaki.domain.ReviewGrade
import dev.shinano.launcher.minisaki.domain.ReviewScheduler
import dev.shinano.launcher.minisaki.domain.SafeModeGuard
import dev.shinano.launcher.minisaki.domain.ScreenshotClassifier
import dev.shinano.launcher.minisaki.domain.StreakEngine
import dev.shinano.launcher.minisaki.domain.VipReplyTracker
import dev.shinano.launcher.minisaki.domain.VipTrackerState
import dev.shinano.launcher.minisaki.domain.WakeSleepDetector
import dev.shinano.launcher.minisaki.domain.WakeSleepSignal
import dev.shinano.launcher.minisaki.domain.WakeSleepState
import dev.shinano.launcher.minisaki.ui.ShareCaptureActivity
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.UUID

/**
 * ミニ咲季の常駐ランタイム(ENG-12〜ENG-17 統合)。
 *
 * 安定性隔離(ENG-12 7):
 * - 専用 CoroutineScope(SupervisorJob + CoroutineExceptionHandler + 並列度 2 制限)
 * - 起動はホーム初回描画後に遅延実行([startAfterFirstFrame])
 * - 連続 3 回クラッシュでセーフモード自動移行([SafeModeGuard])
 * - キルスイッチ([MiniSakiConfig.enabled])で即座に停止・再開
 * - UI へはイミュータブルな [uiState] のみ公開し、異常時はデフォルト表情・内蔵パックへフォールバック
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MiniSakiRuntime(
    context: Context,
    private val configRepo: MiniSakiConfigRepository,
    val packStore: MiniSakiPackStore,
    val eventStore: MiniSakiEventStore,
    val lifestyleStore: MiniSakiLifestyleStore,
    private val appRepository: AppRepository,
    private val favoritesRepository: FavoritesRepository,
    private val usageRepository: UsageRepository,
    private val captureStore: CaptureStore,
    private val onSendMemos: () -> Unit,
) {
    private val appContext = context.applicationContext
    private val safeModeGuard = SafeModeGuard(appContext)
    private val calendarBridge = CalendarDepartureBridge(appContext)
    private val notifManager = appContext.getSystemService(NotificationManager::class.java)

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.w(TAG, "isolated coroutine failure: ${throwable.javaClass.simpleName}")
        val status = safeModeGuard.recordCrash()
        if (status.safeModeActive) {
            stopSensors()
            _uiState.value = MiniSakiUiState(enabled = false, safeMode = true)
        }
    }

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default.limitedParallelism(2) + exceptionHandler,
    )

    private val stateMutex = Mutex()
    private var machineState = MiniSakiState()
    private var wakeSleepState = WakeSleepState()
    private var callTrackerState = CallTrackerState()
    private var vipTrackerState = VipTrackerState()
    private val lineHistoryMs = HashMap<String, Long>()
    private var currentLineText: String = BuiltInDialoguePack.pack.slots["morning"]?.first()?.text.orEmpty()
    private val preflightNotifiedIds = HashSet<Long>()
    private val departureNotifiedIds = HashSet<Long>()

    // 酷使スコア用メモリ内トラッカー(外部送信しない)
    private var screenOnSinceMs: Long = System.currentTimeMillis()
    private val unlockTimestamps = ArrayDeque<Long>()

    private var started = false
    private var sensorsRegistered = false
    private var lastScannedNfcTag = MutableStateFlow<String?>(null)
    val scannedNfcTag: StateFlow<String?> = lastScannedNfcTag.asStateFlow()

    private val _uiState = MutableStateFlow(MiniSakiUiState(safeMode = safeModeGuard.status().safeModeActive))
    val uiState: StateFlow<MiniSakiUiState> = _uiState.asStateFlow()

    val expressions: StateFlow<Map<Expression, Bitmap>> get() = packStore.expressions
    val activePack: StateFlow<DialoguePack> get() = packStore.activePack
    val pendingPack: StateFlow<DialoguePack?> get() = packStore.pendingPack

    private val homeProbe = HomeNetworkProbe(
        context = appContext,
        endpointProvider = { configRepo.config.value.homeEndpoint },
        onResult = { mode -> dispatch(MiniSakiEvent.LocationChanged(mode)) },
    )

    private val screenshotWatcher = ScreenshotWatcher(appContext) { shot ->
        scope.launch {
            stateMutex.withLock {
                _uiState.value = _uiState.value.copy(pendingScreenshot = shot)
            }
        }
    }

    private val sensorReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!isActive()) return
            val now = System.currentTimeMillis()
            val hour = ZonedDateTime.now().hour
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> onPowerChanged(charging = true, nowMs = now)
                Intent.ACTION_POWER_DISCONNECTED -> onPowerChanged(charging = false, nowMs = now)
                Intent.ACTION_SCREEN_ON -> onScreenChanged(screenOn = true, nowMs = now)
                Intent.ACTION_SCREEN_OFF -> onScreenChanged(screenOn = false, nowMs = now)
                Intent.ACTION_USER_PRESENT -> onUserUnlocked(hour = hour, nowMs = now)
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
                    if (level >= 0) onBatteryUpdate((level * 100) / scale, charging, hour, now)
                }
            }
        }
    }

    /** ホーム初回描画後に呼ぶ遅延起動(ENG-12 7)。 */
    fun startAfterFirstFrame() {
        if (started) return
        started = true
        scope.launch {
            ensureChannels()
            if (!safeModeGuard.beginStartup()) {
                Log.w(TAG, "safe mode active: Mini-Saki startup skipped")
                _uiState.value = MiniSakiUiState(enabled = false, safeMode = true)
                return@launch
            }
            try {
                packStore.load()
                val cfg = configRepo.read()
                val life = lifestyleStore.read()
                val now = System.currentTimeMillis()
                val hour = ZonedDateTime.now().hour
                stateMutex.withLock {
                    val tr = MiniSakiStateMachine.reduce(machineState, MiniSakiEvent.ClockTick(hour), now)
                    machineState = tr.state
                    selectLineLocked(machineState.activeSlot, now)
                    publishLocked(cfg, life.streaks.bestActiveStreak, ReviewScheduler.due(life.reviewCards, now).size)
                }
                safeModeGuard.markHealthy()
                observeConfigAndLifestyle()
                startPeriodicChecks()
            } catch (e: Exception) {
                Log.w(TAG, "startup failed: ${e.javaClass.simpleName}")
                val status = safeModeGuard.recordCrash()
                _uiState.value = MiniSakiUiState(enabled = false, safeMode = status.safeModeActive)
            }
        }
    }

    /** セーフモードを手動解除し、ミニ咲季を再起動する。 */
    fun exitSafeModeAndRestart() {
        safeModeGuard.clearSafeMode()
        started = false
        _uiState.value = _uiState.value.copy(safeMode = false)
        startAfterFirstFrame()
    }

    private fun isActive(): Boolean = configRepo.config.value.enabled && !safeModeGuard.status().safeModeActive

    private fun observeConfigAndLifestyle() {
        scope.launch {
            configRepo.config.collectLatest { cfg ->
                if (cfg.enabled && !safeModeGuard.status().safeModeActive) {
                    startSensors(cfg)
                } else {
                    stopSensors()
                }
                val life = lifestyleStore.snapshot.value
                val now = System.currentTimeMillis()
                stateMutex.withLock {
                    publishLocked(cfg, life.streaks.bestActiveStreak, ReviewScheduler.due(life.reviewCards, now).size)
                }
            }
        }
        scope.launch {
            lifestyleStore.snapshot.collectLatest { life ->
                val now = System.currentTimeMillis()
                stateMutex.withLock {
                    publishLocked(configRepo.config.value, life.streaks.bestActiveStreak, ReviewScheduler.due(life.reviewCards, now).size)
                }
            }
        }
        scope.launch {
            packStore.pendingPack.map { it != null }.distinctUntilChanged().collectLatest {
                val now = System.currentTimeMillis()
                val life = lifestyleStore.snapshot.value
                stateMutex.withLock {
                    publishLocked(configRepo.config.value, life.streaks.bestActiveStreak, ReviewScheduler.due(life.reviewCards, now).size)
                }
            }
        }
    }

    private fun startPeriodicChecks() {
        scope.launch {
            while (true) {
                delay(CHECK_INTERVAL_MS)
                if (isActive()) runTick()
            }
        }
    }

    /** ホーム復帰時にも軽く再評価する。 */
    fun onHomeResumed() {
        if (!isActive()) return
        scope.launch { runTick() }
    }

    private suspend fun runTick() {
        val cfg = configRepo.config.value
        val now = System.currentTimeMillis()
        val zdt = ZonedDateTime.now()
        val hour = zdt.hour

        // 時刻帯更新
        dispatchInternal(MiniSakiEvent.ClockTick(hour), now)

        // M2: 就寝継続チェック
        if (cfg.triggersEnabled) {
            val (nextWs, sig) = WakeSleepDetector.checkSleep(wakeSleepState, hour, now)
            wakeSleepState = nextWs
            if (sig == WakeSleepSignal.SLEEP) {
                dispatchInternal(MiniSakiEvent.SleepDetected(hour), now)
                if (hour in 21..23) {
                    lifestyleStore.update { it.copy(streaks = StreakEngine.recordEarlySleep(it.streaks, LocalDate.now())) }
                }
            }
        }

        // M3: VIP 返信漏れチェック
        if (cfg.vipTrackingEnabled && cfg.vipContacts.isNotEmpty()) {
            val (nextVip, overdue) = VipReplyTracker.checkOverdue(vipTrackerState, cfg.vipOverdueMinutes, now)
            vipTrackerState = nextVip
            if (overdue.isNotEmpty()) {
                dispatchInternal(MiniSakiEvent.VipOverdue(vipTrackerState.pending.size), now)
                val first = overdue.first()
                postGentleNotification(
                    tag = "vip:${first.key}",
                    title = "VIP の連絡が未返信かも",
                    body = "${first.sender} さんからの連絡、${cfg.vipOverdueMinutes}分以上空いてるわよ。",
                )
            }
        }

        // M4: 予定 5 分前プレフライト & 出発デッドライン催促(単発測位)
        if (cfg.preflightEnabled || cfg.departureAdvisorEnabled) {
            val events = calendarBridge.upcomingEvents(now, windowMinutes = 120)
            if (cfg.preflightEnabled) {
                val preflight = PreflightPlanner.findDueEvent(events, now, cfg.preflightLeadMinutes, preflightNotifiedIds)
                if (preflight != null) {
                    preflightNotifiedIds += preflight.eventId
                    val mins = ((preflight.startMs - now) / 60_000L).toInt().coerceAtLeast(0)
                    stateMutex.withLock { _uiState.value = _uiState.value.copy(activePreflight = preflight) }
                    dispatchInternal(MiniSakiEvent.PreflightAlert(preflight.title, mins), now)
                    postGentleNotification(
                        tag = "preflight:${preflight.eventId}",
                        title = "${mins}分後: ${preflight.title}",
                        body = preflight.checklist.joinToString(" / "),
                    )
                }
            }
            if (cfg.departureAdvisorEnabled) {
                // 予定に場所があるときだけ、必要なら単発測位(ENG-12 8)
                val hasLocEvent = events.any { !it.allDay && !it.location.isNullOrBlank() && it.id !in departureNotifiedIds }
                if (hasLocEvent) {
                    val targetWithCoords = events.firstOrNull { !it.allDay && DeparturePlanner.parseCoordinates(it.location) != null }
                    val travelMin = if (targetWithCoords != null) {
                        val dest = DeparturePlanner.parseCoordinates(targetWithCoords.location)
                        val cur = calendarBridge.singleShotLocation()
                        if (cur != null && dest != null) {
                            DeparturePlanner.estimateTravelMinutes(cur.first, cur.second, dest.first, dest.second)
                        } else {
                            cfg.defaultCommuteMinutes
                        }
                    } else {
                        cfg.defaultCommuteMinutes
                    }
                    val advice = DeparturePlanner.evaluate(events, now, travelMin, departureNotifiedIds)
                    if (advice != null) {
                        departureNotifiedIds += advice.eventId
                        dispatchInternal(MiniSakiEvent.DepartureAlert(advice.title, advice.minutesUntilLeave), now)
                        val body = if (advice.minutesUntilLeave <= 0) "もう出発の時間よ！ 準備して！" else "あと約${advice.minutesUntilLeave}分で出発するとちょうどいいわ。"
                        postGentleNotification(tag = "depart:${advice.eventId}", title = "出発の目安: ${advice.title}", body = body)
                    }
                }
            }
        }

        // M4: 端末酷使スコア休憩提案(非強制)
        if (cfg.overuseAlertEnabled && machineState.screenOn) {
            pruneUnlocks(now)
            val continuousMin = ((now - screenOnSinceMs) / 60_000L).toInt().coerceAtLeast(0)
            val (_, topAppMin) = calendarBridge.queryUsageSummary(now, days = 1)
            val score = OveruseScorer.score(continuousMin, unlockTimestamps.size, hour, topAppMin)
            if (score >= cfg.overuseThreshold) {
                dispatchInternal(MiniSakiEvent.OveruseAlert(score), now)
            }
        }
    }

    // ---- センサー登録(NotificationListenerService 生存中に相乗り・新規 Foreground Service は立てない) ----

    @Synchronized
    private fun startSensors(cfg: MiniSakiConfig) {
        if (!sensorsRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_BATTERY_CHANGED)
            }
            runCatching { appContext.registerReceiver(sensorReceiver, filter) }
            sensorsRegistered = true
        }
        if (cfg.triggersEnabled && cfg.homeEndpoint.isNotBlank()) {
            homeProbe.start { network ->
                scope.launch {
                    val mode = homeProbe.evaluate(network)
                    if (mode != LocationMode.UNKNOWN) dispatchInternal(MiniSakiEvent.LocationChanged(mode), System.currentTimeMillis())
                }
            }
        } else {
            homeProbe.stop()
        }
        if (cfg.screenshotBubbleEnabled) {
            screenshotWatcher.start()
        } else {
            screenshotWatcher.stop()
        }
    }

    @Synchronized
    private fun stopSensors() {
        if (sensorsRegistered) {
            runCatching { appContext.unregisterReceiver(sensorReceiver) }
            sensorsRegistered = false
        }
        homeProbe.stop()
        screenshotWatcher.stop()
    }

    // ---- 外部イベントフック(通知リスナー / アプリ起動 / 画面操作) ----

    fun onNotificationPosted(sbn: StatusBarNotification, isConversation: Boolean, sender: String?, waitingCount: Int) {
        if (!isActive()) return
        val cfg = configRepo.config.value
        val now = System.currentTimeMillis()
        scope.launch {
            if (waitingCount > 0) dispatchInternal(MiniSakiEvent.NotifWaitingChanged(waitingCount), now)
            if (cfg.callEndCaptureEnabled && isCallNotification(sbn)) {
                callTrackerState = CallEndLogic.onCallPosted(callTrackerState, sbn.key, now)
            }
            if (cfg.vipTrackingEnabled && cfg.vipContacts.isNotEmpty()) {
                vipTrackerState = VipReplyTracker.onIncoming(vipTrackerState, sbn.key, sbn.packageName, sender, isConversation, cfg.vipContacts, now)
            }
        }
    }

    fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (!isActive()) return
        val cfg = configRepo.config.value
        val now = System.currentTimeMillis()
        scope.launch {
            vipTrackerState = VipReplyTracker.onClearedByKey(vipTrackerState, sbn.key)
            if (cfg.callEndCaptureEnabled) {
                val (nextCalls, shouldPrompt) = CallEndLogic.onCallRemoved(callTrackerState, sbn.key, now)
                callTrackerState = nextCalls
                if (shouldPrompt) {
                    val intent = Intent(appContext, ShareCaptureActivity::class.java).apply {
                        putExtra(ShareCaptureActivity.EXTRA_CALL_MEMO, true)
                        putExtra(ShareCaptureActivity.EXTRA_PREFILL, "[通話メモ] ")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    val pi = PendingIntent.getActivity(appContext, REQUEST_CALL_CAPTURE, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    postGentleNotification(
                        tag = "call_capture:$now",
                        title = "通話おつかれさま！ メモを残す？",
                        body = "タップするとクイックキャプチャが開くわよ。",
                        contentIntent = pi,
                    )
                }
            }
        }
    }

    fun onAppLaunched(packageName: String) {
        if (!isActive()) return
        scope.launch {
            vipTrackerState = VipReplyTracker.onAppOpened(vipTrackerState, packageName)
            if (vipTrackerState.pending.isEmpty() && machineState.vipOverdueCount > 0) {
                dispatchInternal(MiniSakiEvent.VipOverdue(0), System.currentTimeMillis())
            }
        }
    }

    /** M3 夜間 DND + VIP 貫通判定(NotifEditor から呼ばれる)。 */
    fun shouldBypassQuietForVip(packageName: String, sender: String?, isConversation: Boolean, isQuietNow: Boolean): Boolean {
        val cfg = configRepo.config.value
        if (!cfg.enabled) return false
        return NightDndRules.shouldBypassQuiet(cfg.nightDndEnabled, isQuietNow, packageName, sender, isConversation, cfg.vipContacts)
    }

    // ---- ユーザー操作(カード / バブル / 勝負どころ / 復習カード / NFC) ----

    fun setPhase(phase: FocusPhase) {
        dispatch(MiniSakiEvent.PhaseChanged(phase))
    }

    fun toggleFocusGoal(goalId: String) {
        scope.launch {
            var completedNow = false
            configRepo.update { cfg ->
                cfg.copy(
                    focusGoals = cfg.focusGoals.map { g ->
                        if (g.id == goalId) {
                            if (!g.done) completedNow = true
                            g.copy(done = !g.done)
                        } else {
                            g
                        }
                    },
                )
            }
            if (completedNow) {
                lifestyleStore.update { it.copy(streaks = StreakEngine.recordFocusCheckIn(it.streaks, LocalDate.now())) }
                dispatchInternal(MiniSakiEvent.Praise("勝負どころ達成！"), System.currentTimeMillis())
            }
        }
    }

    fun addLocalFocusGoal(title: String) {
        val cleaned = title.trim().take(80)
        if (cleaned.isEmpty()) return
        scope.launch {
            configRepo.update { cfg ->
                if (cfg.focusGoals.size >= 3) cfg else cfg.copy(focusGoals = cfg.focusGoals + FocusGoal(UUID.randomUUID().toString().take(8), cleaned))
            }
        }
    }

    fun removeFocusGoal(goalId: String) {
        scope.launch {
            configRepo.update { cfg -> cfg.copy(focusGoals = cfg.focusGoals.filterNot { it.id == goalId }) }
        }
    }

    /** 直近の誤検知に wrong 印をつける(ENG-12 6 / ENG-15)。 */
    fun markLastEventWrong() {
        scope.launch {
            val type = stateMutex.withLock { machineState.lastEventType } ?: return@launch
            eventStore.markLastWrong(type)
            dispatchInternal(MiniSakiEvent.MarkWrong(type), System.currentTimeMillis())
        }
    }

    fun dismissPreflight() {
        scope.launch {
            stateMutex.withLock { _uiState.value = _uiState.value.copy(activePreflight = null) }
        }
    }

    fun handleScreenshotSaveMemo() {
        scope.launch {
            val shot = stateMutex.withLock {
                val s = _uiState.value.pendingScreenshot
                _uiState.value = _uiState.value.copy(pendingScreenshot = null)
                s
            } ?: return@launch
            val capture = Captures.create(ScreenshotClassifier.memoText(shot.displayName), System.currentTimeMillis())
            if (capture != null && captureStore.add(capture)) onSendMemos()
            eventStore.record(MiniSakiEventType.SCREENSHOT_SAVED)
        }
    }

    fun handleScreenshotReviewLater() {
        scope.launch {
            val shot = stateMutex.withLock {
                val s = _uiState.value.pendingScreenshot
                _uiState.value = _uiState.value.copy(pendingScreenshot = null)
                s
            } ?: return@launch
            val now = System.currentTimeMillis()
            val card = ReviewCard(
                id = "shot_${now}",
                front = "スクショ確認: ${shot.displayName.take(80)}",
                back = "端末のギャラリーでスクリーンショットを確認・整理する",
                nextDueMs = now + 2L * 60 * 60 * 1000,
            )
            lifestyleStore.update { it.copy(reviewCards = (it.reviewCards + card).takeLast(100)) }
            eventStore.record(MiniSakiEventType.SCREENSHOT_REVIEW)
        }
    }

    fun dismissScreenshotBubble() {
        scope.launch {
            stateMutex.withLock { _uiState.value = _uiState.value.copy(pendingScreenshot = null) }
            eventStore.record(MiniSakiEventType.SCREENSHOT_DISMISSED)
        }
    }

    fun gradeReviewCard(cardId: String, grade: ReviewGrade) {
        scope.launch {
            val now = System.currentTimeMillis()
            lifestyleStore.update { snap ->
                snap.copy(reviewCards = snap.reviewCards.map { if (it.id == cardId) ReviewScheduler.grade(it, grade, now) else it })
            }
            eventStore.record(MiniSakiEventType.REVIEW_DONE)
            if (grade != ReviewGrade.AGAIN) dispatchInternal(MiniSakiEvent.Praise("復習完了！"), now)
        }
    }

    fun addLocalReviewCard(front: String, back: String) {
        val f = front.trim().take(160)
        val b = back.trim().take(300)
        if (f.isEmpty() || b.isEmpty()) return
        scope.launch {
            val now = System.currentTimeMillis()
            val card = ReviewCard(id = "local_${now}", front = f, back = b, nextDueMs = now)
            lifestyleStore.update { it.copy(reviewCards = (it.reviewCards + card).takeLast(100)) }
        }
    }

    fun recordInputEvent(type: MiniSakiEventType) {
        scope.launch { eventStore.record(type) }
    }

    fun rememberLastScannedNfcTag(uidHex: String) {
        lastScannedNfcTag.value = uidHex
    }

    /** M4: 休眠アプリ監査(ENG-16)。 */
    suspend fun auditDormantApps(): List<DormantAppItem> {
        val cfg = configRepo.config.value
        val now = System.currentTimeMillis()
        val (sysLastUsed, _) = calendarBridge.queryUsageSummary(now, days = cfg.dormantDays.coerceAtLeast(30) * 2)
        eventStore.record(MiniSakiEventType.DORMANT_AUDIT, now)
        return DormantAppAuditor.findDormant(
            apps = appRepository.apps.value,
            favorites = favoritesRepository.favorites.value.orEmpty().toSet(),
            ignored = cfg.dormantIgnoredPackages,
            usage = usageRepository.usage.value,
            systemLastUsedMs = sysLastUsed,
            nowMs = now,
            dormantDays = cfg.dormantDays,
        )
    }

    // ---- M3 / ENG-17: Muse 同期の受け口 ----

    suspend fun buildEventReport(): PersonaEventReport {
        val cfg = configRepo.read()
        val life = lifestyleStore.read()
        return eventStore.aggregate(
            nowMs = System.currentTimeMillis(),
            appliedPackVersion = cfg.appliedPackVersion,
            rejectedPacks = cfg.declinedPacks,
            streaks = life.streaks.toMap(),
            focusCompleted = life.streaks.totalFocusCompleted,
        )
    }

    suspend fun receivePackProposal(
        packJson: String,
        manifestJson: String?,
        expressionBytes: Map<String, ByteArray>,
    ): String {
        val cfg = configRepo.read()
        val result = packStore.stagePending(packJson, manifestJson, expressionBytes)
        return when (result) {
            is PackCheckResult.Ok -> {
                val v = result.pack.version
                if (v == cfg.appliedPackVersion || cfg.declinedPacks[v] == "DECLINED") {
                    packStore.clearPending()
                    "台詞パックは最新です"
                } else {
                    configRepo.update { it.copy(pendingPackVersion = v, pendingPackNote = result.pack.note) }
                    "新しい台詞パック(v$v)が届きました"
                }
            }
            is PackCheckResult.Rejected -> {
                result.version?.let { v -> configRepo.update { it.withDeclinedPack(v, result.code) } }
                "台詞パックを適用できませんでした(${result.code})"
            }
        }
    }

    suspend fun approvePendingPack(): Boolean {
        val approved = packStore.approvePending() ?: return false
        configRepo.update { cfg ->
            cfg.copy(
                previousPackVersion = cfg.appliedPackVersion.takeIf { it > 0 },
                appliedPackVersion = approved.version,
                appliedPackNote = approved.note,
                pendingPackVersion = null,
                pendingPackNote = "",
            )
        }
        val now = System.currentTimeMillis()
        stateMutex.withLock {
            selectLineLocked(machineState.activeSlot, now)
            val life = lifestyleStore.snapshot.value
            publishLocked(configRepo.config.value, life.streaks.bestActiveStreak, ReviewScheduler.due(life.reviewCards, now).size)
        }
        return true
    }

    suspend fun declinePendingPack() {
        val pendingVersion = configRepo.read().pendingPackVersion
        packStore.clearPending()
        if (pendingVersion != null) {
            configRepo.update { it.copy(pendingPackVersion = null, pendingPackNote = "").withDeclinedPack(pendingVersion, "DECLINED") }
        }
    }

    suspend fun rollbackPack() {
        val rolled = packStore.rollback()
        configRepo.update { cfg ->
            val current = cfg.appliedPackVersion
            val nextCfg = cfg.copy(
                appliedPackVersion = if (rolled === BuiltInDialoguePack.pack) 0 else rolled.version,
                appliedPackNote = rolled.note,
                previousPackVersion = null,
            )
            if (current > 0) nextCfg.withDeclinedPack(current, "DECLINED") else nextCfg
        }
    }

    suspend fun applySyncedBriefing(focusGoals: List<FocusGoal>, weeklyChallenge: String, cards: List<ReviewCard>) {
        configRepo.update { cfg ->
            val existingDone = cfg.focusGoals.associate { it.id to it.done }
            val mergedGoals = focusGoals.take(3).map { g -> g.copy(done = existingDone[g.id] == true) }
            cfg.copy(
                focusGoals = if (mergedGoals.isNotEmpty()) mergedGoals else cfg.focusGoals,
                weeklyChallengeTitle = weeklyChallenge.ifBlank { cfg.weeklyChallengeTitle },
            )
        }
        if (cards.isNotEmpty()) {
            val now = System.currentTimeMillis()
            lifestyleStore.update { it.copy(reviewCards = ReviewScheduler.mergeSynced(it.reviewCards, cards, now)) }
        }
    }

    // ---- 内部イベント処理 ----

    private fun dispatch(event: MiniSakiEvent) {
        if (!isActive()) return
        scope.launch { dispatchInternal(event, System.currentTimeMillis()) }
    }

    private suspend fun dispatchInternal(event: MiniSakiEvent, nowMs: Long) {
        val cfg = configRepo.config.value
        val life = lifestyleStore.snapshot.value
        stateMutex.withLock {
            val tr = MiniSakiStateMachine.reduce(machineState, event, nowMs)
            machineState = tr.state
            tr.recordedEvent?.let { eventStore.record(it, nowMs) }
            if (tr.slotChanged || currentLineText.isEmpty()) {
                selectLineLocked(machineState.activeSlot, nowMs)
            }
            publishLocked(cfg, life.streaks.bestActiveStreak, ReviewScheduler.due(life.reviewCards, nowMs).size)
        }
    }

    private fun onPowerChanged(charging: Boolean, nowMs: Long) {
        scope.launch {
            wakeSleepState = WakeSleepDetector.onPowerChanged(wakeSleepState, charging, nowMs)
            dispatchInternal(MiniSakiEvent.ChargingChanged(charging, machineState.batteryPct), nowMs)
        }
    }

    private fun onScreenChanged(screenOn: Boolean, nowMs: Long) {
        scope.launch {
            wakeSleepState = WakeSleepDetector.onScreenChanged(wakeSleepState, screenOn, nowMs)
            if (screenOn) screenOnSinceMs = nowMs
            dispatchInternal(MiniSakiEvent.ScreenChanged(screenOn), nowMs)
        }
    }

    private fun onUserUnlocked(hour: Int, nowMs: Long) {
        scope.launch {
            unlockTimestamps.addLast(nowMs)
            pruneUnlocks(nowMs)
            val cfg = configRepo.config.value
            if (!cfg.triggersEnabled) return@launch
            val (nextWs, sig) = WakeSleepDetector.onUserPresent(wakeSleepState, hour, nowMs)
            wakeSleepState = nextWs
            if (sig == WakeSleepSignal.WAKE_UP) {
                dispatchInternal(MiniSakiEvent.WakeUpDetected(hour), nowMs)
                if (hour in 4..8) {
                    lifestyleStore.update { it.copy(streaks = StreakEngine.recordEarlyWake(it.streaks, LocalDate.now())) }
                }
            }
        }
    }

    private fun onBatteryUpdate(pct: Int, charging: Boolean, hour: Int, nowMs: Long) {
        scope.launch {
            val cfg = configRepo.config.value
            dispatchInternal(MiniSakiEvent.ChargingChanged(charging, pct), nowMs)
            if (!cfg.batteryGuaranteeEnabled) return@launch
            val kind = BatteryGuarantee.evaluate(
                batteryPct = pct,
                charging = charging,
                hour = hour,
                upcomingDeparture = machineState.focusPhase == FocusPhase.COMMUTE,
                minPct = cfg.batteryMinPct,
                preSleepPct = cfg.batteryPreSleepPct,
            )
            if (kind != BatteryAlertKind.NONE) {
                dispatchInternal(MiniSakiEvent.BatteryAlert(pct), nowMs)
            }
        }
    }

    private fun pruneUnlocks(nowMs: Long) {
        while (unlockTimestamps.isNotEmpty() && nowMs - unlockTimestamps.first() > 60L * 60 * 1000) {
            unlockTimestamps.removeFirst()
        }
    }

    private fun selectLineLocked(slot: dev.shinano.launcher.minisaki.domain.DialogueSlot, nowMs: Long) {
        val pack = packStore.activePack.value
        val picked = DialogueSelector.pick(pack, slot, lineHistoryMs, nowMs)
            ?: DialogueSelector.pick(BuiltInDialoguePack.pack, slot, lineHistoryMs, nowMs)
        if (picked != null) {
            lineHistoryMs[picked.id] = nowMs
            currentLineText = picked.text
            machineState = machineState.copy(expression = picked.expression)
        }
    }

    private fun publishLocked(cfg: MiniSakiConfig, streakDays: Int, dueReviews: Int) {
        val cur = _uiState.value
        _uiState.value = cur.copy(
            enabled = cfg.enabled && !safeModeGuard.status().safeModeActive,
            safeMode = safeModeGuard.status().safeModeActive,
            expression = machineState.expression,
            slot = machineState.activeSlot,
            line = currentLineText,
            badge = machineState.badgeText,
            focusPhase = machineState.focusPhase,
            locationMode = machineState.locationMode,
            timeBand = machineState.timeBand,
            streakDays = streakDays,
            focusGoals = cfg.focusGoals,
            dueReviews = dueReviews,
            lastEventType = machineState.lastEventType,
            packVersion = cfg.appliedPackVersion,
            hasPendingPack = cfg.pendingPackVersion != null && packStore.pendingPack.value != null,
        )
    }

    private fun isCallNotification(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        val template = n.extras.getCharSequence(Notification.EXTRA_TEMPLATE)?.toString().orEmpty()
        return n.category == Notification.CATEGORY_CALL || template.endsWith("CallStyle")
    }

    private fun ensureChannels() {
        val ch = NotificationChannel(CHANNEL_ID, "ミニ咲季のリマインド", NotificationManager.IMPORTANCE_DEFAULT)
        notifManager.createNotificationChannel(ch)
    }

    private fun postGentleNotification(tag: String, title: String, body: String, contentIntent: PendingIntent? = null) {
        if (!notifManager.areNotificationsEnabled()) return
        val b = Notification.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_persona)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setAutoCancel(true)
        if (contentIntent != null) b.setContentIntent(contentIntent)
        runCatching { notifManager.notify(tag, NOTIF_ID, b.build()) }
    }

    private companion object {
        const val TAG = "MiniSakiRuntime"
        const val CHANNEL_ID = "mini_saki_reminders"
        const val NOTIF_ID = 301
        const val REQUEST_CALL_CAPTURE = 0x5401
        const val CHECK_INTERVAL_MS = 60_000L
    }
}
