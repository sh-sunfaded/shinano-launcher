package dev.shinano.launcher.minisaki.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.CaptureIntentHint
import dev.shinano.launcher.domain.Captures
import dev.shinano.launcher.domain.MemoResult
import dev.shinano.launcher.minisaki.domain.MiniSakiEventType
import dev.shinano.launcher.minisaki.domain.ShareCaptureFormatter
import dev.shinano.launcher.ui.theme.LauncherTheme
import dev.shinano.launcher.ui.theme.SurfaceColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID

/**
 * 咲季に投げる箱 共有シート入口(ENG-14 / ENG-25 / ENG-27)。
 * - 他アプリの共有メニュー(`ACTION_SEND`, text/plain や画像 MIME)からテキスト・URL・明示共有画像を受ける(新規権限なし)。
 * - 任意の意図チップ(やって/覚えて/返信考えて/あとで)を添えられる(押さなくてもよい)。
 * - 画像は EXIF(GPS 等 D3 情報)を除去した縮小 JPEG として端末保存し、受領確認後に端末控えを削除する。
 */
class ShareCaptureActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val isImageShare = intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true
        val sharedImageUri: Uri? = if (isImageShare) extractStreamUri(intent) else null
        val previewBitmap: Bitmap? = sharedImageUri?.let { decodeScaledBitmap(it, MAX_IMAGE_EDGE) }
        val encodedJpeg: ByteArray? = previewBitmap?.let { encodeExifStrippedJpeg(it) }

        val initial = if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            val rawText = intent.getStringExtra(Intent.EXTRA_TEXT)
                ?: intent.getStringExtra(Intent.EXTRA_HTML_TEXT)?.replace(Regex("<[^>]+>"), " ")?.replace(Regex("\\s+"), " ")
            ShareCaptureFormatter.format(intent.getStringExtra(Intent.EXTRA_SUBJECT), rawText)
        } else if (isImageShare) {
            intent?.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        } else {
            intent?.getStringExtra(EXTRA_PREFILL).orEmpty()
        }
        val isCallMemo = intent?.getBooleanExtra(EXTRA_CALL_MEMO, false) == true

        setContent {
            LauncherTheme {
                ShareCaptureSheet(
                    initialText = initial,
                    title = when {
                        isCallMemo -> "通話メモを咲季に投げる"
                        isImageShare -> "画像を咲季に投げる"
                        else -> "咲季に投げる"
                    },
                    imagePreview = previewBitmap,
                    imageError = if (isImageShare && encodedJpeg == null) "画像を読み込めませんでした" else null,
                    onSave = { text, hint ->
                        val now = System.currentTimeMillis()
                        val capture = if (isImageShare && encodedJpeg != null) {
                            val id = UUID.randomUUID().toString()
                            val (path, sha) = withContext(Dispatchers.IO) { AppContainer.memos.writeImageFile(id, encodedJpeg) }
                            Captures.createImage(
                                note = text,
                                now = now,
                                imageMime = "image/jpeg",
                                imageSha256 = sha,
                                localImagePath = path,
                                intentHint = hint,
                                id = id,
                            ) ?: return@ShareCaptureSheet MemoResult.TooLong
                        } else {
                            val kind = Captures.detectKind(text)
                            Captures.create(
                                text = text,
                                now = now,
                                kind = kind,
                                intentHint = hint,
                                fromShare = true,
                            ) ?: return@ShareCaptureSheet MemoResult.TooLong
                        }
                        val res = AppContainer.saveMemo(capture)
                        if (res == MemoResult.Saved) {
                            AppContainer.miniSaki.recordInputEvent(if (isCallMemo) MiniSakiEventType.CALL_CAPTURE else MiniSakiEventType.SHARE_CAPTURE)
                            AppContainer.shareShortcutPublisher.reportUsed()
                        }
                        res
                    },
                    onDismiss = { finish() },
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun extractStreamUri(intent: Intent): Uri? {
        val stream = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
        }
        return stream ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
    }

    /** EXIF を読まずにピクセルだけ縮小デコードすることで、GPS 座標などの EXIF メタデータを除去する。 */
    private fun decodeScaledBitmap(uri: Uri, maxEdge: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxEdge || bounds.outHeight / (sample * 2) >= maxEdge) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val longest = maxOf(decoded.width, decoded.height)
        if (longest <= maxEdge) return decoded
        val ratio = maxEdge.toFloat() / longest.toFloat()
        val w = (decoded.width * ratio).toInt().coerceAtLeast(1)
        val h = (decoded.height * ratio).toInt().coerceAtLeast(1)
        Bitmap.createScaledBitmap(decoded, w, h, true).also {
            if (it !== decoded) decoded.recycle()
        }
    }.getOrNull()

    /** EXIF 無し JPEG へ再圧縮し、上限 [Captures.MAX_IMAGE_BYTES] 以内に収める。 */
    private fun encodeExifStrippedJpeg(bitmap: Bitmap): ByteArray? {
        for (quality in listOf(80, 65, 50, 35)) {
            val out = ByteArrayOutputStream()
            if (bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
                val bytes = out.toByteArray()
                if (bytes.size <= Captures.MAX_IMAGE_BYTES) return bytes
            }
        }
        return null
    }

    companion object {
        const val EXTRA_PREFILL = "dev.shinano.launcher.share_prefill"
        const val EXTRA_CALL_MEMO = "dev.shinano.launcher.call_memo"
        private const val MAX_IMAGE_EDGE = 1280
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShareCaptureSheet(
    initialText: String,
    title: String,
    imagePreview: Bitmap?,
    imageError: String?,
    onSave: suspend (String, CaptureIntentHint?) -> MemoResult,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val state = rememberTextFieldState(initialText = initialText)
    var selectedHint by remember { mutableStateOf<CaptureIntentHint?>(null) }
    var status by remember { mutableStateOf(imageError) }
    var saving by remember { mutableStateOf(false) }

    val detectedKind = remember(state.text.toString(), imagePreview) {
        when {
            imagePreview != null -> "画像 (明示共有)"
            Captures.detectKind(state.text.toString()) == Captures.KIND_URL -> "URL"
            else -> "テキスト"
        }
    }
    val canSubmit = !saving && imageError == null && (imagePreview != null || state.text.isNotBlank())

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
            .imePadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(Color(0xFF1A1E2E))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .padding(20.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                BasicText(title, style = TextStyle(color = SurfaceColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Medium))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF2B324A))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    BasicText(detectedKind, style = TextStyle(color = Color(0xFFA9B6FF), fontSize = 11.sp))
                }
            }

            if (imagePreview != null) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        bitmap = remember(imagePreview) { imagePreview.asImageBitmap() },
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF262C42)),
                    )
                    BasicText(
                        "EXIF を除去して送信します。仕分け後は即削除（未処理は最大 3 日）。決済明細・パスワード等の機密画像は送らないでください。",
                        style = TextStyle(color = SurfaceColors.SubText, fontSize = 11.sp, lineHeight = 16.sp),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = if (imagePreview != null) 2 else 3, maxHeightInLines = 7),
                textStyle = TextStyle(color = SurfaceColors.Text, fontSize = 15.sp, lineHeight = 22.sp),
                cursorBrush = SolidColor(SurfaceColors.Text),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF262C42))
                    .padding(14.dp),
                decorator = { inner ->
                    Box {
                        if (state.text.isEmpty()) {
                            BasicText(
                                if (imagePreview != null) "一言メモを追加（任意）…" else "メモや URL を入力…",
                                style = TextStyle(color = SurfaceColors.SubText, fontSize = 15.sp),
                            )
                        }
                        inner()
                    }
                },
            )

            // M27a: 任意の意図チップ(押さなくてもよい)
            Spacer(Modifier.height(12.dp))
            BasicText("意図（任意・押さなくてもOK）", style = TextStyle(color = SurfaceColors.SubText, fontSize = 11.sp))
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CaptureIntentHint.entries.forEach { hint ->
                    val selected = selectedHint == hint
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) Color(0xFFE5536B) else Color(0xFF2B324A))
                            .clickable { selectedHint = if (selected) null else hint }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        BasicText(hint.label, style = TextStyle(color = Color.White, fontSize = 13.sp))
                    }
                }
            }

            status?.let {
                Spacer(Modifier.height(8.dp))
                BasicText(it, style = TextStyle(color = Color(0xFFFFB74D), fontSize = 13.sp))
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF2E354E))
                        .clickable { onDismiss() }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    BasicText("キャンセル", style = TextStyle(color = SurfaceColors.Text, fontSize = 14.sp))
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (canSubmit) Color(0xFFE5536B) else Color(0xFF553A44))
                        .clickable(enabled = canSubmit) {
                            saving = true
                            scope.launch {
                                when (onSave(state.text.toString(), selectedHint)) {
                                    MemoResult.Saved -> {
                                        status = "端末に保存しました（送信はバックグラウンドで続けます）"
                                        delay(350)
                                        onDismiss()
                                    }
                                    MemoResult.TooLong -> { status = "2,000 文字以内にしてください"; saving = false }
                                    MemoResult.Full -> { status = "未送信のメモが上限です"; saving = false }
                                    MemoResult.Failed -> { status = "保存できませんでした"; saving = false }
                                }
                            }
                        }
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    BasicText(if (saving) "保存中…" else "咲季に投げる", style = TextStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium))
                }
            }
        }
    }
}
