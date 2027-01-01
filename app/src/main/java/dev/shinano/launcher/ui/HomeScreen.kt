package dev.shinano.launcher.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import dev.shinano.launcher.ui.theme.LocalHomeTone
import dev.shinano.launcher.ui.theme.OnDarkSurface
import dev.shinano.launcher.ui.theme.SurfaceColors
import dev.shinano.launcher.ui.theme.animatedHomeTone
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.shinano.launcher.R
import dev.shinano.launcher.domain.FavoritesOps
import dev.shinano.launcher.domain.EditFavoritesModel
import dev.shinano.launcher.domain.IndexLayout
import dev.shinano.launcher.domain.PopupTarget
import dev.shinano.launcher.domain.PopupConfig
import dev.shinano.launcher.domain.EditPopupModel
import dev.shinano.launcher.data.WidgetApp
import dev.shinano.launcher.domain.SheetTarget
import dev.shinano.launcher.data.StatusBarController
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.Overlay
import dev.shinano.launcher.domain.BarAppearance
import dev.shinano.launcher.domain.CustomIconRules
import dev.shinano.launcher.domain.Tone
import dev.shinano.launcher.minisaki.domain.ReviewScheduler
import dev.shinano.launcher.minisaki.ui.AutonomyInboxSheet
import dev.shinano.launcher.minisaki.ui.FocusGoalsSheet
import dev.shinano.launcher.minisaki.ui.PreflightBanner
import dev.shinano.launcher.minisaki.ui.ReviewCardSheet
import dev.shinano.launcher.minisaki.ui.ScreenshotBubble
import dev.shinano.launcher.settings.SettingsActivity
import kotlinx.coroutines.flow.first

@Composable
fun HomeScreen(viewModel: HomeViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val miniSaki by AppContainer.miniSaki.uiState.collectAsStateWithLifecycle()
    val miniSakiExpressions by AppContainer.miniSaki.expressions.collectAsStateWithLifecycle()
    val lifestyle by AppContainer.miniSaki.lifestyleStore.snapshot.collectAsStateWithLifecycle()
    val pendingA2 by AppContainer.miniSaki.pendingA2Items.collectAsStateWithLifecycle()
    val approvalCards by AppContainer.miniSaki.approvalCards.collectAsStateWithLifecycle()
    val personaAvatarBitmap by AppContainer.personaAvatar.image.collectAsStateWithLifecycle()
    val vipDrafts by AppContainer.miniSaki.vipDrafts.collectAsStateWithLifecycle()
    val recentLogs by AppContainer.miniSaki.recentLogs.collectAsStateWithLifecycle()
    var showMiniSakiControls by rememberSaveable { mutableStateOf(false) }
    var showMiniSakiReview by rememberSaveable { mutableStateOf(false) }
    var showAutonomyInbox by rememberSaveable { mutableStateOf(false) }

    // ENG-12 7: ミニ咲季の初期化はホーム初回描画後に遅延実行し、起動時クラッシュループからホームを守る。
    LaunchedEffect(Unit) {
        withFrameNanos { }
        AppContainer.miniSaki.startAfterFirstFrame()
    }
    // 壁紙に応じた色調(SPEC-M16)。補間した色を `LocalHomeTone` で、壁紙の上に直接描く要素へ配る。
    val wallpaperTone by AppContainer.wallpaperTone.tone.collectAsStateWithLifecycle()
    val homeTone = animatedHomeTone(wallpaperTone)
    val allAppsOpen = state.nav.overlay == Overlay.AllApps
    val searchOpen = state.nav.overlay == Overlay.Search

    // 全アプリ一覧との切り替えはクロスフェード(SPEC-v0.2 IX6・DR1): 開くのは約 180 ms、閉じるのは約 390 ms。
    // 検索画面は開くのが約 450 ms、閉じるのが約 400 ms(SR1・SR7)。ホームの内容は、重なりが出るぶんだけ薄くなる。
    // 重なりの最初のコンポーズは重く(実機の debug で約 200 ms)、アニメーションを状態の変化と同時に始めると、重いフレームの間に
    // 時間だけが進んで、薄くなる途中が見えない 1 フレームの切り替わりになる。そこで、重なりを透明(進捗 0)で先に載せ、
    // その重いフレームを済ませてから、アニメーションを始める。
    val progress = remember { Animatable(0f) }
    LaunchedEffect(allAppsOpen) {
        if (allAppsOpen) {
            withFrameNanos { }
            withFrameNanos { }
            progress.animateTo(1f, tween(durationMillis = 180))
        } else {
            progress.animateTo(0f, tween(durationMillis = 390))
        }
    }
    // 表情と一言は、ホームが描けてから動かし始める(SPEC-M27)。ここで失敗しても、ホームは使えるようにするため。
    LaunchedEffect(Unit) {
        withFrameNanos { }
        withFrameNanos { }
        AppContainer.miniPersona.start()
    }

    val overlayMounted by remember { derivedStateOf { progress.value > 0f } }

    val searchProgress = remember { Animatable(0f) }
    LaunchedEffect(searchOpen) {
        if (searchOpen) {
            withFrameNanos { }
            withFrameNanos { }
            searchProgress.animateTo(1f, tween(durationMillis = 450, easing = FastOutSlowInEasing))
        } else {
            searchProgress.animateTo(0f, tween(durationMillis = 400, easing = FastOutSlowInEasing))
        }
    }
    val searchMounted by remember { derivedStateOf { searchProgress.value > 0f } }

    // 長押しシート(LP1): 下から約 350 ms(後半が減速)でせり上がる。閉じるのは約 250 ms(観察値はなく暫定)。
    val sheetTarget = state.nav.sheet
    val sheetProgress = remember { Animatable(0f) }
    LaunchedEffect(sheetTarget != null) {
        if (sheetTarget != null) {
            withFrameNanos { }
            withFrameNanos { }
            sheetProgress.animateTo(1f, tween(durationMillis = 350, easing = LinearOutSlowInEasing))
        } else {
            sheetProgress.animateTo(0f, tween(durationMillis = 250))
        }
    }
    val sheetMounted by remember { derivedStateOf { sheetProgress.value > 0f } }
    // 閉じる間も内容を保つ(閉じた瞬間に消えないように、最後に開いていた対象を覚えておく)。
    var lastSheet by remember { mutableStateOf<SheetTarget?>(null) }
    if (sheetTarget != null) lastSheet = sheetTarget

    // `Edit favorites`(LP5): 約 220 ms のフェード(観察値はなく暫定)。ホームの内容は薄くなる。
    val editOpen = state.nav.overlay == Overlay.EditFavorites
    val editProgress = remember { Animatable(0f) }
    LaunchedEffect(editOpen) {
        if (editOpen) {
            withFrameNanos { }
            withFrameNanos { }
            editProgress.animateTo(1f, tween(durationMillis = 220))
        } else {
            editProgress.animateTo(0f, tween(durationMillis = 220))
        }
    }
    val editMounted by remember { derivedStateOf { editProgress.value > 0f } }
    // 閉じる間も内容を保つ。
    var lastEdit by remember { mutableStateOf<EditFavoritesModel?>(null) }
    if (state.editFavorites != null) lastEdit = state.editFavorites

    // `Edit <App> pop-up`(PU3)・`Select a widget`(PU4): 約 220 ms のフェード(観察値はなく暫定)。`Select a widget` は `Edit <App> pop-up` の上に重なる。
    val editPopupOpen = state.nav.overlay == Overlay.EditPopup || state.nav.overlay == Overlay.SelectWidget
    val editPopupProgress = remember { Animatable(0f) }
    LaunchedEffect(editPopupOpen) {
        if (editPopupOpen) {
            withFrameNanos { }
            withFrameNanos { }
            editPopupProgress.animateTo(1f, tween(durationMillis = 220))
        } else {
            editPopupProgress.animateTo(0f, tween(durationMillis = 220))
        }
    }
    val editPopupMounted by remember { derivedStateOf { editPopupProgress.value > 0f } }
    var lastEditPopup by remember { mutableStateOf<EditPopupModel?>(null) }
    if (state.editPopup != null) lastEditPopup = state.editPopup

    val widgetOpen = state.nav.overlay == Overlay.SelectWidget
    val widgetProgress = remember { Animatable(0f) }
    LaunchedEffect(widgetOpen) {
        if (widgetOpen) {
            withFrameNanos { }
            widgetProgress.animateTo(1f, tween(durationMillis = 220))
        } else {
            widgetProgress.animateTo(0f, tween(durationMillis = 220))
        }
    }
    val widgetMounted by remember { derivedStateOf { widgetProgress.value > 0f } }
    var lastWidgetApps by remember { mutableStateOf<List<WidgetApp>>(emptyList()) }
    if (state.widgetApps.isNotEmpty()) lastWidgetApps = state.widgetApps

    // ポップアップカード(PU1): 開くのは約 230 ms(SPEC-v0.2 PU1 の「約 210〜250 ms」の中間)。閉じるのも同じ。
    val popupTarget = state.nav.popup
    val popupProgress = remember { Animatable(0f) }
    LaunchedEffect(popupTarget != null) {
        if (popupTarget != null) {
            withFrameNanos { }
            popupProgress.animateTo(1f, tween(durationMillis = 230, easing = FastOutSlowInEasing))
        } else {
            popupProgress.animateTo(0f, tween(durationMillis = 230, easing = FastOutSlowInEasing))
        }
    }
    val popupMounted by remember { derivedStateOf { popupProgress.value > 0f } }
    var lastPopup by remember { mutableStateOf<PopupTarget?>(null) }
    if (popupTarget != null) lastPopup = popupTarget

    // BACK(HM8・DR1): 一覧(と暫定の検索欄)が開いていれば閉じる。ホームでは何も起きない(N5)。
    // 何も受けないと Home の Activity が終了して作り直されるため、ホームでも BackHandler で受ける。
    // 索引に触れている間の BACK は無視する(状態機械が判断する)。
    BackHandler(enabled = true) { viewModel.onBack() }

    // Home が前面に戻るたびに通知アクセスの有効状態を再評価する(F10)。
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshListenerEnabled() }

    // ステータスバー・ナビバーのアイコンは、壁紙の上では明るい色。全アプリ一覧の背景は壁紙を暗くしたものなので、同じ。
    // (v0.3 の白背景のドロワーは M7 でなくなった。)
    val activity = LocalActivity.current
    SideEffect {
        activity?.window?.let { w ->
            WindowInsetsControllerCompat(w, w.decorView).apply {
                // TN9: Dark のときは、ホームが直接見えている間だけ暗いアイコン(`BarAppearance`)。シート・ポップアップ・編集画面の間は明るいまま。
                val darkBars = BarAppearance.darkIcons(wallpaperTone, state.nav)
                isAppearanceLightStatusBars = darkBars
                isAppearanceLightNavigationBars = darkBars
            }
        }
    }

    val density = LocalDensity.current
    val context = LocalContext.current
    // 代わりのアイコン(M17): システムの写真の選択画面を開く(権限なし)。選んでいる間に Activity が作り直されても、対象を覚えておく。
    val customIcons by AppContainer.customIcons.stamps.collectAsStateWithLifecycle()
    val customIconShapes by AppContainer.customIcons.shapes.collectAsStateWithLifecycle()
    var iconTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val showIconError = {
        Toast.makeText(context.applicationContext, R.string.icon_load_failed, Toast.LENGTH_SHORT).show()
    }
    val pickIcon = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val target = iconTarget
        iconTarget = null
        if (uri != null && target != null) viewModel.setCustomIcon(target, uri, onFailure = showIconError)
    }
    val editIcon = { packageName: String ->
        // シートは開いたままにする: 戻ってきたら、そのまま形(四角・丸)を選べるように。
        iconTarget = packageName
        try {
            pickIcon.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (e: ActivityNotFoundException) {
            Log.w("HomeScreen", "photo picker not found", e)
            showIconError()
        }
    }

    val swipeUpThresholdPx = with(density) { SWIPE_UP_THRESHOLD.toPx() }
    val swipeUp = remember(swipeUpThresholdPx) {
        SwipeConnection(swipeUpThresholdPx, downward = false) { viewModel.onSwipeUp() }
    }
    // ホームの下スワイプで通知シェードを開く(GS3)。権限は `EXPAND_STATUS_BAR`。距離は観察値がなく暫定で、上スワイプと同じ。
    val swipeDown = remember(swipeUpThresholdPx) {
        SwipeConnection(swipeUpThresholdPx, downward = true) {
            if (viewModel.uiState.value.nav.overlay == Overlay.None) StatusBarController.expandNotifications(context)
        }
    }

    val popupActions = remember(viewModel) {
        PopupActions(
            onClose = viewModel::closePopup,
            onLaunchApp = { viewModel.uiState.value.nav.popup?.let { viewModel.launchFromHome(it.packageName) } },
            onLaunchOtherApp = { viewModel.launch(it) },
            onShortcut = viewModel::startShortcut,
            onOpenNotification = viewModel::openNotification,
            onDismiss = viewModel::dismissNotification,
            onDismissAll = { viewModel.uiState.value.nav.popup?.let { viewModel.dismissAllNotifications(it.packageName) } },
            onNotifAction = viewModel::runNotificationAction,
            onStartReply = viewModel::startReply,
            onSendReply = viewModel::sendReply,
            onReplyEdited = viewModel::onReplyEdited,
        )
    }

    // 設定(ST3・ST4): アイコンの形と、Shinano 自身の振動を、下のすべての部品に効かせる。
    val settings = state.settings
    androidx.compose.runtime.CompositionLocalProvider(
        LocalHomeTone provides homeTone,
        LocalIconShape provides settings.iconShape,
        LocalHapticsEnabled provides settings.allowHaptics,
        androidx.compose.ui.platform.LocalHapticFeedback provides if (settings.allowHaptics) androidx.compose.ui.platform.LocalHapticFeedback.current else NoHaptics,
    ) {
    // 壁紙を全面に透過して見せる(HM2)。背景は塗らない。
    Box(Modifier.fillMaxSize()) {
        // 画面全体が 1 本の縦リスト(HM1)。先頭要素の時計ブロックはステータスバーの下端から始まるので、
        // 上の余白はステータスバーの高さ。リストはバーの背後までスクロールする。
        val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        FavoritesList(
            state = state,
            onLaunch = viewModel::launchFromHome,
            onLongPress = { viewModel.openSheet(it, fromList = false) },
            onSwipeRight = { pkg, yPx -> viewModel.openPopup(pkg, yPx / density.density) },
            onSwipeLeft = viewModel::launchFromHome,
            onMediaPrevious = viewModel::mediaPrevious,
            onMediaPlayPause = viewModel::mediaPlayPause,
            onMediaNext = viewModel::mediaNext,
            onPersonaCard = { if (!viewModel.openAssistant()) context.startActivity(SettingsActivity.historyIntent(context)) },
            miniSaki = miniSaki,
            miniSakiExpressions = miniSakiExpressions,
            onOpenMiniSakiControls = { showMiniSakiControls = true },
            onOpenMiniSakiReview = { showMiniSakiReview = true },
            onOpenAutonomyInbox = { showAutonomyInbox = true },
            onDismissPreflight = { AppContainer.miniSaki.dismissPreflight() },
            onScreenshotSaveMemo = { AppContainer.miniSaki.handleScreenshotSaveMemo() },
            onScreenshotReviewLater = { AppContainer.miniSaki.handleScreenshotReviewLater() },
            onScreenshotDismiss = { AppContainer.miniSaki.dismissScreenshotBubble() },
            contentPadding = PaddingValues(
                start = HomeMetrics.ColumnStart,
                end = HomeMetrics.ColumnEnd,
                top = topInset,
                bottom = bottomInset,
            ),
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                // ModulateAlpha: 全面の透明度の変化で、オフスクリーンのバッファ(画面 1 枚ぶんの GPU メモリ)を作らない。
                .graphicsLayer {
                    // 検索画面が開くとき、ホームの内容は薄くなりながら少し上へずれる(SR1)。
                    alpha = (1f - progress.value) * (1f - searchProgress.value) * (1f - editProgress.value) * (1f - editPopupProgress.value)
                    translationY = -SEARCH_SHIFT.toPx() * searchProgress.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                // ホームの上スワイプで検索画面を開く(GS4)。一覧がスクロールで使い切れない余りの距離を数える。
                // しきい値は、192 dp で開き 160 dp では開かない(D-03)。タッチスロップ(約 10 dp)を引いた実効距離で数えるので、
                // 実機で `input swipe` の 188 dp が開く 170 dp にした(180 dp だと 188 dp が開かなかった)。
                // 設定 `Swipe Up for Smart Search`(既定 ON)は M13 で入るので、それまでは常に ON。
                .nestedScroll(swipeUp)
                .nestedScroll(swipeDown),
        )

        if (allAppsOpen || overlayMounted) {
            AllAppsOverlay(
                state = state,
                progress = { progress.value },
                onLaunch = { viewModel.launch(it) },
                onLongPress = { viewModel.openSheet(it, fromList = true) },
                onOpenSearch = viewModel::openSearch,
                onOpenSettings = { SettingsActivity.start(context) },
            )
        }

        // 独立した検索画面(SR1)。
        if (searchOpen || searchMounted) {
            val memoTo by viewModel.memoTo.collectAsStateWithLifecycle()
            val memoResult by viewModel.memoResult.collectAsStateWithLifecycle()
            SearchScreen(
                state = state,
                memoTo = memoTo,
                memoResult = memoResult,
                onMemo = viewModel::saveMemo,
                progress = { searchProgress.value },
                onQueryChange = viewModel::setQuery,
                onLaunch = viewModel::launchFromSearch,
                onSearch = viewModel::launchFirstMatch,
                onClose = viewModel::closeSearch,
                onMenu = { },
            )
        }

        // 上端 0〜105 dp のステータスバー用の暗いグラデーション(HM2)。タッチは受けない。全アプリ一覧の上にも重ねる(一覧の見出しが、ステータスバーの時刻に重なって読めなくなるのを避ける)。
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(HomeMetrics.StatusScrimHeight)
                .background(Brush.verticalGradient(listOf(homeTone.statusScrim, Color.Transparent))),
        )

        // `Edit favorites`(LP5)。
        if (editOpen || editMounted) {
            (state.editFavorites ?: lastEdit)?.let { model ->
                // 背景を持つ面なので、壁紙の色調にかかわらず白系のまま(SPEC-M16 第 3 節)。
                OnDarkSurface {
                    EditFavoritesScreen(
                        model = model,
                        progress = { editProgress.value },
                        onAdd = viewModel::addFavorite,
                        onRemove = viewModel::removeFavorite,
                        onCommitOrder = viewModel::setFavoriteOrder,
                        onDone = viewModel::closeEditFavorites,
                    )
                }
            }
        }

        // `Edit <App> pop-up`(PU3)と、その上の `Select a widget`(PU4)。
        if (editPopupOpen || editPopupMounted) {
            (state.editPopup ?: lastEditPopup)?.let { model ->
                val host = model.host.packageName
                // 背景を持つ面なので、壁紙の色調にかかわらず白系のまま(SPEC-M16 第 3 節)。
                OnDarkSurface {
                    EditPopupScreen(
                        model = model,
                        shortcutsSubtitle = state.editPopupShortcutsSubtitle,
                        // `Select a widget` が重なる間は、下の画面を消す(透けて二重に見えないように)。
                        progress = { editPopupProgress.value * (1f - widgetProgress.value) },
                        onToggleShortcuts = { viewModel.toggleShortcuts(host) },
                        onAddApp = { viewModel.addPopupApp(host, it) },
                        onRemoveApp = { viewModel.removePopupApp(host, it) },
                        onAddWidget = viewModel::openSelectWidget,
                        onRemoveWidget = { viewModel.removeWidget(host, it) },
                        onDone = viewModel::closeEditPopup,
                    )
                }
            }
        }
        if (widgetOpen || widgetMounted) {
            // 背景を持つ面なので、壁紙の色調にかかわらず白系のまま(SPEC-M16 第 3 節)。
            OnDarkSurface {
                SelectWidgetScreen(
                    apps = state.widgetApps.ifEmpty { lastWidgetApps },
                    appsByPackage = remember(state.allApps) { state.allApps.associateBy { it.packageName } },
                    progress = { widgetProgress.value },
                    onSelect = viewModel::addWidget,
                )
            }
        }

        // 右端の索引(IX1)。ホームにも全アプリ一覧にも同じ部品を出し、触れると一覧に切り替わる(IX6)。
        // 検索画面・`Edit favorites`(自前の索引を持つ)・長押しシートが出ている間は出さない(LP1)。
        if (!searchOpen && !searchMounted && !editOpen && !editMounted && !editPopupOpen && !editPopupMounted && sheetTarget == null && !sheetMounted && popupTarget == null && !popupMounted) {
            val symbols = remember(state.sections.keys) { IndexLayout.symbols(state.sections.keys) }
            IndexWave(
                symbols = symbols,
                active = state.nav.touching,
                onDown = viewModel::onIndexDown,
                onMove = viewModel::onIndexMove,
                onUp = viewModel::onIndexUp,
            )
        }

        // ポップアップカード(PU1)。ホームの行は暗くしない。シートより下。
        if (popupTarget != null || popupMounted) {
            val t = popupTarget ?: lastPopup
            val app = t?.let { target -> state.allApps.firstOrNull { it.packageName == target.packageName } }
            if (t != null && app != null) {
                val cfg = state.popupConfigs[app.packageName] ?: PopupConfig()
                val byPkg = remember(state.allApps) { state.allApps.associateBy { it.packageName } }
                // 背景を持つ面なので、壁紙の色調にかかわらず白系のまま(SPEC-M16 第 3 節)。
                OnDarkSurface {
                    PopupCard(
                        app = app,
                        target = t,
                        notifs = state.notifByPkg[app.packageName].orEmpty(),
                        shortcuts = if (cfg.shortcutsHidden) emptyList() else state.popupShortcuts,
                        otherApps = cfg.apps.mapNotNull { byPkg[it] },
                        widgetIds = cfg.widgets,
                        replyStatus = state.replyStatus,
                        draftFor = viewModel::draftFor,
                        progress = { popupProgress.value },
                        actions = popupActions,
                    )
                }
            }
        }

        // 行の長押しのボトムシート(LP1)。ホーム・全アプリ一覧のどちらの上にも載る。一番上に置く。
        if (sheetTarget != null || sheetMounted) {
            val t = sheetTarget ?: lastSheet
            val app = t?.let { target -> state.allApps.firstOrNull { it.packageName == target.packageName } }
            if (t != null && app != null) {
                // 背景を持つ面なので、壁紙の色調にかかわらず白系のまま(SPEC-M16 第 3 節)。
                OnDarkSurface {
                    ActionSheet(
                        app = app,
                        target = t,
                        isFavorite = app.packageName in state.favoritePackages,
                        hasCustomIcon = app.packageName in customIcons,
                        iconShape = CustomIconRules.effectiveShape(settings.iconShape, customIconShapes[app.packageName]),
                        progress = { sheetProgress.value },
                        onClose = viewModel::closeSheet,
                        onFavorite = { viewModel.addFavoriteAndClose(app.packageName) },
                        onEditFavorites = viewModel::openEditFavorites,
                        onEditPopup = { viewModel.openEditPopup(app.packageName) },
                        onEditIcon = { editIcon(app.packageName) },
                        onIconShape = { viewModel.setIconShape(app.packageName, it) },
                        onResetIcon = { viewModel.resetIconAndClose(app.packageName) },
                        onAppInfo = { viewModel.openAppInfoAndClose(app.packageName) },
                        onUninstall = { viewModel.uninstallAndClose(app.packageName) },
                        onHide = { viewModel.hideApp(app.packageName) },
                        onSettings = { SettingsActivity.start(context); viewModel.closeSheet() },
                    )
                }
            }
        }

        // ミニ咲季 コントロールシート(M1/M4: フェーズ切替・勝負どころ・誤検知報告)。
        if (showMiniSakiControls && miniSaki.enabled) {
            OnDarkSurface {
                FocusGoalsSheet(
                    phase = miniSaki.focusPhase,
                    streakDays = miniSaki.streakDays,
                    goals = miniSaki.focusGoals,
                    hasLastEvent = miniSaki.lastEventType != null,
                    dueReviews = miniSaki.dueReviews,
                    onSelectPhase = { AppContainer.miniSaki.setPhase(it) },
                    onToggleGoal = { AppContainer.miniSaki.toggleFocusGoal(it) },
                    onAddGoal = { AppContainer.miniSaki.addLocalFocusGoal(it) },
                    onRemoveGoal = { AppContainer.miniSaki.removeFocusGoal(it) },
                    onMarkWrong = { AppContainer.miniSaki.markLastEventWrong() },
                    onOpenReview = { showMiniSakiControls = false; showMiniSakiReview = true },
                    onOpenSettings = { showMiniSakiControls = false; SettingsActivity.start(context) },
                    onClose = { showMiniSakiControls = false },
                )
            }
        }

        // ミニ咲季 復習カードシート(M4: 間隔反復)。
        if (showMiniSakiReview && miniSaki.enabled) {
            val dueCards = remember(lifestyle.reviewCards) { ReviewScheduler.due(lifestyle.reviewCards, System.currentTimeMillis()) }
            OnDarkSurface {
                ReviewCardSheet(
                    dueCards = dueCards,
                    onGrade = { id, grade -> AppContainer.miniSaki.gradeReviewCard(id, grade) },
                    onClose = { showMiniSakiReview = false },
                )
            }
        }

        // ミニ咲季 自律実行インボックス(M6「なんで？」・M27b 承認キューカード・M7 A2 束ね承認・VIP 下書き・夜棚卸し)。
        if (showAutonomyInbox && miniSaki.enabled) {
            OnDarkSurface {
                AutonomyInboxSheet(
                    reasonLine = miniSaki.routineReasonLine,
                    approvalCards = approvalCards,
                    expressions = miniSakiExpressions,
                    fallbackAvatar = personaAvatarBitmap,
                    pendingA2 = pendingA2,
                    vipDrafts = vipDrafts,
                    eveningInventory = miniSaki.eveningInventory,
                    recentLogs = recentLogs,
                    onApproveCard = { id, title, body, dest, wrong ->
                        AppContainer.miniSaki.approveServerCard(id, title, body, dest, wrong)
                    },
                    onRejectCard = { id, wrong ->
                        AppContainer.miniSaki.rejectServerCard(id, wrong)
                    },
                    onApproveA2 = { AppContainer.miniSaki.approveA2Item(it) },
                    onRejectA2 = { AppContainer.miniSaki.rejectA2Item(it) },
                    onDeferA2 = { AppContainer.miniSaki.deferA2Item(it) },
                    onCopyVipDraft = { pkg, text ->
                        val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("VIP reply draft", text))
                        Toast.makeText(context.applicationContext, "下書きをコピーしました", Toast.LENGTH_SHORT).show()
                        showAutonomyInbox = false
                        viewModel.launch(pkg)
                    },
                    onAdoptEveningCandidate = { AppContainer.miniSaki.adoptEveningCandidate(it) },
                    onDismissEvening = { AppContainer.miniSaki.dismissEveningInventory() },
                    onClose = { showAutonomyInbox = false },
                )
            }
        }
    }
    }
}

/** 通知アクセスの設定画面への導線(F10)。時計ブロックの次の要素として出す。壁紙の上でも読めるよう暗い半透明の地を敷く。 */
@Composable
private fun NotifAccessBand() {
    val context = LocalContext.current
    BasicText(
        text = stringResource(R.string.notif_enable_band),
        style = TextStyle(color = SurfaceColors.Text, fontSize = 16.sp, shadow = SurfaceColors.TextShadow),
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceColors.Band)
            .clickable {
                try {
                    context.startActivity(
                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                } catch (e: ActivityNotFoundException) {
                    Log.w("HomeScreen", "notification listener settings not found", e)
                }
            }
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp)
            .wrapContentHeight(Alignment.CenterVertically),
    )
}

@Composable
private fun FavoritesList(
    state: HomeUiState,
    onLaunch: (String) -> Unit,
    onLongPress: (String) -> Unit,
    onSwipeRight: (String, Float) -> Unit,
    onSwipeLeft: (String) -> Unit,
    onMediaPrevious: () -> Unit,
    onMediaPlayPause: () -> Unit,
    onMediaNext: () -> Unit,
    onPersonaCard: () -> Unit,
    miniSaki: dev.shinano.launcher.minisaki.domain.MiniSakiUiState,
    miniSakiExpressions: Map<dev.shinano.launcher.minisaki.domain.Expression, android.graphics.Bitmap>,
    onOpenMiniSakiControls: () -> Unit,
    onOpenMiniSakiReview: () -> Unit,
    onOpenAutonomyInbox: () -> Unit,
    onDismissPreflight: () -> Unit,
    onScreenshotSaveMemo: () -> Unit,
    onScreenshotReviewLater: () -> Unit,
    onScreenshotDismiss: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val favorites = state.favorites
    val listState = rememberLazyListState()

    LazyColumn(state = listState, modifier = modifier, contentPadding = contentPadding) {
        // 先頭要素は時計ブロック(HM1)。スクロールで一緒に流れる。
        item(key = "clock") { ClockBlock(showBattery = state.settings.showBattery) }
        // ペルソナカード(M23 / ミニ咲季統合): 時計ブロックの直下。
        val cardState = state.personaCard ?: if (miniSaki.enabled) {
            dev.shinano.launcher.data.PersonaCardState("ミニ咲季", miniSaki.line, 0)
        } else {
            null
        }
        cardState?.let { card ->
            item(key = "persona") {
                val avatar by AppContainer.personaAvatar.image.collectAsStateWithLifecycle()
                val m27Expressions by AppContainer.expressionImages.images.collectAsStateWithLifecycle()
                PersonaCard(
                    state = card,
                    avatar = card.expression?.let { m27Expressions[it] } ?: avatar,
                    onClick = onPersonaCard,
                    miniSaki = miniSaki,
                    expressions = miniSakiExpressions,
                    onOpenControls = onOpenMiniSakiControls,
                    onOpenReview = onOpenMiniSakiReview,
                    onOpenAutonomyInbox = onOpenAutonomyInbox,
                )
            }
        }
        // M2: スクショ仕分けバブル
        miniSaki.pendingScreenshot?.takeIf { miniSaki.enabled }?.let { shot ->
            item(key = "screenshot-bubble") {
                ScreenshotBubble(
                    screenshot = shot,
                    onSaveMemo = onScreenshotSaveMemo,
                    onReviewLater = onScreenshotReviewLater,
                    onDismiss = onScreenshotDismiss,
                )
            }
        }
        // M4: 予定 5 分前プレフライト
        miniSaki.activePreflight?.takeIf { miniSaki.enabled }?.let { pf ->
            item(key = "preflight-banner") {
                PreflightBanner(preflight = pf, onDismiss = onDismissPreflight)
            }
        }
        // メディアプレイヤー(MD1): 時計ブロックの直下。設定 `Media Player` が ON で、再生中(または一時停止から 5 分以内)のとき。
        state.media?.let { m ->
            item(key = "media") { MediaPlayerBlock(m, onPrevious = onMediaPrevious, onPlayPause = onMediaPlayPause, onNext = onMediaNext) }
        }
        // 通知アクセスが有効でない間は表示する(F10。設定 `Home Screen Notifications` が OFF のときは出さない)。有効になれば消える。
        if (state.ready && state.settings.homeNotifications && !state.listenerEnabled) item(key = "notif-band") { NotifAccessBand() }
        // お気に入りが 0 件のときの案内。観察待ち(A-05)の暫定として、時計ブロックのあとに 1 行(SPEC-v0.2 第10節)。
        if (state.ready && favorites.isEmpty()) {
            item(key = "empty") {
                BasicText(
                    text = stringResource(R.string.favorites_empty),
                    style = TextStyle(color = LocalHomeTone.current.subText, fontSize = 16.sp, shadow = LocalHomeTone.current.shadow),
                    modifier = Modifier.padding(start = HomeMetrics.RowIconStart, end = HomeMetrics.RowEnd, top = 8.dp, bottom = 8.dp),
                )
            }
        }
        items(favorites + listOfNotNull(state.suggestedApp), key = { it.packageName }) { app ->
            val pkg = app.packageName
            val notifs = state.notifByPkg[pkg].orEmpty()
            Column(Modifier.animateItem().animateContentSize()) {
                FavoriteRow(
                    app = app,
                    onClick = { onLaunch(pkg) },
                    // 長押しでボトムシート(LP1・LP3)。並べ替え・追加・削除は `Edit favorites` 画面で行う(LP5)。
                    onLongClick = { onLongPress(pkg) },
                    // 右スワイプでポップアップ(GS1)、左スワイプで起動(GS2)。
                    onSwipeRight = { y -> onSwipeRight(pkg, y) },
                    onSwipeLeft = { onSwipeLeft(pkg) },
                    // 通知があれば、行が伸びて最新の 1 件を 3 段で出す(NT1)。展開ボタンはポップアップカードを開く(NT5)。
                    notif = notifs.firstOrNull(),
                )
            }
        }
    }
}

/** GS4: 上スワイプで検索画面が開く距離(観察で、192 dp で開き 160 dp では開かない。仕様の基準は 180 dp。実効距離で 170 dp)。 */
private val SWIPE_UP_THRESHOLD = 170.dp

/** SR1: 検索画面が開くとき、ホームの内容が上へずれる距離(「少し上へ」。観察値はなく暫定)。 */
private val SEARCH_SHIFT = 24.dp
