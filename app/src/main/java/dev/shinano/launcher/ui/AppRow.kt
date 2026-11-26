package dev.shinano.launcher.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.ui.theme.LauncherColors

class MenuItem(val label: String, val onClick: () -> Unit)

/**
 * ドロワー(v0.3。M7 で置き換える)のアイコン + ラベルの 1 行。高さ 56dp(タッチターゲット 48dp 以上)。
 * [menuItems] が空でなければ長押しでメニューを出す(5.2)。ホームの行は [FavoriteRow]。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppRow(
    app: AppEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    menuItems: List<MenuItem> = emptyList(),
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = if (menuItems.isEmpty()) null else {
                        { menuOpen = true }
                    },
                )
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(app.packageName, 48.dp)
            Spacer(Modifier.width(16.dp))
            BasicText(
                text = app.label,
                style = TextStyle(color = LauncherColors.OnBackground, fontSize = 18.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (menuOpen) {
            ContextMenu(items = menuItems, onDismiss = { menuOpen = false })
        }
    }
}

@Composable
internal fun ContextMenu(items: List<MenuItem>, onDismiss: () -> Unit) {
    Popup(
        alignment = Alignment.CenterEnd,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            Modifier
                .width(240.dp)
                .background(LauncherColors.Background)
                .border(1.dp, LauncherColors.Divider),
        ) {
            items.forEach { item ->
                BasicText(
                    text = item.label,
                    style = TextStyle(color = LauncherColors.OnBackground, fontSize = 16.sp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clickable { onDismiss(); item.onClick() }
                        .padding(horizontal = 16.dp)
                        .wrapContentHeight(Alignment.CenterVertically),
                )
            }
        }
    }
}

/** アイコン。キャッシュは 48dp 角のビットマップで、[size] に合わせて縮小して描く。 */
@Composable
internal fun AppIcon(packageName: String, size: Dp) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, packageName) {
        value = AppContainer.iconCache.get(packageName)
    }
    Box(Modifier.size(size)) {
        bitmap?.let { Image(bitmap = it, contentDescription = null, modifier = Modifier.size(size)) }
    }
}
