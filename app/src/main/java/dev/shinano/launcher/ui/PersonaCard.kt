package dev.shinano.launcher.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.data.PersonaCardState
import dev.shinano.launcher.ui.theme.LocalHomeTone

/** ホームのペルソナカード(SPEC-M18 M23): 画像、名前とダイジェスト待ちの件数、一言。押すと、選んだアプリ(Muse)を開く。 */
@Composable
fun PersonaCard(state: PersonaCardState, avatar: Bitmap?, onClick: () -> Unit) {
    val tone = LocalHomeTone.current
    val noIndication = remember { MutableInteractionSource() }
    val image = remember(avatar) { avatar?.asImageBitmap() }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = HomeMetrics.RowHeight)
            .pressHighlight()
            .clickable(interactionSource = noIndication, indication = null, onClick = onClick)
            .padding(start = HomeMetrics.RowIconStart, end = HomeMetrics.RowEnd, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(HomeMetrics.RowIconSize).clip(CircleShape).background(Color(0x66000000)), contentAlignment = Alignment.Center) {
            if (image != null) {
                Image(bitmap = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(HomeMetrics.RowIconSize))
            } else {
                BasicText(text = state.name.take(1), style = TextStyle(color = Color.White, fontSize = 20.sp))
            }
        }
        Spacer(Modifier.width(HomeMetrics.RowIconLabelGap))
        Column(Modifier.weight(1f)) {
            val waiting = if (state.waiting > 0) " · まとめ待ち ${state.waiting} 件" else ""
            BasicText(text = state.name + waiting, style = TextStyle(color = tone.text, fontSize = 16.sp, shadow = tone.shadow), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(text = state.line, style = TextStyle(color = tone.subText, fontSize = 14.sp, lineHeight = 20.sp, shadow = tone.shadow), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
