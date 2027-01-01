package dev.shinano.launcher.minisaki.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.minisaki.domain.PendingScreenshot
import dev.shinano.launcher.ui.theme.SurfaceColors

/**
 * スクショ仕分けバブル(ENG-14)。
 * 画面を強制遮断せず、ホーム上でワンタップ仕分け(メモ保存 / あとで見る / スルー)を提案する。
 */
@Composable
fun ScreenshotBubble(
    screenshot: PendingScreenshot,
    onSaveMemo: () -> Unit,
    onReviewLater: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xEE1E2336))
            .padding(14.dp),
    ) {
        BasicText(
            text = "スクショを仕分ける？",
            style = TextStyle(color = SurfaceColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium),
        )
        BasicText(
            text = screenshot.displayName,
            style = TextStyle(color = SurfaceColors.SubText, fontSize = 12.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BubbleAction("メモ保存", Color(0xFFE5536B), onSaveMemo)
            BubbleAction("あとで見る", Color(0xFF394466), onReviewLater)
            BubbleAction("スルー", Color(0xFF282F47), onDismiss)
        }
    }
}

@Composable
private fun BubbleAction(label: String, bg: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        BasicText(label, style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium))
    }
}
