package dev.shinano.launcher.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import dev.shinano.launcher.domain.CustomIconRules
import dev.shinano.launcher.domain.IconShape
import dev.shinano.launcher.ui.theme.LocalHomeTone
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Dp
import dev.shinano.launcher.AppContainer

/**
 * アイコン。キャッシュは 48dp 角のビットマップで、[size] に合わせて縮小して描く。
 * 設定 `アイコン形状`(ST3)に従う: `Default` はそのまま、`Circle` は円、`Rounded square` は角丸の四角に切り抜き、
 * `Dots` はアイコンの代わりに小さな点(自前のマスク。素材は使わない)。
 */
@Composable
internal fun AppIcon(packageName: String, size: Dp) {
    // 代わりのアイコンは、1 つごとに選んだ形を全体の設定より優先する(M17)。
    val customShapes by AppContainer.customIcons.shapes.collectAsState()
    val shape = CustomIconRules.effectiveShape(LocalIconShape.current, customShapes[packageName])
    val tone = LocalHomeTone.current
    // 代わりのアイコン(M17)を設定・解除すると版が変わり、読み直す(読み終わるまでは前の画像を出したまま)。
    val customStamps by AppContainer.customIcons.stamps.collectAsState()
    val customStamp = customStamps[packageName]
    val bitmap by produceState<ImageBitmap?>(initialValue = null, packageName, customStamp) {
        value = AppContainer.iconCache.get(packageName, customStamp)
    }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (shape == IconShape.DOTS) {
            // TN8: 点の色は、主な文字と同じ色(Light は従来の白。背景を持つ面の中は、`OnDarkSurface` で白に固定される)。
            Box(Modifier.size(size * 0.22f).clip(CircleShape).background(tone.text.copy(alpha = 0.92f)))
        } else {
            val clip = when (shape) {
                IconShape.CIRCLE -> CircleShape
                IconShape.ROUNDED_SQUARE -> RoundedCornerShape(size * 0.28f)
                else -> RectangleShape
            }
            bitmap?.let { Image(bitmap = it, contentDescription = null, modifier = Modifier.size(size).clip(clip)) }
        }
    }
}
