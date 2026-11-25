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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.NotifFormat
import dev.shinano.launcher.ui.theme.LauncherColors

class MenuItem(val label: String, val onClick: () -> Unit)

/**
 * 行の左端の開閉ボタン(F8)。[visible] が false の間は幅だけ確保して何も描かない
 * (通知のない行とある行でアイコンの位置をそろえるため)。
 */
class RowToggle(val visible: Boolean, val expanded: Boolean, val onClick: () -> Unit)

/**
 * アイコン + ラベルの 1 行。高さ 56dp(タッチターゲット 48dp 以上)。
 * [menuItems] が空でなければ長押しでメニューを出す(5.2)。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppRow(
    app: AppEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    menuItems: List<MenuItem> = emptyList(),
    onLongPress: () -> Unit = {},
    highlighted: Boolean = false,
    toggle: RowToggle? = null,
    badge: Int = 0,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .background(if (highlighted) LauncherColors.Highlight else Color.Transparent)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = if (menuItems.isEmpty()) null else {
                        { onLongPress(); menuOpen = true }
                    },
                )
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (toggle != null) {
                Box(
                    Modifier
                        .width(48.dp)
                        .fillMaxHeight()
                        .then(if (toggle.visible) Modifier.clickable(onClick = toggle.onClick) else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    if (toggle.visible) {
                        BasicText(
                            text = if (toggle.expanded) "\u25BC" else "\u25B6",
                            style = TextStyle(color = LauncherColors.SubText, fontSize = 14.sp),
                        )
                    }
                }
            }
            AppIcon(app.packageName)
            Spacer(Modifier.width(16.dp))
            BasicText(
                text = app.label,
                style = TextStyle(color = LauncherColors.OnBackground, fontSize = 18.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (badge > 0) {
                Spacer(Modifier.width(8.dp))
                BasicText(
                    text = NotifFormat.badge(badge),
                    style = TextStyle(color = LauncherColors.SubText, fontSize = 14.sp),
                )
            }
        }
        if (menuOpen) {
            ContextMenu(items = menuItems, onDismiss = { menuOpen = false })
        }
    }
}

@Composable
private fun ContextMenu(items: List<MenuItem>, onDismiss: () -> Unit) {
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

@Composable
private fun AppIcon(packageName: String) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, packageName) {
        value = AppContainer.iconCache.get(packageName)
    }
    Box(Modifier.size(48.dp)) {
        bitmap?.let { Image(bitmap = it, contentDescription = null, modifier = Modifier.size(48.dp)) }
    }
}
