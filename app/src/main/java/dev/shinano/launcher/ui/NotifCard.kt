package dev.shinano.launcher.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.domain.NotifFormat
import dev.shinano.launcher.domain.NotifSnapshot
import dev.shinano.launcher.ui.theme.LauncherColors
import java.time.ZoneId

/** お気に入り行の直下に展開する通知 1 件。本文は最大 3 行で省略記号、全文表示はしない(F8)。 */
@Composable
fun NotifCard(notif: NotifSnapshot, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val time = remember(notif.postedAt) {
        NotifFormat.postedAt(notif.postedAt, System.currentTimeMillis(), ZoneId.systemDefault())
    }
    val header = listOfNotNull(time, notif.title?.takeIf { it.isNotBlank() }).joinToString("  ")
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            // 行のラベルの位置にそろえる(開閉ボタン 48dp + アイコン 48dp + 余白)。
            .padding(start = CARD_START, end = 16.dp, top = 6.dp, bottom = 6.dp),
    ) {
        BasicText(
            text = header,
            style = TextStyle(color = LauncherColors.SubText, fontSize = 13.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!notif.text.isNullOrBlank()) {
            BasicText(
                text = notif.text,
                style = TextStyle(color = LauncherColors.OnBackground, fontSize = 15.sp),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val CARD_START = 128.dp
