package dev.shinano.launcher.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.R
import dev.shinano.launcher.data.ShortcutEntry
import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.NotifAction
import dev.shinano.launcher.domain.NotifFormat
import dev.shinano.launcher.domain.NotifSnapshot
import dev.shinano.launcher.domain.NotifSwipe
import dev.shinano.launcher.domain.PopupPlacement
import dev.shinano.launcher.domain.PopupTarget
import dev.shinano.launcher.domain.ReplyStatus
import dev.shinano.launcher.ui.theme.SurfaceColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** カードのハンドラの束(引数が多くなりすぎないよう、まとめる)。 */
class PopupActions(
    val onClose: () -> Unit,
    val onLaunchApp: () -> Unit,
    val onLaunchOtherApp: (String) -> Unit,
    val onShortcut: (ShortcutEntry) -> Unit,
    val onOpenNotification: (NotifSnapshot) -> Unit,
    val onDismiss: (NotifSnapshot) -> Unit,
    val onDismissAll: () -> Unit,
    val onNotifAction: (NotifAction) -> Unit,
    val onStartReply: (String) -> Unit,
    val onSendReply: (NotifSnapshot) -> Unit,
    val onReplyEdited: (String) -> Unit,
)

/**
 * ポップアップカード(SPEC-v0.2 PU1・PU2・NT6〜NT10、根拠 D-01・E-02・D-02・E-04・E-08)。ホームの行の右スワイプか `>` で開く、そのアプリのカード。
 *
 * - 角丸約 26 dp の濃紺(`#0A122A`)、**幅 352 dp**(x=40〜392 dp)。縦位置は [PopupPlacement](押した行の縦の中央にそろえ、
 *   上端は y=302 dp、下端は画面の下端から 40 dp より外に出ない)。高さは**中身を測って**決め、上限 500 dp(超えたらカード内でスクロール)。
 * - **ホームの行は暗くせず、そのまま見せる**。開くアニメは約 230 ms。BACK、またはカードの外側のタップで閉じる。**下スワイプでは閉じない**。
 * - 中身(上から): 見出し(48 dp。`↗ アプリ名`。タップでそのアプリを起動。通知があるとき右端に `すべて消去`)→ **通知**(新しい順。NT6)
 *   → ショートカット(PU2。`Edit <App> pop-up` で出さないにもできる)→ 足した**ほかのアプリ**(PU3)→ **ウィジェット**(PU4)。
 * - 通知: 左右どちらかにスワイプして消す(NT7)。本文のタップは `contentIntent`(NT10。カードは閉じない)。
 * - **返信**(NT9): 通知が 1 件のときは、カードの下端に入力欄が最初から出る。複数のときは `Reply` ボタンで、その 1 件に絞って入力欄を出す
 *   (キーボードが出て、カードはキーボードの上 16 dp に収まるよう上へ移る)。
 */
@Composable
fun PopupCard(
    app: AppEntry,
    target: PopupTarget,
    notifs: List<NotifSnapshot>,
    shortcuts: List<ShortcutEntry>,
    otherApps: List<AppEntry>,
    widgetIds: List<Int>,
    replyStatus: Map<String, ReplyStatus>,
    draftFor: (String) -> TextFieldState,
    progress: () -> Float,
    actions: PopupActions,
) {
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    // 返信に絞っている通知。消えていたら一覧に戻る。
    val replying = target.replyKey?.let { key -> notifs.firstOrNull { it.key == key } }
    val shown = if (replying != null) listOf(replying) else notifs.take(CARD_CAP)
    // NT9: 通知が 1 件で返信できるときは、入力欄が最初から出る。複数のときは、`Reply` で絞ったあと。
    val replyTargetNotif = shown.singleOrNull()?.takeIf { it.replyTarget != null }

    Box(Modifier.fillMaxSize()) {
        // カードの外側。タップで閉じる。ドラッグ(スクロール・下スワイプ)は受けて捨てる(下のホームを動かさない。下スワイプでは閉じない)。
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { actions.onClose() } }
                .pointerInput(Unit) { detectDragGestures { change, _ -> change.consume() } },
        )

        Column(
            Modifier
                // 中身を測ってから、位置を決める(PU1)。キーボードが出ているときは、下端をキーボードの 16 dp 上にそろえる(NT9)。
                .layout { measurable, c ->
                    val placeable = measurable.measure(c.copy(minWidth = 0, minHeight = 0))
                    val d = density.density
                    val keyboardPx = ime.getBottom(density)
                    layout(c.maxWidth, c.maxHeight) {
                        val heightDp = placeable.height / d
                        val screenDp = c.maxHeight / d
                        val keyboardDp = keyboardPx / d
                        val topDp = if (keyboardDp > 0f) {
                            PopupPlacement.topAboveKeyboard(heightDp, screenDp, keyboardDp)
                        } else {
                            PopupPlacement.top(target.anchorCenter, heightDp, screenDp)
                        }
                        placeable.place((PopupPlacement.LEFT * d).roundToInt(), (topDp * d).roundToInt())
                    }
                }
                .graphicsLayer {
                    val p = progress()
                    alpha = p
                    val sc = 0.94f + 0.06f * p
                    scaleX = sc
                    scaleY = sc
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .width(PopupPlacement.WIDTH.dp)
                // 通知を消したあと、残りは詰めて並び直す(NT7。約 400 ms)。
                .animateContentSize(tween(400))
                .heightIn(max = PopupPlacement.MAX_HEIGHT.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(CARD_FILL)
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            Header(app, hasNotifs = notifs.isNotEmpty(), onLaunchApp = actions.onLaunchApp, onDismissAll = actions.onDismissAll)
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = if (replyTargetNotif != null) 0.dp else PopupPlacement.PADDING.dp),
            ) {
                val multiple = shown.size > 1
                shown.forEach { n ->
                    NotificationItem(
                        n = n,
                        status = ReplyStatus.effective(replyStatus[n.key], n.postedAt),
                        // `Reply` ボタンは、通知が複数のときの一覧にだけ出る(1 件のときは入力欄が出ている)。
                        showReplyButton = multiple && n.replyTarget != null,
                        actions = actions,
                    )
                }
                if (replying == null) {
                    shortcuts.forEach { s -> ShortcutRow(s, onClick = { actions.onShortcut(s) }) }
                    // PU2: ポップアップに足した「ほかのアプリ」→ ウィジェット(PU4)。
                    otherApps.forEach { a -> OtherAppRow(a, onClick = { actions.onLaunchOtherApp(a.packageName) }) }
                    widgetIds.forEach { id -> WidgetItem(id) }
                }
            }
            if (replyTargetNotif != null) {
                ReplyBar(
                    n = replyTargetNotif,
                    status = ReplyStatus.effective(replyStatus[replyTargetNotif.key], replyTargetNotif.postedAt),
                    draft = draftFor(replyTargetNotif.key),
                    focusOnShow = replying != null,
                    onSend = { actions.onSendReply(replyTargetNotif) },
                    onEdited = { actions.onReplyEdited(replyTargetNotif.key) },
                )
            }
        }
    }
}

/** 見出し(PU2): `↗ アプリ名`(タップでそのアプリを起動)と、通知があるとき右端に `すべて消去`(NT8。48 × 48 dp)。 */
@Composable
private fun Header(app: AppEntry, hasNotifs: Boolean, onLaunchApp: () -> Unit, onDismissAll: () -> Unit) {
    val noIndication = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .height(PopupPlacement.HEADER.dp)
            .padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .height(PopupPlacement.HEADER.dp)
                .clickable(interactionSource = noIndication, indication = null, onClick = onLaunchApp)
                .padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(18.dp)) {
                val w = size.width
                val sw = w * 0.1f
                // 外へ出る矢印(右上向き)。
                drawLine(SurfaceColors.Text, Offset(w * 0.30f, w * 0.70f), Offset(w * 0.82f, w * 0.18f), strokeWidth = sw, cap = StrokeCap.Round)
                val head = Path().apply { moveTo(w * 0.46f, w * 0.18f); lineTo(w * 0.82f, w * 0.18f); lineTo(w * 0.82f, w * 0.54f) }
                drawPath(head, SurfaceColors.Text, style = Stroke(width = sw, cap = StrokeCap.Round))
            }
            Spacer(Modifier.width(10.dp))
            BasicText(
                text = app.label,
                style = TextStyle(color = SurfaceColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (hasNotifs) {
            Box(
                Modifier
                    .size(48.dp)
                    .clickable(interactionSource = noIndication, indication = null, onClick = onDismissAll),
                contentAlignment = Alignment.Center,
            ) {
                // clear_all: 長さの違う 3 本の横線。
                Canvas(Modifier.size(24.dp)) {
                    val u = size.width / 24f
                    val sw = 2f * u
                    drawLine(SurfaceColors.Text, Offset(7f * u, 6f * u), Offset(21f * u, 6f * u), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(SurfaceColors.Text, Offset(3f * u, 12f * u), Offset(21f * u, 12f * u), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(SurfaceColors.Text, Offset(7f * u, 18f * u), Offset(21f * u, 18f * u), strokeWidth = sw, cap = StrokeCap.Round)
                }
            }
        }
    }
}

/**
 * 通知 1 件(NT6): 大きい画像 38 dp(x=56 dp)、`タイトル · 時間`(x=118 dp、16 sp)、本文(x=56 dp から幅 320 dp、14 sp、最大 2 行)、
 * アクションのボタン(高さ 32 dp、角丸、濃い青の地、青い文字、間 8 dp)。左右どちらにスワイプしても消す(NT7)。
 */
@Composable
private fun NotificationItem(n: NotifSnapshot, status: ReplyStatus?, showReplyButton: Boolean, actions: PopupActions) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val offset = remember(n.key) { Animatable(0f) }
    val onDismiss by rememberUpdatedState { actions.onDismiss(n) }
    val sent = status is ReplyStatus.Sent
    val textColor = if (sent) SurfaceColors.Faint else SurfaceColors.Text
    val age = remember(n.postedAt) { NotifFormat.age(n.postedAt, System.currentTimeMillis()) }
    val title = n.title?.takeIf { it.isNotBlank() } ?: n.packageName
    val buttons = n.actions.filter { it.title.isNotBlank() && (!it.isReply || showReplyButton) }
    val noIndication = remember { MutableInteractionSource() }

    Box(
        Modifier
            .fillMaxWidth()
            .clipToBounds()
            .pointerInput(n.key) {
                val widthPx = size.width.toFloat()
                detectHorizontalDragGestures(
                    onDragEnd = {
                        val x = offset.value
                        scope.launch {
                            if (NotifSwipe.shouldDismiss(x / density.density)) {
                                offset.animateTo(if (x > 0) widthPx else -widthPx, tween(160))
                                onDismiss()
                                // 消せなかったときは、元の位置へ戻す(消えれば、この項目ごと無くなる)。
                                delay(1500)
                                offset.animateTo(0f, tween(150))
                            } else {
                                offset.animateTo(0f, tween(150))
                            }
                        }
                    },
                    onDragCancel = { scope.launch { offset.animateTo(0f, tween(150)) } },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        scope.launch { offset.snapTo(offset.value + amount) }
                    },
                )
            },
    ) {
        // 後ろの明るい青の地と `Dismiss` の文字+アイコン(NT7)。
        if (offset.value != 0f) {
            Row(
                Modifier
                    .matchParentSize()
                    .background(DISMISS_FILL)
                    .padding(horizontal = 24.dp),
                horizontalArrangement = if (offset.value > 0f) Arrangement.Start else Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(18.dp)) {
                    val w = size.width
                    drawLine(DISMISS_INK, Offset(w * 0.2f, w * 0.2f), Offset(w * 0.8f, w * 0.8f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
                    drawLine(DISMISS_INK, Offset(w * 0.8f, w * 0.2f), Offset(w * 0.2f, w * 0.8f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
                }
                Spacer(Modifier.width(8.dp))
                BasicText(text = stringResource(R.string.notif_dismiss), style = TextStyle(color = DISMISS_INK, fontSize = 16.sp, fontWeight = FontWeight.Medium))
            }
        }
        Column(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .fillMaxWidth()
                .background(CARD_FILL)
                .padding(horizontal = 16.dp),
        ) {
            // 画像・タイトル・本文は、タップで `contentIntent`(NT10)。ボタンは別。
            Column(Modifier.clickable(interactionSource = noIndication, indication = null) { actions.onOpenNotification(n) }) {
                Spacer(Modifier.height(PopupPlacement.NOTIF_TOP.dp))
                Row(Modifier.height(PopupPlacement.NOTIF_IMAGE.dp), verticalAlignment = Alignment.CenterVertically) {
                    NotificationImage(n)
                    Spacer(Modifier.width(24.dp))
                    BasicText(
                        text = "$title · $age",
                        style = TextStyle(color = textColor, fontSize = 16.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(PopupPlacement.NOTIF_GAP.dp))
                if (!n.text.isNullOrBlank()) {
                    BasicText(
                        text = n.text,
                        style = TextStyle(
                            color = if (sent) SurfaceColors.Faint else SurfaceColors.SubText,
                            fontSize = 14.sp,
                            lineHeight = PopupPlacement.NOTIF_LINE.sp,
                            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                        ),
                        maxLines = if (n.isRewritten) 4 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Spacer(Modifier.height(PopupPlacement.NOTIF_LINE.dp))
                }
                // 言い換えた通知は、原文も出す(SPEC-M18 第3節)。
                n.original?.let { original ->
                    BasicText(
                        text = "元の通知: $original",
                        style = TextStyle(color = SurfaceColors.Faint, fontSize = 13.sp, lineHeight = 19.sp),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (buttons.isNotEmpty()) {
                Spacer(Modifier.height(PopupPlacement.NOTIF_BUTTON_GAP.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    buttons.take(3).forEach { a ->
                        BasicText(
                            text = a.title,
                            style = TextStyle(color = BUTTON_TEXT, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .height(PopupPlacement.NOTIF_BUTTON.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(BUTTON_FILL)
                                .clickable(interactionSource = noIndication, indication = null) {
                                    if (a.isReply) actions.onStartReply(n.key) else actions.onNotifAction(a)
                                }
                                .padding(horizontal = 14.dp)
                                .wrapContentHeight(Alignment.CenterVertically),
                        )
                    }
                }
            }
            Spacer(Modifier.height(PopupPlacement.NOTIF_BOTTOM.dp))
        }
    }
}

/** NT6: 大きい画像(送信者の画像など。丸く切り抜く)。なければアプリのアイコン。 */
@Composable
private fun NotificationImage(n: NotifSnapshot) {
    val context = LocalContext.current
    val bitmap = remember(n.key, n.postedAt) {
        n.largeIcon?.let { icon -> runCatching { icon.loadDrawable(context)?.toBitmap(76, 76)?.asImageBitmap() }.getOrNull() }
    }
    if (bitmap != null) {
        Image(bitmap = bitmap, contentDescription = null, modifier = Modifier.size(38.dp).clip(CircleShape))
    } else {
        AppIcon(n.packageName, 38.dp)
    }
}

/**
 * 返信の入力欄(NT9): カードの下端に **352 × 48 dp**、角丸のピル、青い枠、ヒント `Reply`、右に送信アイコン 36 dp。
 * [focusOnShow] のとき(`Reply` で絞った)は、出すと同時にフォーカスしてキーボードを上げる。送信後は薄い `送信済み` の表示(6.3 の 4)、
 * 失敗したときは、入力を残したまま `送れませんでした`(6.3 の 5)。
 */
@Composable
private fun ReplyBar(
    n: NotifSnapshot,
    status: ReplyStatus?,
    draft: TextFieldState,
    focusOnShow: Boolean,
    onSend: () -> Unit,
    onEdited: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    val latestOnEdited by rememberUpdatedState(onEdited)
    LaunchedEffect(n.key) {
        if (focusOnShow) {
            focus.requestFocus()
            keyboard?.show()
        }
    }
    // 失敗表示のあとに入力が編集されたら、表示を消す。
    LaunchedEffect(draft) {
        snapshotFlow { draft.text.toString() }.drop(1).collect { latestOnEdited() }
    }
    if (status is ReplyStatus.Sent) {
        BasicText(
            text = stringResource(R.string.reply_sent),
            style = TextStyle(color = SurfaceColors.Faint, fontSize = 14.sp),
            modifier = Modifier.padding(start = 16.dp, bottom = 16.dp),
        )
        return
    }
    val canSend = draft.text.isNotBlank()
    val noIndication = remember { MutableInteractionSource() }
    Column {
        if (status is ReplyStatus.Failed) {
            BasicText(
                text = stringResource(R.string.reply_failed),
                style = TextStyle(color = SurfaceColors.Text, fontSize = 13.sp),
                modifier = Modifier.padding(start = 16.dp, bottom = 6.dp),
            )
        }
        BasicTextField(
            state = draft,
            lineLimits = TextFieldLineLimits.SingleLine,
            textStyle = TextStyle(color = SurfaceColors.Text, fontSize = 16.sp),
            cursorBrush = SolidColor(SurfaceColors.Text),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            onKeyboardAction = { if (canSend) onSend() },
            modifier = Modifier.fillMaxWidth().height(PopupPlacement.REPLY_HEIGHT.dp).focusRequester(focus),
            decorator = { inner ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(PopupPlacement.REPLY_HEIGHT.dp)
                        .border(1.5.dp, REPLY_BORDER, RoundedCornerShape(24.dp))
                        .padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (draft.text.isEmpty()) {
                            BasicText(text = stringResource(R.string.reply_hint), style = TextStyle(color = SurfaceColors.SubText, fontSize = 16.sp))
                        }
                        inner()
                    }
                    // 送信アイコン(36 dp)。入力があるときだけ押せる。
                    Box(
                        Modifier
                            .size(36.dp)
                            .then(if (canSend) Modifier.clickable(interactionSource = noIndication, indication = null, onClick = onSend) else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(Modifier.size(20.dp)) {
                            val w = size.width
                            val plane = Path().apply { moveTo(w * 0.05f, w * 0.1f); lineTo(w * 0.97f, w * 0.5f); lineTo(w * 0.05f, w * 0.9f); lineTo(w * 0.25f, w * 0.5f); close() }
                            drawPath(plane, if (canSend) REPLY_BORDER else SurfaceColors.Faint)
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun ShortcutRow(entry: ShortcutEntry, onClick: () -> Unit) {
    val noIndication = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .height(PopupPlacement.SHORTCUT_PITCH.dp)
            .clickable(interactionSource = noIndication, indication = null, onClick = onClick)
            .padding(start = 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // アイコン 38 dp。白い角丸の下地に、ショートカットのアイコンを載せる。
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(SHORTCUT_ICON_BASE), contentAlignment = Alignment.Center) {
            entry.icon?.let { Image(bitmap = it, contentDescription = null, modifier = Modifier.size(30.dp)) }
        }
        Spacer(Modifier.width(24.dp))
        BasicText(
            text = entry.label,
            style = TextStyle(color = SurfaceColors.Text, fontSize = 16.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** ポップアップに足した「ほかのアプリ」の行(PU3): ショートカットと同じ寸法で、アプリのアイコン + 名前。タップでそのアプリを起動する。 */
@Composable
private fun OtherAppRow(app: AppEntry, onClick: () -> Unit) {
    val noIndication = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .height(PopupPlacement.SHORTCUT_PITCH.dp)
            .clickable(interactionSource = noIndication, indication = null, onClick = onClick)
            .padding(start = 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(app.packageName, 38.dp)
        Spacer(Modifier.width(24.dp))
        BasicText(
            text = app.label,
            style = TextStyle(color = SurfaceColors.Text, fontSize = 16.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * ポップアップに置いたウィジェット(PU4)。`AppWidgetHostView` をカードの幅(左右 16 dp の余白で 320 dp)に置く。高さは提供元の
 * 最小の高さ(80〜280 dp の範囲)。提供元が無くなっていたら何も出さない(ID の掃除は起動時と `Edit <App> pop-up`。PU5)。
 */
@Composable
private fun WidgetItem(id: Int) {
    val context = LocalContext.current
    val widgetHost = AppContainer.widgetHost
    val info = remember(id) { widgetHost.info(id) } ?: return
    val density = LocalDensity.current.density
    val heightDp = (info.minHeight / density).coerceIn(WIDGET_MIN_HEIGHT, WIDGET_MAX_HEIGHT)
    val widthDp = PopupPlacement.WIDTH - 32f
    androidx.compose.ui.viewinterop.AndroidView(
        factory = {
            widgetHost.createView(id)?.also { it.updateAppWidgetSize(android.os.Bundle(), widthDp.toInt(), heightDp.toInt(), widthDp.toInt(), heightDp.toInt()) }
                ?: android.view.View(context)
        },
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .fillMaxWidth()
            .height(heightDp.dp)
            .clip(RoundedCornerShape(20.dp)),
    )
}

private const val WIDGET_MIN_HEIGHT = 80f
private const val WIDGET_MAX_HEIGHT = 280f

private val CARD_FILL = Color(0xFF0A122A)
private val DISMISS_FILL = Color(0xFF3D7BFF)

/** `Dismiss` の青い地の上の文字・× の色(面の色。壁紙の色調に従わない)。 */
private val DISMISS_INK = Color.White

/** ショートカットのアイコンの白い角丸の下地(PU2。面の色。壁紙の色調に従わない)。 */
private val SHORTCUT_ICON_BASE = Color.White
private val BUTTON_FILL = Color(0xFF16275A)
private val BUTTON_TEXT = Color(0xFF8DB3FF)
private val REPLY_BORDER = Color(0xFF6C9BFF)

/** NT6: カードに出す通知の件数の上限(待。暫定は 10 件)。取り込みの保持(package あたり最新 10 件)と同じ。 */
private const val CARD_CAP = 10
