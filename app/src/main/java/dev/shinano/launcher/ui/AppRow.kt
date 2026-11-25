package dev.shinano.launcher.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.ui.theme.LauncherColors

/** アイコン + ラベルの 1 行。高さ 56dp(タッチターゲット 48dp 以上)。 */
@Composable
fun AppRow(app: AppEntry, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(app.packageName)
        Spacer(Modifier.width(16.dp))
        BasicText(
            text = app.label,
            style = TextStyle(color = LauncherColors.OnBackground, fontSize = 18.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AppIcon(packageName: String) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, packageName) {
        value = AppContainer.iconCache.get(packageName)
    }
    Box(Modifier.size(48.dp)) {
        bitmap?.let { Image(bitmap = it, contentDescription = null, modifier = Modifier.size(48.dp)) }
    }
}
