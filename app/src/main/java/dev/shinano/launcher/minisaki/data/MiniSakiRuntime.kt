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
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.StatFs
import android.service.notification.StatusBarNotification
import android.util.Log
import dev.shinano.launcher.R
import dev.shinano.launcher.data.AppRepository
import dev.shinano.launcher.data.CaptureStore
import dev.shinano.launcher.data.FavoritesRepository
import dev.shinano.launcher.data.UsageRepository
import dev.shinano.launcher.domain.Captures
import dev.shinano.launcher.minisaki.autonomy.ActionLogEntry
import dev.shinano.launcher.minisaki.autonomy.ApprovalBundler
import dev.shinano.launcher.minisaki.autonomy.ApprovalDecisionPayload
import dev.shinano.launcher.minisaki.autonomy.ApprovalQueueItem
import dev.shinano.launcher.minisaki.autonomy.ApprovalQueueStore
import dev.shinano.launcher.minisaki.autonomy.AutonomyLevel
import dev.shinano.launcher.minisaki.autonomy.AutonomyStateStore
import dev.shinano.launcher.minisaki.autonomy.BatteryBudgetState
import dev.shinano.launcher.minisaki.autonomy.BatteryEfficiencyGuard
import dev.shinano.launcher.minisaki.autonomy.BudgetDecision
import dev.shinano.launcher.minisaki.autonomy.BuiltInPlaybook
import dev.shinano.launcher.minisaki.autonomy.CaptureTriagePlanner
import dev.shinano.launcher.minisaki.autonomy.DailyBudgetState
import dev.shinano.launcher.minisaki.autonomy.EveningInventoryBuilder
import dev.shinano.launcher.minisaki.autonomy.EveningInventoryDraft
import dev.shinano.launcher.minisaki.autonomy.InterventionBudget
import dev.shinano.launcher.minisaki.autonomy.MeasurementCategory
import dev.shinano.launcher.minisaki.autonomy.MeasurementPayload
import dev.shinano.launcher.minisaki.autonomy.MeasurementPolicy
import dev.shinano.launcher.minisaki.autonomy.MeasurementStore
import dev.shinano.launcher.minisaki.autonomy.MeasurementValidator
import dev.shinano.launcher.minisaki.autonomy.NotifDedupCache
import dev.shinano.launcher.minisaki.autonomy.OutcomeKind
import dev.shinano.launcher.minisaki.autonomy.PendingA2Item
import dev.shinano.launcher.minisaki.autonomy.Playbook
import dev.shinano.launcher.minisaki.autonomy.PlaybookCheckResult
import dev.shinano.launcher.minisaki.autonomy.PlaybookStore
import dev.shinano.launcher.minisaki.autonomy.PowerMode
import dev.shinano.launcher.minisaki.autonomy.RoutineExecutor
import dev.shinano.launcher.minisaki.autonomy.RoutineRunState
import dev.shinano.launcher.minisaki.autonomy.RoutineRunStatus
import dev.shinano.launcher.minisaki.autonomy.StepOutcome
import dev.shinano.launcher.minisaki.autonomy.TrustEngine
import dev.shinano.launcher.minisaki.autonomy.VipReplyDraft
import dev.shinano.launcher.minisaki.autonomy.VipReplyDraftBuilder
import dev.shinano.launcher.minisaki.domain.BatteryAlertKind
import dev.shinano.launcher.minisaki.domain.BatteryGuarantee
import dev.shinano.launcher.minisaki.domain.BuiltInDialoguePack
import dev.shinano.launcher.minisaki.domain.CallEndLogic
import dev.shinano.launcher.minisaki.domain.CallTrackerState
import dev.shinano.launcher.minisaki.domain.DeparturePlanner
import dev.shinano.launcher.minisaki.domain.DialoguePack
import dev.shinano.launcher.minisaki.domain.DialoguePackValidator
import dev.shinano.launcher.minisaki.domain.DialogueSelector
import dev.shinano.launcher.minisaki.domain.DialogueSlot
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
 * ミニ咲季の常駐ランタイム(ENG-12〜ENG-24 統合)。
 *
 * 安定性・省電力隔離(ENG-12 7 / ENG-24):
 * - 専用 CoroutineScope(SupervisorJob + 例外ハンドラ + 並列度 2 制限)
 * - ホーム初回描画後に遅延起動([startAfterFirstFrame])＋連続 3 回クラッシュでセーフモード自動無効化
 * - ポーリングループ廃止: イベント駆動(画面 ON / ホーム復帰 / 充電 / 電池変化 / 通知)＋デバウンスのみ
 * - 低電池縮退(20% 以下で間隔 3 倍＋自動送信停止、10% 以下で緊急以外停止)
 * - M5〜M11: 行動パック検証＆差分承認、単一キュー＋ステップ再開＋介入予算、A2 仕分け/返信下書き/夜棚卸し、信頼昇降格、D0〜D2 実測回収
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MiniSakiRuntime(
    context: Context,
    private val configRepo: MiniSakiConfigRepository,
    val packStore: MiniSakiPackStore,
    val playbookStore: PlaybookStore,
    val autonomyStore: AutonomyStateStore,
    val measurementStore: MeasurementStore,
    val approvalStore: ApprovalQueueStore,
    val eventStore: MiniSakiEventStore,
    val lifestyleStore: MiniSakiLifestyleStore,
    private val appRepository: AppRepository,
    private val favoritesRepository: FavoritesRepository,
    private val usageRepository: UsageRepository,
    private val captureStore: CaptureStore,
    private val onSendMemos: () -> Unit,
    private val onSyncApprovals: () -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val safeModeGuard = SafeModeGuard(appContext)
    private val calendarBridge = CalendarDepartureBridge(appContext)
    private val notifManager = appContext.getSystemService(NotificationManager::class.java)
    private val connectivityManager = appContext.getSystemService(ConnectivityManager::class.java)
    private val notifDedup = NotifDedupCache()

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.w(TAG, "isolated coroutine failure: ${throwable.javaClass.simpleName}")
        runCatching {
            measurementStore.updateD0(LocalDate.now().toString()) { it.copy(crashes = it.crashes + 1) }
        }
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
    private val routineQueueMutex = Mutex()
    private var machineState = MiniSakiState()
    private var wakeSleepState = WakeSleepState()
    private var callTrackerState = CallTrackerState()
    private var vipTrackerState = VipTrackerState()
    private var dailyBudgetState = DailyBudgetState()
    private var batteryBudgetState = BatteryBudgetState()
    private var powerMode = PowerMode.NORMAL
    private val lineHistoryMs = HashMap<String, Long>()
    private var currentLineText: String = BuiltInDialoguePack.pack.slots["morning"]?.first()?.text.orEmpty()
    private var lastRoutineResultLine: String? = null
    private var lastRoutineReasonLine: String? = null
    private var latestEveningInventory: EveningInventoryDraft? = null
    private val preflightNotifiedIds = HashSet<Long>()
    private val departureNotifiedIds = HashSet<Long>()

    private var screenOnSinceMs: Long = System.currentTimeMillis()
    private val unlockTimestamps = ArrayDeque<Long>()

    private var started = false
    private var sensorsRegistered = false
    private val lastScannedNfcTag = MutableStateFlow<String?>(null)
    val scannedNfcTag: StateFlow<String?> = lastScannedNfcTag.asStateFlow()

    private val _uiState = MutableStateFlow(MiniSakiUiState(safeMode = safeModeGuard.status().safeModeActive))
    val uiState: StateFlow<MiniSakiUiState> = _uiState.asStateFlow()

    private val _pendingA2Items = MutableStateFlow<List<PendingA2Item>>(emptyList())
    val pendingA2Items: StateFlow<List<PendingA2Item>> = _pendingA2Items.asStateFlow()

    private val _approvalCards = MutableStateFlow<List<ApprovalQueueItem>>(emptyList())
    val approvalCards: StateFlow<List<ApprovalQueueItem>> = _approvalCards.asStateFlow()

    private val _vipDrafts = MutableStateFlow<List<VipReplyDraft>>(emptyList())
    val vipDrafts: StateFlow<List<VipReplyDraft>> = _vipDrafts.asStateFlow()

    private val _recentLogs = MutableStateFlow<List<ActionLogEntry>>(emptyList())
    val recentLogs: StateFlow<List<ActionLogEntry>> = _recentLogs.asStateFlow()

    val expressions: StateFlow<Map<Expression, Bitmap>> get() = packStore.expressions
    val activePack: StateFlow<DialoguePack> get() = packStore.activePack
    val pendingPack: StateFlow<DialoguePack?> get() = packStore.pendingPack
    val activePlaybook: StateFlow<Playbook> get() = playbookStore.active
    val pendingPlaybook: StateFlow<Playbook?> get() = playbookStore.pending

    private val homeProbe = HomeNetworkProbe(
        context = appContext,
        endpointProvider = { configRepo.config.value.homeEndpoint },
        onResult = { mode ->
            dispatch(MiniSakiEvent.LocationChanged(mode))
            if (mode == LocationMode.HOME) enqueueRoutine("homecoming")
            else if (mode == LocationMode.AWAY) enqueueRoutine("departure")
        },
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

    /** ホーム初回描画後に呼ぶ遅延起動(ENG-12 7)。ポーリングは立てない(ENG-24)。 */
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
                playbookStore.load()
                _recentLogs.value = autonomyStore.recentLogs(30)
                _approvalCards.value = approvalStore.pendingItems()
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
                if (cfg.enabled) resumeIncompleteRoutines()
            } catch (e: Exception) {
                Log.w(TAG, "startup failed: ${e.javaClass.simpleName}")
                val status = safeModeGuard.recordCrash()
                _uiState.value = MiniSakiUiState(enabled = false, safeMode = status.safeModeActive)
            }
        }
    }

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
                publishSnapshot()
            }
        }
        scope.launch {
            lifestyleStore.snapshot.collectLatest { publishSnapshot() }
        }
        scope.launch {
            packStore.pendingPack.map { it != null }.distinctUntilChanged().collectLatest { publishSnapshot() }
        }
        scope.launch {
            playbookStore.pending.map { it != null }.distinctUntilChanged().collectLatest { publishSnapshot() }
        }
    }

    /** M11: ホーム復帰時(画面 ON 相乗り)のみデバウンス付きでイベント駆動チェックを行う。 */
    fun onHomeResumed() {
        if (!isActive()) return
        scope.launch { runEventDrivenCheck(isEmergency = false) }
    }

    private suspend fun runEventDrivenCheck(isEmergency: Boolean) {
        val now = System.currentTimeMillis()
        if (!BatteryEfficiencyGuard.shouldRunTick(batteryBudgetState, powerMode, now, isEmergency)) return
        val today = LocalDate.now()
        batteryBudgetState = BatteryEfficiencyGuard.recordWakeup(batteryBudgetState, today.toEpochDay(), now)
        val cfg = configRepo.config.value
        val zdt = ZonedDateTime.now()
        val hour = zdt.hour

        if (cfg.measurementPolicy.d0Enabled) {
            measurementStore.updateD0(today.toString(), now) {
                it.copy(
                    wakeupCount = batteryBudgetState.wakeupsToday,
                    shinanoBatteryBand = MeasurementValidator.batteryDeltaBand(
                        BatteryEfficiencyGuard.estimateDailyDrainPct(batteryBudgetState.wakeupsToday, batteryBudgetState.syncBatchesToday, (batteryBudgetState.syncBytesToday / 1024).toInt()),
                    ),
                )
            }
        }

        dispatchInternal(MiniSakiEvent.ClockTick(hour), now)

        // M2: 就寝継続チェック
        if (cfg.triggersEnabled) {
            val (nextWs, sig) = WakeSleepDetector.checkSleep(wakeSleepState, hour, now)
            wakeSleepState = nextWs
            if (sig == WakeSleepSignal.SLEEP) {
                dispatchInternal(MiniSakiEvent.SleepDetected(hour), now)
                if (cfg.measurementPolicy.d1Enabled) {
                    measurementStore.updateD1(today.toString(), now) { it.copy(sleepBand = MeasurementValidator.timeBand(hour)) }
                }
                if (hour in 21..23) {
                    lifestyleStore.update { it.copy(streaks = StreakEngine.recordEarlySleep(it.streaks, today)) }
                }
                enqueueRoutine("sleep")
            }
        }

        // 省電力 CRITICAL(10%以下)なら緊急以外のチェックを止める(M11)
        if (powerMode == PowerMode.CRITICAL && !isEmergency) {
            publishSnapshot()
            return
        }

        // M3: VIP 返信漏れチェック ＋ M7 VIP 返信下書き(A0)
        if (cfg.vipTrackingEnabled && cfg.vipContacts.isNotEmpty()) {
            val (nextVip, overdue) = VipReplyTracker.checkOverdue(vipTrackerState, cfg.vipOverdueMinutes, now)
            vipTrackerState = nextVip
            if (overdue.isNotEmpty()) {
                _vipDrafts.value = VipReplyDraftBuilder.build(
                    vipTrackerState.pending.values.toList(),
                    isBusy = machineState.focusPhase == FocusPhase.FOCUS || machineState.focusPhase == FocusPhase.COMMUTE,
                    nowMs = now,
                )
                dispatchInternal(MiniSakiEvent.VipOverdue(vipTrackerState.pending.size), now)
                val first = overdue.first()
                postGentleNotification(
                    tag = "vip:${first.key}",
                    title = "VIP の連絡が未返信かも",
                    body = "${first.sender} さんからの連絡、${cfg.vipOverdueMinutes}分以上空いてるわよ。返信の下書きを用意してあるわ。",
                )
            }
        }

        // M4: 予定 5 分前プレフライト & 出発デッドライン催促(単発測位)
        if ((cfg.preflightEnabled || cfg.departureAdvisorEnabled) && powerMode == PowerMode.NORMAL) {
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
                        enqueueRoutine("departure")
                    }
                }
            }
        }

        // M4: 端末酷使スコア休憩提案(非強制)
        if (cfg.overuseAlertEnabled && machineState.screenOn && powerMode == PowerMode.NORMAL) {
            pruneUnlocks(now)
            val continuousMin = ((now - screenOnSinceMs) / 60_000L).toInt().coerceAtLeast(0)
            val (_, topAppMin) = calendarBridge.queryUsageSummary(now, days = 1)
            val score = OveruseScorer.score(continuousMin, unlockTimestamps.size, hour, topAppMin)
            if (score >= cfg.overuseThreshold) {
                dispatchInternal(MiniSakiEvent.OveruseAlert(score), now)
            }
        }

        // M7: 未仕分けメモがあれば日中仕分けルーチンを静かに実行(A0 下書き + A2 承認待ち束ね)
        if (powerMode == PowerMode.NORMAL && captureStore.count.value > 0) {
            enqueueRoutine("daytime_triage")
        }

        // M9: D2 ストレージ帯など軽量更新
        if (cfg.measurementPolicy.d2Enabled) {
            val freeGb = runCatching { StatFs(appContext.filesDir.path).availableBytes / (1024L * 1024L * 1024L) }.getOrDefault(10L)
            measurementStore.updateD2(today.toString(), now) { it.copy(storageFreeBand = MeasurementValidator.storageFreeBandGb(freeGb)) }
        }

        publishSnapshot()
    }

    // ---- M6 ルーチン実行系(単一実行キュー・冪等キー・ステップ再開・介入予算) ----

    fun runManualRoutine(trigger: String) {
        if (!isActive()) return
        enqueueRoutine(trigger, forceManual = true)
    }

    private fun enqueueRoutine(trigger: String, forceManual: Boolean = false) {
        scope.launch {
            routineQueueMutex.withLock {
                val cfg = configRepo.config.value
                val pb = playbookStore.active.value
                val today = LocalDate.now()
                val now = System.currentTimeMillis()
                val hour = ZonedDateTime.now().hour
                val isEmergency = trigger == "low_battery"
                val isQuiet = (hour >= 22 || hour <= 5) && !isEmergency && !forceManual

                val matching = pb.routines.filter { it.trigger == trigger }.sortedByDescending { it.priority }
                for (routine in matching) {
                    if (!forceManual && !BatteryEfficiencyGuard.allowsRoutine(powerMode, routine.priority, isEmergency)) continue
                    val bucket = if (forceManual) "manual_${now / 1000L}" else "${hour / 2}"
                    val idempKey = RoutineExecutor.idempotencyKey(routine.id, today.toEpochDay(), bucket)
                    val existing = autonomyStore.findRun(idempKey)
                    if (existing != null && existing.status in setOf(RoutineRunStatus.COMPLETED, RoutineRunStatus.RECOVERED)) continue

                    val isA2 = routine.steps.any { it.level == AutonomyLevel.A2 }
                    if (!forceManual) {
                        val (nextBudget, decision) = InterventionBudget.evaluate(
                            state = dailyBudgetState,
                            budget = pb.budget,
                            todayEpochDay = today.toEpochDay(),
                            nowMs = now,
                            isEmergency = isEmergency,
                            isA2Approval = isA2,
                            isQuietHours = isQuiet,
                            benefitScore = routine.benefitScore,
                            interruptCost = routine.interruptCost,
                            repromptKey = routine.id,
                        )
                        dailyBudgetState = nextBudget
                        if (decision is BudgetDecision.Suppress) {
                            Log.d(TAG, "routine ${routine.id} suppressed: ${decision.reason}")
                            continue
                        }
                    }

                    val initial = existing ?: RoutineRunState(
                        runId = UUID.randomUUID().toString().take(8),
                        idempotencyKey = idempKey,
                        routineId = routine.id,
                        routineName = routine.name,
                        playbookVersion = pb.version,
                        trigger = trigger,
                        startedAtMs = now,
                        updatedAtMs = now,
                    )
                    executeRoutineLocked(routine, initial, cfg)
                }
            }
        }
    }

    private suspend fun resumeIncompleteRoutines() {
        routineQueueMutex.withLock {
            val incomplete = autonomyStore.incompleteRuns()
            if (incomplete.isEmpty()) return
            val pb = playbookStore.active.value
            val cfg = configRepo.config.value
            for (run in incomplete) {
                val routine = pb.routines.firstOrNull { it.id == run.routineId } ?: continue
                executeRoutineLocked(routine, run, cfg)
            }
        }
    }

    private suspend fun executeRoutineLocked(
        routine: dev.shinano.launcher.minisaki.autonomy.PlaybookRoutine,
        initial: RoutineRunState,
        cfg: MiniSakiConfig,
    ) {
        val startMs = System.currentTimeMillis()
        val prevPhase = machineState.focusPhase
        val statsMap = autonomyStore.outcomeSummary(startMs - 14L * 24 * 60 * 60 * 1000)
        val curTrust = cfg.routineTrustLevels[routine.id] ?: AutonomyLevel.A1
        val effectiveMax = TrustEngine.evaluateLevel(curTrust, routine.maxLevel, statsMap[routine.id])

        val finished = RoutineExecutor.execute(
            routine = routine,
            initial = initial,
            effectiveMaxLevel = effectiveMax,
            nowMs = { System.currentTimeMillis() },
            onStepPersist = { autonomyStore.saveRun(it) },
            onLog = { entry -> autonomyStore.appendLog(entry) },
            executeAction = { action, params, level -> runAllowedAction(action, params, level, cfg) },
            rollbackAction = {
                scope.launch { dispatchInternal(MiniSakiEvent.PhaseChanged(prevPhase), System.currentTimeMillis()) }
            },
        )

        val elapsed = System.currentTimeMillis() - startMs
        val todayStr = LocalDate.now().toString()
        val outcomeKind = when (finished.status) {
            RoutineRunStatus.COMPLETED -> OutcomeKind.SUCCESS
            RoutineRunStatus.RECOVERED -> OutcomeKind.RECOVERED
            RoutineRunStatus.FAILED, RoutineRunStatus.ROLLED_BACK -> OutcomeKind.FAILED
            else -> null
        }
        outcomeKind?.let { autonomyStore.recordOutcome(routine.id, it) }

        if (cfg.measurementPolicy.d0Enabled) {
            measurementStore.updateD0(todayStr) { d0 ->
                d0.copy(
                    routineSuccess = d0.routineSuccess + if (finished.status == RoutineRunStatus.COMPLETED) 1 else 0,
                    routineRecovered = d0.routineRecovered + if (finished.status == RoutineRunStatus.RECOVERED) 1 else 0,
                    routineFailed = d0.routineFailed + if (finished.status == RoutineRunStatus.FAILED || finished.status == RoutineRunStatus.ROLLED_BACK) 1 else 0,
                    interventions = d0.interventions + if (finished.summaryLine.isNotBlank()) 1 else 0,
                    routineLatencyBand = MeasurementValidator.latencyBandMs(elapsed),
                )
            }
        }

        // M8: 評価後の信頼レベルを反映(昇格/降格、A3 には絶対に上げない)
        if (effectiveMax != curTrust) {
            configRepo.update { it.copy(routineTrustLevels = it.routineTrustLevels + (routine.id to effectiveMax)) }
        }

        lastRoutineResultLine = finished.summaryLine.takeIf { it.isNotBlank() }
        lastRoutineReasonLine = finished.reason.takeIf { it.isNotBlank() }
        _recentLogs.value = autonomyStore.recentLogs(30)
        publishSnapshot()
    }

    private fun runAllowedAction(
        action: String,
        params: Map<String, String>,
        level: AutonomyLevel,
        cfg: MiniSakiConfig,
    ): StepOutcome {
        val now = System.currentTimeMillis()
        return when (action) {
            "set_phase" -> {
                val phase = params["phase"]?.let(FocusPhase::fromKey) ?: FocusPhase.NORMAL
                scope.launch { dispatchInternal(MiniSakiEvent.PhaseChanged(phase), now) }
                StepOutcome.Ok("フェーズを「${phase.label}」に設定")
            }
            "pick_dialogue" -> {
                val slot = params["slot"]?.let(DialogueSlot::fromKey) ?: machineState.activeSlot
                scope.launch {
                    stateMutex.withLock {
                        selectLineLocked(slot, now)
                        publishLocked(configRepo.config.value, lifestyleStore.snapshot.value.streaks.bestActiveStreak, ReviewScheduler.due(lifestyleStore.snapshot.value.reviewCards, now).size)
                    }
                }
                StepOutcome.Ok("スロット「${slot.label}」の台詞を選択")
            }
            "check_battery" -> {
                val pct = machineState.batteryPct
                val chg = machineState.charging
                val kind = BatteryGuarantee.evaluate(pct, chg, ZonedDateTime.now().hour, params["mode"] == "departure", cfg.batteryMinPct, cfg.batteryPreSleepPct)
                if (kind != BatteryAlertKind.NONE) scope.launch { dispatchInternal(MiniSakiEvent.BatteryAlert(pct), now) }
                StepOutcome.Ok("バッテリー残量 ${pct}% 確認")
            }
            "check_preflight", "check_departure" -> StepOutcome.Ok("直近予定を確認")
            "check_vip_overdue" -> StepOutcome.Ok("VIP未返信 ${vipTrackerState.pending.size} 件を確認")
            "draft_capture_triage" -> {
                val captures = runCatching { captureStore.all() }.getOrDefault(emptyList())
                val drafts = CaptureTriagePlanner.draftTriage(captures, cfg.processedMemoIds, now)
                if (drafts.isNotEmpty()) {
                    val existingIds = _pendingA2Items.value.mapTo(HashSet()) { it.id }
                    val added = drafts.filter { it.id !in existingIds && !cfg.rejectionMemory.isProposalRejected(it.id) }
                    if (added.isNotEmpty()) _pendingA2Items.value = (_pendingA2Items.value + added).take(10)
                }
                StepOutcome.Ok("メモ仕分け下書き ${drafts.size} 件を準備(A0)")
            }
            "draft_screenshot_triage" -> StepOutcome.Ok("スクショ仕分け状態を確認(A0)")
            "draft_vip_reply" -> {
                val drafts = VipReplyDraftBuilder.build(
                    vipTrackerState.pending.values.toList(),
                    isBusy = machineState.focusPhase == FocusPhase.FOCUS,
                    nowMs = now,
                )
                if (drafts.isNotEmpty()) _vipDrafts.value = drafts
                StepOutcome.Ok("VIP返信下書き ${drafts.size} 件を準備(送信はしない)")
            }
            "draft_evening_review" -> {
                latestEveningInventory = EveningInventoryBuilder.build(
                    dateIso = LocalDate.now().toString(),
                    goals = cfg.focusGoals,
                    pendingCaptures = captureStore.count.value,
                    streakDays = lifestyleStore.snapshot.value.streaks.bestActiveStreak,
                )
                StepOutcome.Ok("夜の棚卸し下書きを作成(A0)")
            }
            "record_streak" -> {
                val kind = params["kind"]
                scope.launch {
                    val today = LocalDate.now()
                    lifestyleStore.update {
                        when (kind) {
                            "early_wake" -> it.copy(streaks = StreakEngine.recordEarlyWake(it.streaks, today))
                            "early_sleep" -> it.copy(streaks = StreakEngine.recordEarlySleep(it.streaks, today))
                            else -> it
                        }
                    }
                }
                StepOutcome.Ok("ストリークを記録")
            }
            "audit_dormant" -> {
                scope.launch {
                    val dormant = auditDormantApps()
                    if (cfg.measurementPolicy.d2Enabled) {
                        measurementStore.updateD2(LocalDate.now().toString()) { it.copy(dormantAppCount = dormant.size) }
                    }
                }
                StepOutcome.Ok("休眠アプリを監査")
            }
            "degrade_low_battery" -> StepOutcome.Ok("${powerMode.label}モードへ縮退")
            "batch_sync" -> {
                if (canSyncBatch(manual = false)) onSendMemos()
                StepOutcome.Ok("送信バッチ条件を確認")
            }
            "summarize_day", "collect_measurement" -> StepOutcome.Ok("日次集計を更新(D0-D2)")
            "propose_external_create" -> {
                if (_pendingA2Items.value.isNotEmpty()) {
                    StepOutcome.WaitingApproval("未仕分けの外部作成下書き ${_pendingA2Items.value.size} 件の確認待ち(A2)")
                } else {
                    StepOutcome.Ok("確認待ちなし")
                }
            }
            "propose_phase_change", "propose_break", "propose_threshold_adjust", "propose_dormant_cleanup" -> {
                if (level == AutonomyLevel.A2) StepOutcome.WaitingApproval("${action}の確認待ち(A2)") else StepOutcome.Ok()
            }
            else -> StepOutcome.Failed("unknown_action:$action")
        }
    }

    // ---- M7 A2 承認・却下・あとで & 夜棚卸し採用 ----

    fun approveA2Item(itemId: String) {
        scope.launch {
            val item = _pendingA2Items.value.firstOrNull { it.id == itemId } ?: return@launch
            _pendingA2Items.value = _pendingA2Items.value.filterNot { it.id == itemId }
            val memoId = item.memoId
            if (memoId != null) {
                // 二重作成防止: 既に処理済みなら何もしない
                val cfg = configRepo.read()
                if (memoId in cfg.processedMemoIds) return@launch
                configRepo.update { it.copy(processedMemoIds = (it.processedMemoIds + memoId).toList().takeLast(200).toSet()) }
            }
            autonomyStore.recordOutcome(item.routineId, OutcomeKind.APPROVED)
            if (configRepo.config.value.measurementPolicy.d0Enabled) {
                measurementStore.updateD0(LocalDate.now().toString()) { it.copy(a2Approved = it.a2Approved + 1) }
            }
            lastRoutineResultLine = "「${item.title}」を承認して確定したわ"
            lastRoutineReasonLine = "A2 1タップ承認により確定(${item.memoId?.let(CaptureTriagePlanner::idempotencyTag) ?: item.id})"
            publishSnapshot()
        }
    }

    fun rejectA2Item(itemId: String) {
        scope.launch {
            val item = _pendingA2Items.value.firstOrNull { it.id == itemId } ?: return@launch
            _pendingA2Items.value = _pendingA2Items.value.filterNot { it.id == itemId }
            configRepo.update { it.copy(rejectionMemory = it.rejectionMemory.rememberRejectedProposal(item.id)) }
            autonomyStore.recordOutcome(item.routineId, OutcomeKind.REJECTED)
            if (configRepo.config.value.measurementPolicy.d0Enabled) {
                measurementStore.updateD0(LocalDate.now().toString()) { it.copy(a2Rejected = it.a2Rejected + 1) }
            }
            publishSnapshot()
        }
    }

    fun deferA2Item(itemId: String) {
        scope.launch {
            val item = _pendingA2Items.value.firstOrNull { it.id == itemId } ?: return@launch
            _pendingA2Items.value = _pendingA2Items.value.filterNot { it.id == itemId }
            autonomyStore.recordOutcome(item.routineId, OutcomeKind.DEFERRED)
            if (configRepo.config.value.measurementPolicy.d0Enabled) {
                measurementStore.updateD0(LocalDate.now().toString()) { it.copy(a2Deferred = it.a2Deferred + 1) }
            }
            publishSnapshot()
        }
    }

    fun adoptEveningCandidate(title: String) {
        addLocalFocusGoal(title)
        latestEveningInventory = latestEveningInventory?.let { inv ->
            inv.copy(tomorrowCandidates = inv.tomorrowCandidates.filterNot { it == title })
        }
        scope.launch { publishSnapshot() }
    }

    fun dismissEveningInventory() {
        latestEveningInventory = null
        scope.launch { publishSnapshot() }
    }

    // ---- M27b 承認キュー同期・承認/修正/破棄(ENG-26) ----

    suspend fun replaceServerApprovalCards(items: List<ApprovalQueueItem>) {
        val cfg = configRepo.read()
        approvalStore.replacePending(items, cfg.rejectionMemory.rejectedProposalKeys)
        _approvalCards.value = approvalStore.pendingItems()
        publishSnapshot()
    }

    fun pendingApprovalDecisions(): List<ApprovalDecisionPayload> = approvalStore.pendingDecisions()

    fun markApprovalDecisionsSynced(acceptedIds: Collection<String>) {
        approvalStore.deleteDecisions(acceptedIds)
    }

    fun approveServerCard(
        approvalId: String,
        editedTitle: String? = null,
        editedBody: String? = null,
        editedDestination: String? = null,
        wrong: Boolean = false,
    ) {
        scope.launch {
            val item = _approvalCards.value.firstOrNull { it.id == approvalId } ?: return@launch
            val isEdit = editedTitle != null || editedBody != null || editedDestination != null
            val payload = ApprovalDecisionPayload(
                approvalId = item.id,
                decision = if (isEdit) "edit" else "approve",
                editedTitle = editedTitle?.trim()?.take(120)?.takeIf { it.isNotEmpty() },
                editedBody = editedBody?.trim()?.take(2000),
                editedDestination = editedDestination,
                wrong = wrong,
                decidedAt = System.currentTimeMillis(),
            )
            approvalStore.recordDecision(item, payload)
            _approvalCards.value = approvalStore.pendingItems()
            autonomyStore.recordOutcome("triage_approval", OutcomeKind.APPROVED)
            if (wrong) autonomyStore.recordOutcome("triage_approval", OutcomeKind.WRONG)
            if (configRepo.config.value.measurementPolicy.d0Enabled) {
                measurementStore.updateD0(LocalDate.now().toString()) { d0 ->
                    d0.copy(
                        a2Approved = d0.a2Approved + 1,
                        wrongMarks = d0.wrongMarks + if (wrong) 1 else 0,
                    )
                }
            }
            lastRoutineResultLine = if (isEdit) "「${payload.editedTitle ?: item.title}」を修正して承認したわ" else "「${item.title}」を承認したわ"
            lastRoutineReasonLine = "承認キューで確定(${item.idempotencyTag.ifBlank { item.captureId }})・本体の花海咲季が実行します"
            publishSnapshot()
            onSyncApprovals()
        }
    }

    fun rejectServerCard(approvalId: String, wrong: Boolean = false) {
        scope.launch {
            val item = _approvalCards.value.firstOrNull { it.id == approvalId } ?: return@launch
            val payload = ApprovalDecisionPayload(
                approvalId = item.id,
                decision = "reject",
                wrong = wrong,
                decidedAt = System.currentTimeMillis(),
            )
            approvalStore.recordDecision(item, payload)
            _approvalCards.value = approvalStore.pendingItems()
            // 却下した案を二度と出し直さないよう、承認 ID とキャプチャ ID の両方を記憶する
            configRepo.update { cfg ->
                cfg.copy(
                    rejectionMemory = cfg.rejectionMemory
                        .rememberRejectedProposal(item.id)
                        .rememberRejectedProposal(item.captureId),
                )
            }
            autonomyStore.recordOutcome("triage_approval", OutcomeKind.REJECTED)
            if (wrong) autonomyStore.recordOutcome("triage_approval", OutcomeKind.WRONG)
            if (configRepo.config.value.measurementPolicy.d0Enabled) {
                measurementStore.updateD0(LocalDate.now().toString()) { d0 ->
                    d0.copy(
                        a2Rejected = d0.a2Rejected + 1,
                        wrongMarks = d0.wrongMarks + if (wrong) 1 else 0,
                    )
                }
            }
            lastRoutineResultLine = "「${item.title}」を破棄したわ（もう出し直さないわね）"
            publishSnapshot()
            onSyncApprovals()
        }
    }

    // ---- M5 行動パック同期・差分承認・切り戻し ----

    suspend fun receivePlaybookProposal(playbookJson: String, manifestJson: String?): String {
        val cfg = configRepo.read()
        val hash = DialoguePackValidator.sha256Hex(playbookJson)
        return when (val checked = playbookStore.stagePending(playbookJson, manifestJson)) {
            is PlaybookCheckResult.Ok -> {
                val v = checked.playbook.version
                if (v == cfg.appliedPlaybookVersion || cfg.rejectionMemory.isPlaybookRejected(v, hash)) {
                    playbookStore.clearPending()
                    "行動パックは最新または却下済みです"
                } else {
                    configRepo.update {
                        it.copy(
                            pendingPlaybookVersion = v,
                            pendingPlaybookNote = checked.playbook.note,
                            pendingPlaybookHash = hash,
                        )
                    }
                    "新しい行動パック(v$v)が届きました"
                }
            }
            is PlaybookCheckResult.Rejected -> "行動パックを拒否しました(${checked.code})"
        }
    }

    suspend fun approvePendingPlaybook(): Boolean {
        val approved = playbookStore.approvePending() ?: return false
        configRepo.update { cfg ->
            cfg.copy(
                previousPlaybookVersion = cfg.appliedPlaybookVersion.takeIf { it > 0 },
                appliedPlaybookVersion = approved.version,
                appliedPlaybookNote = approved.note,
                pendingPlaybookVersion = null,
                pendingPlaybookNote = "",
                pendingPlaybookHash = null,
            )
        }
        publishSnapshot()
        return true
    }

    suspend fun declinePendingPlaybook() {
        val cfg = configRepo.read()
        val v = cfg.pendingPlaybookVersion
        val h = cfg.pendingPlaybookHash
        playbookStore.clearPending()
        if (v != null) {
            configRepo.update {
                it.copy(
                    pendingPlaybookVersion = null,
                    pendingPlaybookNote = "",
                    pendingPlaybookHash = null,
                    rejectionMemory = it.rejectionMemory.rememberRejectedPlaybook(v, h),
                )
            }
        }
        publishSnapshot()
    }

    suspend fun rollbackPlaybook() {
        val rolled = playbookStore.rollback()
        configRepo.update { cfg ->
            val current = cfg.appliedPlaybookVersion
            val nextMem = if (current > 0) cfg.rejectionMemory.rememberRejectedPlaybook(current, null) else cfg.rejectionMemory
            cfg.copy(
                appliedPlaybookVersion = if (rolled === BuiltInPlaybook.playbook) 0 else rolled.version,
                appliedPlaybookNote = rolled.note,
                previousPlaybookVersion = null,
                rejectionMemory = nextMem,
            )
        }
        publishSnapshot()
    }

    // ---- M9 実測回収ポリシー・プレビュー・削除 & M11 送信バッチ制御 ----

    fun ackInitialMeasurementPolicy() {
        scope.launch {
            configRepo.update { it.copy(measurementConsentAcked = true) }
            publishSnapshot()
        }
    }

    fun setMeasurementCategory(cat: MeasurementCategory, enabled: Boolean) {
        scope.launch {
            configRepo.update { cfg ->
                val nextPolicy = cfg.measurementPolicy.withCategory(cat, enabled)
                val nextMem = if (!enabled) cfg.rejectionMemory.disableMeasurementCategory(cat.name) else cfg.rejectionMemory
                cfg.copy(measurementPolicy = nextPolicy, measurementConsentAcked = true, rejectionMemory = nextMem)
            }
            publishSnapshot()
        }
    }

    suspend fun receiveMeasurementPolicyProposal(proposed: MeasurementPolicy) {
        val cfg = configRepo.read()
        val sanitized = proposed.respectDisabled(cfg.rejectionMemory.disabledMeasurementCategories)
        if (sanitized.version > cfg.measurementPolicy.version) {
            configRepo.update { it.copy(pendingMeasurementPolicy = sanitized) }
            publishSnapshot()
        }
    }

    fun approvePendingMeasurementPolicy() {
        scope.launch {
            configRepo.update { cfg ->
                val next = cfg.pendingMeasurementPolicy?.respectDisabled(cfg.rejectionMemory.disabledMeasurementCategories) ?: return@update cfg
                cfg.copy(measurementPolicy = next, measurementConsentAcked = true, pendingMeasurementPolicy = null)
            }
            publishSnapshot()
        }
    }

    fun declinePendingMeasurementPolicy() {
        scope.launch {
            configRepo.update { it.copy(pendingMeasurementPolicy = null) }
            publishSnapshot()
        }
    }

    fun previewMeasurementsJson(): String = measurementStore.previewJson(configRepo.config.value.measurementPolicy)

    fun clearAllMeasurements() {
        scope.launch {
            measurementStore.clearAll()
            publishSnapshot()
        }
    }

    fun pendingMeasurements(): List<MeasurementPayload> {
        val cfg = configRepo.config.value
        if (!cfg.measurementConsentAcked && !cfg.enabled) return emptyList()
        return measurementStore.buildPendingPayloads(cfg.measurementPolicy)
    }

    fun markMeasurementsSent(list: List<MeasurementPayload>) {
        list.forEach { measurementStore.markSent(it) }
    }

    fun canSyncBatch(manual: Boolean): Boolean {
        val onWifi = runCatching {
            val active = connectivityManager.activeNetwork
            val caps = active?.let { connectivityManager.getNetworkCapabilities(it) }
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }.getOrDefault(false)
        val decision = BatteryEfficiencyGuard.canSyncBatch(
            state = batteryBudgetState,
            budget = playbookStore.active.value.budget,
            todayEpochDay = LocalDate.now().toEpochDay(),
            batteryPct = machineState.batteryPct,
            charging = machineState.charging,
            onWifi = onWifi,
            manual = manual,
        )
        return decision.allowed
    }

    fun recordSyncBatch(bytes: Long) {
        val today = LocalDate.now()
        val now = System.currentTimeMillis()
        batteryBudgetState = BatteryEfficiencyGuard.recordSync(batteryBudgetState, today.toEpochDay(), bytes, now)
        if (configRepo.config.value.measurementPolicy.d0Enabled) {
            measurementStore.updateD0(today.toString(), now) {
                it.copy(
                    syncBatches = batteryBudgetState.syncBatchesToday,
                    syncBytesKb = (batteryBudgetState.syncBytesToday / 1024L).toInt(),
                )
            }
        }
        scope.launch { publishSnapshot() }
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
                    if (powerMode == PowerMode.CRITICAL) return@launch
                    val mode = homeProbe.evaluate(network)
                    if (mode != LocationMode.UNKNOWN) {
                        dispatchInternal(MiniSakiEvent.LocationChanged(mode), System.currentTimeMillis())
                        if (mode == LocationMode.HOME) enqueueRoutine("homecoming")
                        else if (mode == LocationMode.AWAY) enqueueRoutine("departure")
                    }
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
        // M11: 軽量ハッシュ重複排除で同一再投稿の再処理を防止
        val hash = (sbn.packageName.hashCode() * 31 + (sender?.hashCode() ?: 0)) * 31 + sbn.postTime.hashCode()
        if (!notifDedup.shouldProcess(sbn.key, hash)) return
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
            if (cfg.measurementPolicy.d1Enabled) {
                val laneKey = if (isConversation) "CONVERSATION" else "OTHER"
                measurementStore.updateD1(LocalDate.now().toString(), now) { d1 ->
                    d1.copy(notifLaneCounts = d1.notifLaneCounts + (laneKey to ((d1.notifLaneCounts[laneKey] ?: 0) + 1)))
                }
            }
        }
    }

    fun onNotificationRemoved(sbn: StatusBarNotification) {
        notifDedup.remove(sbn.key)
        if (!isActive()) return
        val cfg = configRepo.config.value
        val now = System.currentTimeMillis()
        scope.launch {
            vipTrackerState = VipReplyTracker.onClearedByKey(vipTrackerState, sbn.key)
            _vipDrafts.value = _vipDrafts.value.filterNot { it.key == sbn.key }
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
            _vipDrafts.value = _vipDrafts.value.filterNot { it.packageName == packageName }
            if (vipTrackerState.pending.isEmpty() && machineState.vipOverdueCount > 0) {
                dispatchInternal(MiniSakiEvent.VipOverdue(0), System.currentTimeMillis())
            }
        }
    }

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
                if (configRepo.config.value.measurementPolicy.d1Enabled) {
                    measurementStore.updateD1(LocalDate.now().toString()) {
                        it.copy(streakBest = lifestyleStore.snapshot.value.streaks.bestActiveStreak)
                    }
                }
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

    fun markLastEventWrong() {
        scope.launch {
            val type = stateMutex.withLock { machineState.lastEventType } ?: return@launch
            eventStore.markLastWrong(type)
            _recentLogs.value.firstOrNull()?.let { log ->
                autonomyStore.recordOutcome(log.routineId, OutcomeKind.WRONG)
            }
            if (configRepo.config.value.measurementPolicy.d0Enabled) {
                measurementStore.updateD0(LocalDate.now().toString()) { it.copy(wrongMarks = it.wrongMarks + 1) }
            }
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
            recordCaptureMeasurement()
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
                id = "shot_$now",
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
            val card = ReviewCard(id = "local_$now", front = f, back = b, nextDueMs = now)
            lifestyleStore.update { it.copy(reviewCards = (it.reviewCards + card).takeLast(100)) }
        }
    }

    fun recordInputEvent(type: MiniSakiEventType) {
        scope.launch {
            eventStore.record(type)
            if (type == MiniSakiEventType.CALL_CAPTURE || type == MiniSakiEventType.SHARE_CAPTURE) recordCaptureMeasurement()
        }
    }

    private fun recordCaptureMeasurement() {
        if (configRepo.config.value.measurementPolicy.d1Enabled) {
            measurementStore.updateD1(LocalDate.now().toString()) { it.copy(captureCount = it.captureCount + 1) }
        }
    }

    fun rememberLastScannedNfcTag(uidHex: String) {
        lastScannedNfcTag.value = uidHex
    }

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
            powerMode = BatteryEfficiencyGuard.powerMode(machineState.batteryPct, charging)
            if (charging && configRepo.config.value.measurementPolicy.d1Enabled) {
                measurementStore.updateD1(LocalDate.now().toString(), nowMs) { it.copy(chargingSessions = it.chargingSessions + 1) }
            }
            dispatchInternal(MiniSakiEvent.ChargingChanged(charging, machineState.batteryPct), nowMs)
        }
    }

    private fun onScreenChanged(screenOn: Boolean, nowMs: Long) {
        scope.launch {
            wakeSleepState = WakeSleepDetector.onScreenChanged(wakeSleepState, screenOn, nowMs)
            if (screenOn) {
                screenOnSinceMs = nowMs
                if (configRepo.config.value.measurementPolicy.d1Enabled) {
                    val band = MeasurementValidator.timeBand(ZonedDateTime.now().hour)
                    measurementStore.updateD1(LocalDate.now().toString(), nowMs) { d1 ->
                        d1.copy(screenOnByBand = d1.screenOnByBand + (band to ((d1.screenOnByBand[band] ?: 0) + 1)))
                    }
                }
                // M11: ポーリングの代わりに画面 ON イベントへ相乗りする
                runEventDrivenCheck(isEmergency = false)
            }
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
                if (cfg.measurementPolicy.d1Enabled) {
                    measurementStore.updateD1(LocalDate.now().toString(), nowMs) { it.copy(wakeBand = MeasurementValidator.timeBand(hour)) }
                }
                if (hour in 4..8) {
                    lifestyleStore.update { it.copy(streaks = StreakEngine.recordEarlyWake(it.streaks, LocalDate.now())) }
                }
                enqueueRoutine("wake_up")
            }
        }
    }

    private fun onBatteryUpdate(pct: Int, charging: Boolean, hour: Int, nowMs: Long) {
        scope.launch {
            val cfg = configRepo.config.value
            val prevMode = powerMode
            powerMode = BatteryEfficiencyGuard.powerMode(pct, charging)
            dispatchInternal(MiniSakiEvent.ChargingChanged(charging, pct), nowMs)
            if (powerMode != PowerMode.NORMAL && prevMode == PowerMode.NORMAL) {
                enqueueRoutine("low_battery")
            }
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

    private fun selectLineLocked(slot: DialogueSlot, nowMs: Long) {
        val pack = packStore.activePack.value
        val picked = DialogueSelector.pick(pack, slot, lineHistoryMs, nowMs)
            ?: DialogueSelector.pick(BuiltInDialoguePack.pack, slot, lineHistoryMs, nowMs)
        if (picked != null) {
            lineHistoryMs[picked.id] = nowMs
            currentLineText = picked.text
            machineState = machineState.copy(expression = picked.expression)
        }
    }

    private suspend fun publishSnapshot() {
        val cfg = configRepo.config.value
        val life = lifestyleStore.snapshot.value
        val now = System.currentTimeMillis()
        stateMutex.withLock {
            publishLocked(cfg, life.streaks.bestActiveStreak, ReviewScheduler.due(life.reviewCards, now).size)
        }
    }

    private fun publishLocked(cfg: MiniSakiConfig, streakDays: Int, dueReviews: Int) {
        val cur = _uiState.value
        val estDrain = BatteryEfficiencyGuard.estimateDailyDrainPct(
            batteryBudgetState.wakeupsToday,
            batteryBudgetState.syncBatchesToday,
            (batteryBudgetState.syncBytesToday / 1024L).toInt(),
        )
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
            playbookVersion = cfg.appliedPlaybookVersion,
            hasPendingPlaybook = cfg.pendingPlaybookVersion != null && playbookStore.pending.value != null,
            routineResultLine = lastRoutineResultLine,
            routineReasonLine = lastRoutineReasonLine,
            pendingA2Count = _pendingA2Items.value.size,
            pendingApprovalCount = _approvalCards.value.size,
            urgentApprovalCount = _approvalCards.value.count { it.urgent },
            approvalChipLabel = ApprovalBundler.chipLabel(_approvalCards.value, ZonedDateTime.now().hour),
            vipDraftCount = _vipDrafts.value.size,
            eveningInventory = latestEveningInventory,
            powerMode = powerMode,
            syncBatchesToday = batteryBudgetState.syncBatchesToday,
            wakeupsToday = batteryBudgetState.wakeupsToday,
            estimatedBatteryPct = estDrain,
            needsMeasurementConsent = cfg.enabled && !cfg.measurementConsentAcked,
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
    }
}
