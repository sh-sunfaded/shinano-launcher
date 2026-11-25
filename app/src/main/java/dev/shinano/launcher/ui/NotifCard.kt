package dev.shinano.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.R
import dev.shinano.launcher.domain.NotifFormat
import dev.shinano.launcher.domain.NotifSnapshot
import dev.shinano.launcher.domain.ReplyStatus
import dev.shinano.launcher.ui.theme.LauncherColors
import kotlinx.coroutines.flow.drop
import java.time.ZoneId

/**
 * お気に入り行の直下に展開する通知 1 件。本文は最大 3 行で省略記号、全文表示はしない(F8)。
 * 返信できる通知(replyTarget あり)には、直下に入力欄と送信ボタンを出す(F9)。
 *
 * @param status 返信の送信状態([ReplyStatus.effective] を通したもの)
 * @param draft 返信の入力欄の状態。返信できない通知では null
 */
@Composable
fun NotifCard(
    notif: NotifSnapshot,
    status: ReplyStatus?,
    draft: TextFieldState?,
    onClick: () -> Unit,
    onSend: () -> Unit,
    onEdited: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val time = remember(notif.postedAt) {
        NotifFormat.postedAt(notif.postedAt, System.currentTimeMillis(), ZoneId.systemDefault())
    }
    val header = listOfNotNull(time, notif.title?.takeIf { it.isNotBlank() }).joinToString("  ")
    val sent = status is ReplyStatus.Sent
    val bodyColor = if (sent) LauncherColors.Faint else LauncherColors.OnBackground
    val subColor = if (sent) LauncherColors.Faint else LauncherColors.SubText

    Column(
        modifier
            .fillMaxWidth()
            // 行のラベルの位置にそろえる(開閉ボタン 48dp + アイコン 48dp + 余白)。
            .padding(start = CARD_START, end = 16.dp),
    ) {
        // 本文のタップは contentIntent(返信欄は別)。
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(onClick = onClick)
                .padding(vertical = 6.dp),
        ) {
            BasicText(
                text = header,
                style = TextStyle(color = subColor, fontSize = 13.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!notif.text.isNullOrBlank()) {
                BasicText(
                    text = notif.text,
                    style = TextStyle(color = bodyColor, fontSize = 15.sp),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (draft != null) {
            if (sent) {
                // 送信後は入力欄を閉じ、薄い表示にする(6.3 の 4)。
                BasicText(
                    text = stringResource(R.string.reply_sent),
                    style = TextStyle(color = LauncherColors.Faint, fontSize = 13.sp),
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            } else {
                ReplyField(draft, failed = status is ReplyStatus.Failed, onSend = onSend, onEdited = onEdited)
            }
        }
    }
}

@Composable
private fun ReplyField(draft: TextFieldState, failed: Boolean, onSend: () -> Unit, onEdited: () -> Unit) {
    val latestOnEdited by rememberUpdatedState(onEdited)
    // 失敗表示のあとに入力が編集されたら、表示を消す。
    LaunchedEffect(draft) {
        snapshotFlow { draft.text.toString() }.drop(1).collect { latestOnEdited() }
    }
    val canSend = draft.text.isNotBlank()

    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            state = draft,
            lineLimits = TextFieldLineLimits.SingleLine,
            textStyle = TextStyle(color = LauncherColors.OnBackground, fontSize = 15.sp),
            cursorBrush = SolidColor(LauncherColors.OnBackground),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            onKeyboardAction = { if (canSend) onSend() },
            modifier = Modifier.weight(1f),
            decorator = { inner ->
                Box(Modifier.fillMaxWidth().heightIn(min = 40.dp), contentAlignment = Alignment.CenterStart) {
                    if (draft.text.isEmpty()) {
                        BasicText(
                            text = stringResource(R.string.reply_hint),
                            style = TextStyle(color = LauncherColors.SubText, fontSize = 15.sp),
                        )
                    }
                    inner()
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(LauncherColors.Divider),
                    )
                }
            },
        )
        Spacer(Modifier.width(8.dp))
        BasicText(
            text = stringResource(R.string.reply_send),
            style = TextStyle(
                color = if (canSend) LauncherColors.OnBackground else LauncherColors.Faint,
                fontSize = 15.sp,
            ),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .then(if (canSend) Modifier.clickable(onClick = onSend) else Modifier)
                .padding(horizontal = 8.dp)
                .wrapContentHeight(Alignment.CenterVertically),
        )
    }
    if (failed) {
        // 送れなかったときは入力文字を残したまま理由を出す(6.3 の 5)。
        BasicText(
            text = stringResource(R.string.reply_failed),
            style = TextStyle(color = LauncherColors.OnBackground, fontSize = 13.sp),
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }
}

private val CARD_START = 128.dp
