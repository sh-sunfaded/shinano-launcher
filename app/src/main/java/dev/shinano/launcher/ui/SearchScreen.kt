package dev.shinano.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.R
import dev.shinano.launcher.domain.MemoResult
import dev.shinano.launcher.domain.SearchRow
import dev.shinano.launcher.domain.Subtitle
import dev.shinano.launcher.ui.theme.HomeTone
import dev.shinano.launcher.ui.theme.LocalHomeTone
import dev.shinano.launcher.ui.theme.SurfaceColors

/**
 * 独立した検索画面(SPEC-v0.2 SR1〜SR9、根拠 C-01・C-03・C-04)。ホームの上に重なる Compose の状態で、[progress] が開閉(0〜1)。
 *
 * - 入力欄: 角丸の濃紺の帯(384 × 64 dp、左上 (24, 46) dp)、ヒント `Search apps`、右端に ⋮(48 dp)。開いたらフォーカスしてキーボードを出す。
 * - 行(SR4): 高さ約 57 dp、アイコン 38 dp(x=46)、ラベル x=104、2 行(名前 + 副題)。先頭の副題は `Tap Search to open`。
 *   入力が空のときは `Last result` と `Frequently searched`(SR6)。数式が成立するときは先頭に電卓の行(SR5)。
 * - IME の「検索」で、先頭のアプリを起動する。起動しても検索画面は開いたまま(SR8)。
 * - メモ(SPEC-M26): [memoTo] があるときだけ。文字を入れると、入力欄のすぐ下に「{名前}にメモ」の行を出す(一覧と一緒に動かず、キーボードにも隠れない)。
 *   入力欄は 4 行まで折り返す。キーボードの「検索」と、つないだキーボードの Enter は、これまでどおりアプリを開く。
 *   改行は入らず(貼り付けた文の改行は残る)、メモの保存は、行を押したときだけ。
 * - 閉じ方(SR7): BACK 1 回目でキーボードだけ(システムが処理)、2 回目で画面。下スワイプでも閉じる。空き領域のタップでは閉じない。
 * - キーボードが閉じているとき、右下にキーボードを出すボタン(56 dp)を出す。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(
    state: HomeUiState,
    memoTo: String?,
    memoResult: MemoResult?,
    onMemo: (text: String, onSaved: () -> Unit) -> Unit,
    progress: () -> Float,
    onQueryChange: (String) -> Unit,
    onLaunch: (String) -> Unit,
    onSearch: () -> Unit,
    onClose: () -> Unit,
    onMenu: () -> Unit,
) {
    val density = LocalDensity.current
    val statusInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val imeVisible = WindowInsets.isImeVisible
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }

    // 入力は TextFieldState が同期的に持つ(非同期の StateFlow 経由だとカーソルが跳ぶため)。Activity の再作成に備えて、初期値は ViewModel の入力。
    val field = rememberTextFieldState(initialText = state.query)
    val latestOnQueryChange by rememberUpdatedState(onQueryChange)
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.collect { latestOnQueryChange(it) }
    }
    // 開いたらフォーカスしてキーボードを出す(SR2)。
    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }

    // 下スワイプで閉じる(SR7)。一覧が先頭にあるのに、さらに下へ引かれた分を数える。距離の観察値はなく、暫定で 120 dp。
    val closeThresholdPx = with(density) { SWIPE_DOWN_CLOSE.toPx() }
    val closeConnection = remember(closeThresholdPx) { SwipeConnection(closeThresholdPx, downward = true) { onClose() } }

    val barTop = statusInset + 4.dp
    var barHeight by remember { mutableStateOf(BAR_HEIGHT) }
    val showMemo = memoTo != null && (field.text.isNotBlank() || memoResult != null)
    val belowBar = barTop + barHeight + 12.dp

    Box(Modifier.fillMaxSize()) {
        // 背景の暗幕(黒の不透明度 約 0.27)。タッチは下のホームに通さない。空き領域のタップでは閉じない。
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = SCRIM_MAX_ALPHA * progress() }
                // TN5: Light は黒、Dark は白(不透明度は同じ)。
                .background(LocalHomeTone.current.veil)
                .pointerInput(Unit) { detectTapGestures { } },
        )

        // 行は、フェードインしながら出る(候補がフェードイン)。
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                alpha = progress()
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
        ) {
            LazyColumn(
                // メモの行があるときは、その下だけを一覧にする(スクロールした行が、メモの行に重ならないように)。
                modifier = Modifier.fillMaxSize().padding(top = if (showMemo) belowBar + ROW_HEIGHT else 0.dp).imePadding().nestedScroll(closeConnection),
                contentPadding = PaddingValues(
                    start = HomeMetrics.ColumnStart,
                    end = HomeMetrics.ColumnEnd,
                    top = if (showMemo) 0.dp else belowBar,
                    bottom = navInset,
                ),
            ) {
                items(state.searchRows, key = { rowKey(it) }) { row ->
                    when (row) {
                        is SearchRow.Calc -> CalcRow(row.text)
                        is SearchRow.App -> SearchAppRow(row, onClick = { onLaunch(row.app.packageName) })
                    }
                }
            }
            if (showMemo) {
                MemoRow(
                    name = memoTo.orEmpty(),
                    result = memoResult,
                    onSave = {
                        val text = field.text.toString()
                        // 保存している間に書き足されていたら、消さない。
                        onMemo(text) { if (field.text.toString() == text) field.clearText() }
                    },
                    modifier = Modifier.padding(start = HomeMetrics.ColumnStart, end = HomeMetrics.ColumnEnd, top = belowBar),
                )
            }
        }

        // 入力欄(上から降りてくる)。
        val barOffsetPx = with(density) { (barTop + barHeight).toPx() }
        Row(
            Modifier
                .padding(top = barTop, start = 24.dp, end = 24.dp)
                .fillMaxWidth()
                .onSizeChanged { barHeight = with(density) { it.height.toDp() } }
                .heightIn(min = BAR_HEIGHT)
                .graphicsLayer { translationY = -(1f - progress()) * barOffsetPx }
                .background(BAR_FILL, RoundedCornerShape(28.dp)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                state = field,
                lineLimits = if (memoTo == null) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(maxHeightInLines = MEMO_LINES),
                // 複数行では行の高さを決めておく(決めないと、日本語の行が高くなり、4 行が収まらない)。
                textStyle = TextStyle(color = SurfaceColors.Text, fontSize = 18.sp, lineHeight = if (memoTo == null) TextUnit.Unspecified else 26.sp),
                cursorBrush = SolidColor(SurfaceColors.Text),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = { onSearch() },
                modifier = Modifier.weight(1f).padding(start = 24.dp, end = 4.dp, top = 12.dp, bottom = 12.dp).focusRequester(focus).onPreviewKeyEvent {
                    // 複数行の入力欄では、つないだキーボードの Enter が改行になる。1 行のときと同じく「検索」にする。
                    val enter = memoTo != null && (it.key == Key.Enter || it.key == Key.NumPadEnter)
                    if (enter && it.type == KeyEventType.KeyDown) onSearch()
                    enter
                }, // 入力欄は 308 × 48 dp(x=48〜356)、⋮ は x=360〜
                decorator = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (field.text.isEmpty()) {
                            BasicText(
                                text = stringResource(R.string.search_hint),
                                style = TextStyle(color = SurfaceColors.SubText, fontSize = 18.sp),
                            )
                        }
                        inner()
                    }
                },
            )
            MenuButton(onMenu)
        }

        // キーボードが閉じているとき、右下にキーボードを出すボタン(SR2)。IX7 の検索ボタンと同じ位置・大きさ。
        if (!imeVisible) {
            KeyboardButton(
                onClick = { focus.requestFocus(); keyboard?.show() },
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
    }
}

private fun rowKey(row: SearchRow): String = when (row) {
    is SearchRow.Calc -> "calc"
    is SearchRow.App -> "a-${row.app.packageName}-${row.subtitle?.name}"
}

/** アプリの行(SR4): 高さ約 57 dp、アイコン 38 dp、ラベルは列の左から 64 dp(画面の x=104)。 */
@Composable
private fun SearchAppRow(row: SearchRow.App, onClick: () -> Unit) {
    val tone = LocalHomeTone.current
    val noIndication = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .height(ROW_HEIGHT)
            .pressHighlight()
            .clickable(interactionSource = noIndication, indication = null, onClick = onClick)
            .padding(start = HomeMetrics.RowIconStart, end = HomeMetrics.RowEnd),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(row.app.packageName, ICON_SIZE)
        Spacer(Modifier.width(ICON_LABEL_GAP))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            BasicText(
                text = row.app.label,
                style = rowTextStyle(16.sp, 22.8.sp, tone.text, tone),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            row.subtitle?.let {
                BasicText(
                    text = subtitleText(it),
                    style = rowTextStyle(13.sp, 20.sp, tone.subText, tone),
                    maxLines = 1,
                )
            }
        }
    }
}

/** メモの行(SPEC-M26)。大きさはアプリの行と同じ。[result] があるときは、保存の結果を出す。 */
@Composable
private fun MemoRow(name: String, result: MemoResult?, onSave: () -> Unit, modifier: Modifier = Modifier) {
    val tone = LocalHomeTone.current
    val noIndication = remember { MutableInteractionSource() }
    val (title, hint) = when (result) {
        null -> stringResource(R.string.memo_save, name) to stringResource(R.string.memo_save_hint)
        MemoResult.Saved -> stringResource(R.string.memo_saved) to null
        MemoResult.TooLong -> stringResource(R.string.memo_too_long) to null
        MemoResult.Full -> stringResource(R.string.memo_full) to stringResource(R.string.memo_full_hint)
        MemoResult.Failed -> stringResource(R.string.memo_failed) to null
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(ROW_HEIGHT)
            .then(
                if (result == MemoResult.Saved) Modifier
                else Modifier.pressHighlight().clickable(interactionSource = noIndication, indication = null, role = Role.Button, onClick = onSave),
            )
            .semantics(mergeDescendants = true) { if (result != null) liveRegion = LiveRegionMode.Polite }
            .padding(start = HomeMetrics.RowIconStart, end = HomeMetrics.RowEnd),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(ICON_SIZE)) {
            val w = size.width
            drawRoundRect(CALC_ICON_FILL, cornerRadius = CornerRadius(w * 0.28f))
            val pen = Stroke(width = w * 0.07f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val mark = Path().apply {
                if (result == MemoResult.Saved) {
                    moveTo(w * 0.29f, w * 0.52f); lineTo(w * 0.44f, w * 0.67f); lineTo(w * 0.72f, w * 0.35f)
                } else {
                    // 鉛筆。
                    moveTo(w * 0.27f, w * 0.73f); lineTo(w * 0.31f, w * 0.56f); lineTo(w * 0.61f, w * 0.26f)
                    lineTo(w * 0.74f, w * 0.39f); lineTo(w * 0.44f, w * 0.69f); close()
                }
            }
            drawPath(mark, CALC_ICON_INK, style = pen)
        }
        Spacer(Modifier.width(ICON_LABEL_GAP))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            BasicText(title, style = rowTextStyle(16.sp, 22.8.sp, tone.text, tone), maxLines = 1, overflow = TextOverflow.Ellipsis)
            hint?.let { BasicText(it, style = rowTextStyle(13.sp, 20.sp, tone.subText, tone), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** 電卓の行(SR5): アイコン 36 dp の角丸、結果の数字だけを約 24 sp で、x=104 dp から。 */
@Composable
private fun CalcRow(text: String) {
    val tone = LocalHomeTone.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(ROW_HEIGHT)
            .padding(start = HomeMetrics.RowIconStart + 1.dp, end = HomeMetrics.RowEnd),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(36.dp)) {
            drawRoundRect(CALC_ICON_FILL, cornerRadius = CornerRadius(size.width * 0.28f))
            // 電卓の記号(+ と = の簡単な線)。
            val w = size.width
            val stroke = Stroke(width = w * 0.07f, cap = StrokeCap.Round)
            val ink = CALC_ICON_INK
            drawRoundRect(ink, topLeft = Offset(w * 0.22f, w * 0.20f), size = Size(w * 0.56f, w * 0.16f), cornerRadius = CornerRadius(w * 0.04f), style = stroke)
            drawLine(ink, Offset(w * 0.28f, w * 0.52f), Offset(w * 0.42f, w * 0.52f), strokeWidth = w * 0.07f, cap = StrokeCap.Round)
            drawLine(ink, Offset(w * 0.35f, w * 0.45f), Offset(w * 0.35f, w * 0.59f), strokeWidth = w * 0.07f, cap = StrokeCap.Round)
            drawLine(ink, Offset(w * 0.58f, w * 0.52f), Offset(w * 0.72f, w * 0.52f), strokeWidth = w * 0.07f, cap = StrokeCap.Round)
            drawLine(ink, Offset(w * 0.28f, w * 0.72f), Offset(w * 0.42f, w * 0.72f), strokeWidth = w * 0.07f, cap = StrokeCap.Round)
            drawLine(ink, Offset(w * 0.58f, w * 0.69f), Offset(w * 0.72f, w * 0.69f), strokeWidth = w * 0.07f, cap = StrokeCap.Round)
            drawLine(ink, Offset(w * 0.58f, w * 0.77f), Offset(w * 0.72f, w * 0.77f), strokeWidth = w * 0.07f, cap = StrokeCap.Round)
        }
        Spacer(Modifier.width(CALC_ICON_LABEL_GAP))
        BasicText(
            text = text,
            style = TextStyle(color = tone.text, fontSize = 24.sp, shadow = tone.shadow),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun subtitleText(s: Subtitle): String = stringResource(
    when (s) {
        Subtitle.TapSearchToOpen -> R.string.search_tap_to_open
        Subtitle.LastResult -> R.string.search_last_result
        Subtitle.FrequentlySearched -> R.string.search_frequent
    },
)

private fun rowTextStyle(size: androidx.compose.ui.unit.TextUnit, lineHeight: androidx.compose.ui.unit.TextUnit, color: Color, tone: HomeTone) = TextStyle(
    color = color,
    fontSize = size,
    lineHeight = lineHeight,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    shadow = tone.shadow,
)

/** 入力欄の右端の ⋮ ボタン(48 dp)。検索設定のシート(`Smart Search`)は設定画面と一緒に M13 で入る。それまでは何も起きない。 */
@Composable
private fun MenuButton(onClick: () -> Unit) {
    val noIndication = remember { MutableInteractionSource() }
    Box(
        Modifier.size(48.dp).clickable(interactionSource = noIndication, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(20.dp)) {
            val r = size.width * 0.09f
            for (i in 0..2) drawCircle(SurfaceColors.Text, radius = r, center = Offset(size.width / 2f, size.height * (0.2f + 0.3f * i)))
        }
    }
}

/** キーボードを出すボタン(円形 56 dp、右 58 dp・下 60 dp)。 */
@Composable
private fun KeyboardButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val noIndication = remember { MutableInteractionSource() }
    Box(
        modifier
            .padding(end = HomeMetrics.ColumnEnd, bottom = 60.dp)
            .size(56.dp)
            .clip(CircleShape)
            .background(FAB_FILL)
            .clickable(interactionSource = noIndication, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(26.dp)) {
            // キーボードの記号(角丸の枠と、キーの点)。
            val w = size.width
            drawRoundRect(SurfaceColors.Text, topLeft = Offset(0f, w * 0.18f), size = Size(w, w * 0.64f), cornerRadius = CornerRadius(w * 0.1f), style = Stroke(width = w * 0.08f))
            for (row in 0..1) for (col in 0..3) {
                drawCircle(SurfaceColors.Text, radius = w * 0.045f, center = Offset(w * (0.2f + 0.2f * col), w * (0.36f + 0.16f * row)))
            }
            drawLine(SurfaceColors.Text, Offset(w * 0.3f, w * 0.68f), Offset(w * 0.7f, w * 0.68f), strokeWidth = w * 0.07f, cap = StrokeCap.Round)
        }
    }
}

/**
 * 縦のスクロールが一覧に使い切られたあとの余り([downward] なら下向き、そうでなければ上向き)を数え、
 * 距離がしきい値に達したら [onTrigger] を 1 回呼ぶ。ホームの上スワイプ(GS4)と、検索画面の下スワイプ(SR7)で使う。
 * 一覧がスクロールできる間は余りが出ないので、スクロールの操作とは取り合わない。
 */
class SwipeConnection(
    private val thresholdPx: Float,
    private val downward: Boolean,
    private val onTrigger: () -> Unit,
) : NestedScrollConnection {
    private var total = 0f
    private var fired = false

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput) {
            total += if (downward) available.y else -available.y
            if (total < 0f) total = 0f
            if (!fired && total >= thresholdPx) {
                fired = true
                onTrigger()
            }
        }
        return Offset.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        total = 0f
        fired = false
        return Velocity.Zero
    }
}

private val BAR_HEIGHT = 64.dp
private const val MEMO_LINES = 4
private val ROW_HEIGHT = 56.8.dp
private val ICON_SIZE = 38.dp
private val ICON_LABEL_GAP = 20.dp
private val CALC_ICON_LABEL_GAP = 21.dp
private val SWIPE_DOWN_CLOSE = 120.dp
private const val SCRIM_MAX_ALPHA = 0.27f
private val BAR_FILL = Color(0xF00A122A)
private val FAB_FILL = Color(0xE6232840)
private val CALC_ICON_FILL = Color(0xFFA9B6FF)
private val CALC_ICON_INK = Color(0xFF232840)
