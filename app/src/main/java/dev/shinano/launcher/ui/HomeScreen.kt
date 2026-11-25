package dev.shinano.launcher.ui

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.systemGestureExclusion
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.shinano.launcher.R
import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.FavoritesOps
import dev.shinano.launcher.ui.theme.LauncherColors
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

    Box(
        Modifier
            .fillMaxSize()
            .background(LauncherColors.Background)
            // 2. Home 上の任意位置からの左フリック(縦スクロールとは向きで区別される)
            .then(openDrawerOnLeftDrag(viewModel::openDrawer)),
    ) {
        FavoritesList(
            favorites = state.favorites,
            ready = state.ready,
            drawerOpen = state.drawerOpen,
            onLaunch = viewModel::launch,
            onRemove = viewModel::removeFavorite,
            onCommitOrder = viewModel::setFavoriteOrder,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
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
            )
        }
    }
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
    favorites: List<AppEntry>,
    ready: Boolean,
    drawerOpen: Boolean,
    onLaunch: (String) -> Unit,
    onRemove: (String) -> Unit,
    onCommitOrder: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!ready) {
        Box(modifier)
        return
    }
    if (favorites.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            BasicText(
                text = stringResource(R.string.favorites_empty),
                style = TextStyle(color = LauncherColors.SubText, fontSize = 16.sp, textAlign = TextAlign.Center),
                modifier = Modifier.padding(32.dp),
            )
        }
        return
    }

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

    LazyColumn(state = listState, modifier = modifier) {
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
            AppRow(
                app = app,
                onClick = { if (reorderPkg != null) cancelReorder() else onLaunch(pkg) },
                modifier = rowModifier,
                menuItems = listOf(
                    MenuItem(stringResource(R.string.menu_reorder)) {
                        cancelReorder()
                        reorderPkg = pkg
                    },
                    MenuItem(stringResource(R.string.menu_remove_favorite)) {
                        cancelReorder()
                        onRemove(pkg)
                    },
                ),
                onLongPress = { if (reorderPkg != null) cancelReorder() },
                highlighted = isDragged,
            )
        }
    }
}

private const val FLICK_VELOCITY_PX = 800f
