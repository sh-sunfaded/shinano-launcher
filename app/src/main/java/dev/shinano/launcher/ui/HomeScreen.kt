package dev.shinano.launcher.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import android.util.Log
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
import dev.shinano.launcher.domain.NotifSnapshot
import dev.shinano.launcher.domain.ReplyStatus
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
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
import dev.shinano.launcher.ui.theme.HomeColors
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.shinano.launcher.R
import dev.shinano.launcher.domain.FavoritesOps
import dev.shinano.launcher.domain.IndexLayout
import dev.shinano.launcher.domain.Overlay
import kotlinx.coroutines.flow.first

@Composable
fun HomeScreen(viewModel: HomeViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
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
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
    }

    val swipeUpThresholdPx = with(LocalDensity.current) { SWIPE_UP_THRESHOLD.toPx() }
    val swipeUp = remember(swipeUpThresholdPx) {
        SwipeConnection(swipeUpThresholdPx, downward = false) { viewModel.onSwipeUp() }
    }

    // 壁紙を全面に透過して見せる(HM2)。背景は塗らない。
    Box(Modifier.fillMaxSize()) {
        // 画面全体が 1 本の縦リスト(HM1)。先頭要素の時計ブロックはステータスバーの下端から始まるので、
        // 上の余白はステータスバーの高さ。リストはバーの背後までスクロールする。
        val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        FavoritesList(
            state = state,
            onLaunch = { viewModel.launch(it) },
            onRemove = viewModel::removeFavorite,
            onAppInfo = viewModel::openAppInfo,
            onUninstall = viewModel::uninstall,
            onCommitOrder = viewModel::setFavoriteOrder,
            onToggleExpanded = viewModel::toggleExpanded,
            onOpenNotification = viewModel::openNotification,
            draftFor = viewModel::draftFor,
            onSendReply = viewModel::sendReply,
            onReplyEdited = viewModel::onReplyEdited,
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
                    alpha = (1f - progress.value) * (1f - searchProgress.value)
                    translationY = -SEARCH_SHIFT.toPx() * searchProgress.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                // ホームの上スワイプで検索画面を開く(GS4)。一覧がスクロールで使い切れない余りの距離を数える。
                // しきい値は、192 dp で開き 160 dp では開かない(D-03)。タッチスロップ(約 10 dp)を引いた実効距離で数えるので、
                // 実機で `input swipe` の 188 dp が開く 170 dp にした(180 dp だと 188 dp が開かなかった)。
                // 設定 `Swipe Up for Smart Search`(既定 ON)は M13 で入るので、それまでは常に ON。
                .nestedScroll(swipeUp),
        )

        if (allAppsOpen || overlayMounted) {
            AllAppsOverlay(
                state = state,
                progress = { progress.value },
                onLaunch = viewModel::launch,
                onAddFavorite = viewModel::addFavorite,
                onRemoveFavorite = viewModel::removeFavorite,
                onAppInfo = viewModel::openAppInfo,
                onUninstall = viewModel::uninstall,
                onOpenSearch = viewModel::openSearch,
            )
        }

        // 独立した検索画面(SR1)。
        if (searchOpen || searchMounted) {
            SearchScreen(
                state = state,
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
                .background(Brush.verticalGradient(listOf(HomeColors.StatusScrim, Color.Transparent))),
        )

        // 右端の索引(IX1)。ホームにも全アプリ一覧にも同じ部品を出し、触れると一覧に切り替わる(IX6)。検索画面では出さない。
        if (!searchOpen && !searchMounted) {
            val symbols = remember(state.sections.keys) { IndexLayout.symbols(state.sections.keys) }
            IndexWave(
                symbols = symbols,
                active = state.nav.touching,
                onDown = viewModel::onIndexDown,
                onMove = viewModel::onIndexMove,
                onUp = viewModel::onIndexUp,
            )
        }
    }
}

/** 通知アクセスの設定画面への導線(F10)。時計ブロックの次の要素として出す。壁紙の上でも読めるよう暗い半透明の地を敷く。 */
@Composable
private fun NotifAccessBand() {
    val context = LocalContext.current
    BasicText(
        text = stringResource(R.string.notif_enable_band),
        style = TextStyle(color = HomeColors.Text, fontSize = 16.sp, shadow = HomeColors.TextShadow),
        modifier = Modifier
            .fillMaxWidth()
            .background(HomeColors.Band)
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FavoritesList(
    state: HomeUiState,
    onLaunch: (String) -> Unit,
    onRemove: (String) -> Unit,
    onAppInfo: (String) -> Unit,
    onUninstall: (String) -> Unit,
    onCommitOrder: (List<String>) -> Unit,
    onToggleExpanded: (String) -> Unit,
    onOpenNotification: (NotifSnapshot) -> Unit,
    draftFor: (String) -> TextFieldState,
    onSendReply: (NotifSnapshot) -> Unit,
    onReplyEdited: (String) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val favorites = state.favorites
    val overlayOpen = state.nav.overlay != Overlay.None

    val listState = rememberLazyListState()
    // 並べ替え中の表示順。DataStore 側(favorites)が変わったら作り直す。
    var working by remember(favorites) { mutableStateOf(favorites) }
    var reorderPkg by remember { mutableStateOf<String?>(null) }
    var dragDy by remember { mutableFloatStateOf(0f) }

    // ドラッグ中に他の操作が来たら中断して元に戻す(5.2)。
    val cancelReorder = {
        reorderPkg = null
        dragDy = 0f
        working = favorites
    }
    LaunchedEffect(overlayOpen) { if (overlayOpen) cancelReorder() }
    LaunchedEffect(reorderPkg) {
        if (reorderPkg != null) {
            snapshotFlow { listState.isScrollInProgress }.first { it }
            cancelReorder()
        }
    }

    LazyColumn(state = listState, modifier = modifier, contentPadding = contentPadding) {
        // 先頭要素は時計ブロック(HM1)。スクロールで一緒に流れる。
        item(key = "clock") { ClockBlock() }
        // 通知アクセスが有効でない間は常に表示する(F10)。有効になれば消える。
        if (state.ready && !state.listenerEnabled) item(key = "notif-band") { NotifAccessBand() }
        // お気に入りが 0 件のときの案内。観察待ち(A-05)の暫定として、時計ブロックのあとに 1 行(SPEC-v0.2 第10節)。
        if (state.ready && favorites.isEmpty()) {
            item(key = "empty") {
                BasicText(
                    text = stringResource(R.string.favorites_empty),
                    style = TextStyle(color = HomeColors.SubText, fontSize = 16.sp, shadow = HomeColors.TextShadow),
                    modifier = Modifier.padding(start = HomeMetrics.RowIconStart, end = HomeMetrics.RowEnd, top = 8.dp, bottom = 8.dp),
                )
            }
        }
        items(working, key = { it.packageName }) { app ->
            val pkg = app.packageName
            val isDragged = pkg == reorderPkg
            val rowModifier = if (isDragged) {
                // pointerInput を graphicsLayer より外側に置く: 指と一緒に動く座標系だと移動量が相殺されるため。
                Modifier
                    .zIndex(1f)
                    .pointerInput(pkg) {
                        detectDragGestures(
                            onDrag = { change, amount ->
                                change.consume()
                                dragDy += amount.y
                                val visible = listState.layoutInfo.visibleItemsInfo
                                val me = visible.firstOrNull { it.key == pkg } ?: return@detectDragGestures
                                val center = me.offset + me.size / 2f + dragDy
                                val target = visible.firstOrNull {
                                    it.key != pkg && center >= it.offset && center < it.offset + it.size
                                }
                                if (target != null) {
                                    val from = working.indexOfFirst { it.packageName == pkg }
                                    val to = working.indexOfFirst { it.packageName == target.key }
                                    if (from >= 0 && to >= 0) {
                                        working = FavoritesOps.move(working, from, to)
                                        dragDy += if (to > from) -target.size else target.size
                                    }
                                }
                            },
                            onDragEnd = {
                                val newOrder = working.map { it.packageName }
                                reorderPkg = null
                                dragDy = 0f
                                if (newOrder != favorites.map { it.packageName }) onCommitOrder(newOrder)
                            },
                            onDragCancel = { cancelReorder() },
                        )
                    }
                    .graphicsLayer { translationY = dragDy }
            } else {
                Modifier.animateItem()
            }
            val notifs = state.notifByPkg[pkg].orEmpty()
            Column(rowModifier.animateContentSize()) {
                FavoriteRow(
                    app = app,
                    onClick = { if (reorderPkg != null) cancelReorder() else onLaunch(pkg) },
                    menuItems = listOf(
                        MenuItem(stringResource(R.string.menu_reorder)) {
                            cancelReorder()
                            reorderPkg = pkg
                        },
                        MenuItem(stringResource(R.string.menu_remove_favorite)) {
                            cancelReorder()
                            onRemove(pkg)
                        },
                        MenuItem(stringResource(R.string.menu_app_info)) {
                            cancelReorder()
                            onAppInfo(pkg)
                        },
                        MenuItem(stringResource(R.string.menu_uninstall)) {
                            cancelReorder()
                            onUninstall(pkg)
                        },
                    ),
                    onLongPress = { if (reorderPkg != null) cancelReorder() },
                    highlighted = isDragged,
                    toggle = RowToggle(
                        visible = notifs.isNotEmpty(),
                        expanded = pkg in state.expanded,
                        onClick = { if (reorderPkg != null) cancelReorder() else onToggleExpanded(pkg) },
                    ),
                    badge = state.countByPkg[pkg] ?: 0,
                )
                if (pkg in state.expanded) {
                    notifs.forEach { n ->
                        NotifCard(
                            notif = n,
                            status = ReplyStatus.effective(state.replyStatus[n.key], n.postedAt),
                            draft = if (n.replyTarget != null) draftFor(n.key) else null,
                            onClick = { if (reorderPkg != null) cancelReorder() else onOpenNotification(n) },
                            onSend = { if (reorderPkg != null) cancelReorder() else onSendReply(n) },
                            onEdited = { onReplyEdited(n.key) },
                        )
                    }
                }
            }
        }
    }
}

/** GS4: 上スワイプで検索画面が開く距離(観察で、192 dp で開き 160 dp では開かない。仕様の基準は 180 dp。実効距離で 170 dp)。 */
private val SWIPE_UP_THRESHOLD = 170.dp

/** SR1: 検索画面が開くとき、ホームの内容が上へずれる距離(「少し上へ」。観察値はなく暫定)。 */
private val SEARCH_SHIFT = 24.dp
