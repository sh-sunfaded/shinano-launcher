package dev.shinano.launcher.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Dp
import dev.shinano.launcher.AppContainer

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
