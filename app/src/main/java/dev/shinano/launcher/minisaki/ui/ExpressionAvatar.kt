package dev.shinano.launcher.minisaki.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import dev.shinano.launcher.minisaki.domain.Expression

/**
 * 表情差分アバター(ENG-13 / ENG-17)。
 * 同期された透過 PNG(`expressions/{key}.png`)を最優先で表示し、未同期時はユーザー選択画像または
 * 8 表情を描き分けるベクターバッジへフォールバックする。
 */
@Composable
fun ExpressionAvatar(
    expression: Expression,
    expressionBitmap: Bitmap?,
    fallbackAvatar: Bitmap?,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val activeBitmap = expressionBitmap ?: fallbackAvatar
    val image = remember(activeBitmap) { activeBitmap?.asImageBitmap() }
    val accent = expressionAccent(expression)

    Box(
        modifier = modifier.size(size).clip(CircleShape).background(accent.copy(alpha = 0.28f)),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = expression.label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size),
            )
            // 表情 PNG 未導入で汎用アバターを使っているときは、右下に小さな表情色ドットを添える。
            if (expressionBitmap == null) {
                Canvas(Modifier.size(size)) {
                    drawCircle(color = accent, radius = this.size.minDimension * 0.14f, center = Offset(this.size.width * 0.82f, this.size.height * 0.82f))
                }
            }
        } else {
            Canvas(Modifier.size(size)) {
                val w = this.size.width
                val h = this.size.height
                drawCircle(color = Color(0xFF1F2436))
                drawCircle(color = accent, radius = w * 0.46f, style = Stroke(width = w * 0.06f))
                val ink = Color.White
                val stroke = Stroke(width = w * 0.065f, cap = StrokeCap.Round)
                val eyeY = h * 0.42f
                val leftX = w * 0.35f
                val rightX = w * 0.65f
                val eyeR = w * 0.055f

                when (expression) {
                    Expression.NORMAL -> {
                        drawCircle(ink, eyeR, Offset(leftX, eyeY))
                        drawCircle(ink, eyeR, Offset(rightX, eyeY))
                        drawArc(ink, 20f, 140f, false, Offset(w * 0.34f, h * 0.52f), Size(w * 0.32f, h * 0.20f), style = stroke)
                    }
                    Expression.VICTORY -> {
                        drawArc(ink, 200f, 140f, false, Offset(leftX - eyeR * 1.4f, eyeY - eyeR), Size(eyeR * 2.8f, eyeR * 2f), style = stroke)
                        drawArc(ink, 200f, 140f, false, Offset(rightX - eyeR * 1.4f, eyeY - eyeR), Size(eyeR * 2.8f, eyeR * 2f), style = stroke)
                        drawArc(ink, 10f, 160f, false, Offset(w * 0.32f, h * 0.50f), Size(w * 0.36f, h * 0.24f), style = stroke)
                    }
                    Expression.COMPETITIVE -> {
                        drawLine(ink, Offset(leftX - eyeR * 1.4f, eyeY - eyeR * 1.2f), Offset(leftX + eyeR * 1.2f, eyeY - eyeR * 0.4f), stroke.width, StrokeCap.Round)
                        drawLine(ink, Offset(rightX + eyeR * 1.4f, eyeY - eyeR * 1.2f), Offset(rightX - eyeR * 1.2f, eyeY - eyeR * 0.4f), stroke.width, StrokeCap.Round)
                        drawCircle(ink, eyeR, Offset(leftX, eyeY + eyeR * 0.3f))
                        drawCircle(ink, eyeR, Offset(rightX, eyeY + eyeR * 0.3f))
                        drawArc(ink, 15f, 150f, false, Offset(w * 0.34f, h * 0.54f), Size(w * 0.32f, h * 0.18f), style = stroke)
                    }
                    Expression.SLEEPY -> {
                        drawLine(ink, Offset(leftX - eyeR * 1.3f, eyeY), Offset(leftX + eyeR * 1.3f, eyeY), stroke.width, StrokeCap.Round)
                        drawLine(ink, Offset(rightX - eyeR * 1.3f, eyeY), Offset(rightX + eyeR * 1.3f, eyeY), stroke.width, StrokeCap.Round)
                        drawCircle(ink, w * 0.055f, Offset(w * 0.5f, h * 0.64f), style = stroke)
                    }
                    Expression.SHY -> {
                        drawCircle(Color(0xFFFF8BA7), w * 0.08f, Offset(w * 0.26f, h * 0.56f))
                        drawCircle(Color(0xFFFF8BA7), w * 0.08f, Offset(w * 0.74f, h * 0.56f))
                        drawCircle(ink, eyeR, Offset(leftX, eyeY))
                        drawCircle(ink, eyeR, Offset(rightX, eyeY))
                        val p = Path().apply {
                            moveTo(w * 0.40f, h * 0.63f)
                            quadraticTo(w * 0.45f, h * 0.68f, w * 0.50f, h * 0.63f)
                            quadraticTo(w * 0.55f, h * 0.68f, w * 0.60f, h * 0.63f)
                        }
                        drawPath(p, ink, style = stroke)
                    }
                    Expression.SMUG -> {
                        drawLine(ink, Offset(leftX - eyeR * 1.2f, eyeY - eyeR * 0.5f), Offset(leftX + eyeR * 1.2f, eyeY), stroke.width, StrokeCap.Round)
                        drawLine(ink, Offset(rightX + eyeR * 1.2f, eyeY - eyeR * 0.5f), Offset(rightX - eyeR * 1.2f, eyeY), stroke.width, StrokeCap.Round)
                        drawArc(ink, 0f, 120f, false, Offset(w * 0.36f, h * 0.52f), Size(w * 0.30f, h * 0.18f), style = stroke)
                    }
                    Expression.FRUSTRATED -> {
                        drawLine(ink, Offset(leftX - eyeR, eyeY - eyeR), Offset(leftX + eyeR, eyeY + eyeR), stroke.width, StrokeCap.Round)
                        drawLine(ink, Offset(leftX + eyeR, eyeY - eyeR), Offset(leftX - eyeR, eyeY + eyeR), stroke.width, StrokeCap.Round)
                        drawLine(ink, Offset(rightX - eyeR, eyeY - eyeR), Offset(rightX + eyeR, eyeY + eyeR), stroke.width, StrokeCap.Round)
                        drawLine(ink, Offset(rightX + eyeR, eyeY - eyeR), Offset(rightX - eyeR, eyeY + eyeR), stroke.width, StrokeCap.Round)
                        drawLine(ink, Offset(w * 0.36f, h * 0.64f), Offset(w * 0.64f, h * 0.64f), stroke.width, StrokeCap.Round)
                    }
                    Expression.SCOLD -> {
                        drawLine(ink, Offset(leftX - eyeR * 1.4f, eyeY - eyeR * 1.3f), Offset(leftX + eyeR * 1.2f, eyeY - eyeR * 0.3f), stroke.width, StrokeCap.Round)
                        drawLine(ink, Offset(rightX + eyeR * 1.4f, eyeY - eyeR * 1.3f), Offset(rightX - eyeR * 1.2f, eyeY - eyeR * 0.3f), stroke.width, StrokeCap.Round)
                        drawCircle(ink, eyeR, Offset(leftX, eyeY + eyeR * 0.2f))
                        drawCircle(ink, eyeR, Offset(rightX, eyeY + eyeR * 0.2f))
                        drawArc(ink, 200f, 140f, false, Offset(w * 0.36f, h * 0.60f), Size(w * 0.28f, h * 0.16f), style = stroke)
                    }
                }
            }
        }
    }
}

private fun expressionAccent(expression: Expression): Color = when (expression) {
    Expression.NORMAL -> Color(0xFFE5536B)
    Expression.VICTORY -> Color(0xFFFFB74D)
    Expression.COMPETITIVE -> Color(0xFFFF5252)
    Expression.SLEEPY -> Color(0xFF7986CB)
    Expression.SHY -> Color(0xFFF48FB1)
    Expression.SMUG -> Color(0xFFFF8A65)
    Expression.FRUSTRATED -> Color(0xFFBA68C8)
    Expression.SCOLD -> Color(0xFFEF5350)
}
