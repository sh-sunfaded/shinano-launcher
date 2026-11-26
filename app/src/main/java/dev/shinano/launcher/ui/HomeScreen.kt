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
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.graphics.graphicsLayer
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
import kotlinx.coroutines.flow.first

@Composable
fun HomeScreen(viewModel: HomeViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val progress by animateFloatAsState(
        targetValue = if (state.drawerOpen) 1f else 0f,
        animationSpec = tween(durationMillis = 250),
        label = "drawer",
    )
    var backProgress by remember { mutableFloatStateOf(0f) }

    // 閉じる操作は BACK のみ(5.1)。予測型バックの押しっぱなしプレビューに追従し、キャンセルで元に戻す。
    PredictiveBackHandler(enabled = state.drawerOpen) { events ->
        try {
            events.collect { backProgress = it.progress }
            viewModel.closeDrawer()
        } finally {
            backProgress = 0f
        }
    }

    // Home での BACK は何もしない(N5)。何も受けないと Home の Activity が終了して作り直されるため。
    BackHandler(enabled = !state.drawerOpen) { }

    // Home が前面に戻るたびに通知アクセスの有効状態を再評価する(F10)。
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshListenerEnabled() }

    // ステータスバー・ナビバーのアイコンは、壁紙の上では明るい色。白背景のドロワー(v0.3。M7 で置き換える)が
    // 開いている間だけ暗い色にする。
    val activity = LocalActivity.current
    SideEffect {
        activity?.window?.let { w ->
            WindowInsetsControllerCompat(w, w.decorView).apply {
                isAppearanceLightStatusBars = state.drawerOpen
                isAppearanceLightNavigationBars = state.drawerOpen
            }
        }
    }

    // 壁紙を全面に透過して見せる(HM2)。背景は塗らない。
    Box(
        Modifier
            .fillMaxSize()
            // 2. Home 上の任意位置からの左フリック(縦スクロールとは向きで区別される)
            .then(openDrawerOnLeftDrag(viewModel::openDrawer)),
    ) {
        // 画面全体が 1 本の縦リスト(HM1)。先頭要素の時計ブロックはステータスバーの下端から始まるので、
        // 上の余白はステータスバーの高さ。リストはバーの背後までスクロールする。
        val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        FavoritesList(
            state = state,
            onLaunch = viewModel::launch,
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
            modifier = Modifier.fillMaxSize().imePadding(),
        )

        // 上端 0〜105 dp のステータスバー用の暗いグラデーション(HM2)。タッチは受けない。
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(HomeMetrics.StatusScrimHeight)
                .background(Brush.verticalGradient(listOf(HomeColors.StatusScrim, Color.Transparent))),
        )

        // 1. 右端 24dp からの左スワイプ。ジェスチャーナビの戻ると競合するため除外領域を置く。
        //    除外領域には高さ上限(200dp)があるので、画面中央付近のその範囲に収める。
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .width(24.dp)
                .height(200.dp)
                .systemGestureExclusion()
                .then(openDrawerOnLeftDrag(viewModel::openDrawer)),
        )

        if (progress > 0f) {
            DrawerOverlay(
                state = state,
                progress = progress,
                backProgress = backProgress,
                onQueryChange = viewModel::setQuery,
                onSearch = viewModel::launchFirstMatch,
                onLaunch = viewModel::launch,
                onAddFavorite = viewModel::addFavorite,
                onRemoveFavorite = viewModel::removeFavorite,
                onAppInfo = viewModel::openAppInfo,
                onUninstall = viewModel::uninstall,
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

/** 左方向に一定距離ドラッグ、または速い左フリックで [onOpen] を呼ぶ。 */
@Composable
private fun openDrawerOnLeftDrag(onOpen: () -> Unit): Modifier {
    val thresholdPx = with(LocalDensity.current) { 64.dp.toPx() }
    var total by remember { mutableFloatStateOf(0f) }
    val dragState = rememberDraggableState { total += it }
    return Modifier.draggable(
        state = dragState,
        orientation = Orientation.Horizontal,
        onDragStarted = { total = 0f },
        onDragStopped = { velocity ->
            if (total < -thresholdPx || velocity < -FLICK_VELOCITY_PX) onOpen()
        },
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
    val drawerOpen = state.drawerOpen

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
    LaunchedEffect(drawerOpen) { if (drawerOpen) cancelReorder() }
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

private const val FLICK_VELOCITY_PX = 800f
