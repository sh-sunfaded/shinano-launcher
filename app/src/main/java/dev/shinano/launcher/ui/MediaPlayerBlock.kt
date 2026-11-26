package dev.shinano.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.data.MediaState
import dev.shinano.launcher.ui.theme.LocalHomeTone

/**
 * ホームのメディアプレイヤー(SPEC-v0.2 MD1、根拠 A-01・F-04)。時計ブロックの直下に出る、**幅 334 × 高さ 106.4 dp**。
 *
 * - アルバム画像 88 × 88 dp(列の左から 6 dp、上から 9.2 dp)。なければ自前の暗い地。
 * - 曲名(画面の x=150 dp から。行 22.8 dp)、アーティスト(行 19.6 dp)。
 * - ボタン 48 × 48 dp が 3 つ(前へ・再生/一時停止・次へ)。画面の x=150 / 226 / 302 dp(中心間 76 dp)。
 *   観察(A-01)は画面の座標。SPEC-v0.2 MD1 の「x=110 dp から」は、列の左端(40 dp)からの座標と読んで、そろえた。
 */
@Composable
fun MediaPlayerBlock(media: MediaState, onPrevious: () -> Unit, onPlayPause: () -> Unit, onNext: () -> Unit, modifier: Modifier = Modifier) {
    val tone = LocalHomeTone.current
    val art = remember(media.art) { media.art?.asImageBitmap() }
    Box(modifier.fillMaxWidth().height(PLAYER_HEIGHT)) {
        Box(
            Modifier
                .offset(x = 6.dp, y = 9.2.dp)
                .size(88.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0x66000000)),
        ) {
            if (art != null) Image(bitmap = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(88.dp))
        }
        // `offset` ではなく `padding` で左を空ける(曲名が長いとき、列の右端(右 6 dp)で省略記号になるように、幅を縮める)。
        Column(Modifier.padding(start = TEXT_START, end = 6.dp, top = 8.dp)) {
            BasicText(
                text = media.title.orEmpty(),
                style = TextStyle(color = tone.text, fontSize = 16.sp, lineHeight = 22.8.sp, lineHeightStyle = TRIM_NONE, shadow = tone.shadow),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text = media.artist.orEmpty(),
                style = TextStyle(color = tone.subText, fontSize = 14.sp, lineHeight = 19.6.sp, lineHeightStyle = TRIM_NONE, shadow = tone.shadow),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(Modifier.offset(y = 6.dp)) {
                MediaButton(Glyph.Previous, onPrevious, tone.text)
                MediaButton(if (media.playing) Glyph.Pause else Glyph.Play, onPlayPause, tone.text, Modifier.padding(start = 28.dp))
                MediaButton(Glyph.Next, onNext, tone.text, Modifier.padding(start = 28.dp))
            }
        }
    }
}

private enum class Glyph { Previous, Play, Pause, Next }

/** 48 × 48 dp のボタン(中の図は 22 dp。自前の線画)。 */
@Composable
private fun MediaButton(glyph: Glyph, onClick: () -> Unit, color: Color, modifier: Modifier = Modifier) {
    val noIndication = remember { MutableInteractionSource() }
    Box(
        modifier.size(48.dp).clickable(interactionSource = noIndication, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(22.dp)) {
            val w = size.width
            val c = color
            when (glyph) {
                Glyph.Play -> drawPath(Path().apply { moveTo(w * 0.2f, w * 0.08f); lineTo(w * 0.92f, w * 0.5f); lineTo(w * 0.2f, w * 0.92f); close() }, c)
                Glyph.Pause -> {
                    drawRect(c, Offset(w * 0.18f, w * 0.1f), androidx.compose.ui.geometry.Size(w * 0.24f, w * 0.8f))
                    drawRect(c, Offset(w * 0.58f, w * 0.1f), androidx.compose.ui.geometry.Size(w * 0.24f, w * 0.8f))
                }
                Glyph.Next -> {
                    drawPath(Path().apply { moveTo(w * 0.08f, w * 0.1f); lineTo(w * 0.66f, w * 0.5f); lineTo(w * 0.08f, w * 0.9f); close() }, c)
                    drawRect(c, Offset(w * 0.74f, w * 0.1f), androidx.compose.ui.geometry.Size(w * 0.16f, w * 0.8f))
                }
                Glyph.Previous -> {
                    drawPath(Path().apply { moveTo(w * 0.92f, w * 0.1f); lineTo(w * 0.34f, w * 0.5f); lineTo(w * 0.92f, w * 0.9f); close() }, c)
                    drawRect(c, Offset(w * 0.10f, w * 0.1f), androidx.compose.ui.geometry.Size(w * 0.16f, w * 0.8f))
                }
            }
        }
    }
}

/** MD1: プレイヤーの高さ。曲名の左端は、列の左から 110 dp(画面の x=150 dp)。 */
private val PLAYER_HEIGHT = 106.4.dp
private val TEXT_START = 110.dp
private val TRIM_NONE = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
