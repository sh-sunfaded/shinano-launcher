package dev.shinano.launcher.minisaki.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.Captures
import dev.shinano.launcher.domain.MemoResult
import dev.shinano.launcher.minisaki.domain.MiniSakiEventType
import dev.shinano.launcher.minisaki.domain.ShareCaptureFormatter
import dev.shinano.launcher.ui.theme.LauncherTheme
import dev.shinano.launcher.ui.theme.SurfaceColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 共有ターゲット「咲季に送る」(ENG-14)。
 * 他アプリの共有メニュー(`ACTION_SEND`, `text/plain`)から受け取った文章・URL を
 * ワンタップでクイックキャプチャ(CaptureStore → Muse)へ保存して閉じる。
 */
class ShareCaptureActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val initial = if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            ShareCaptureFormatter.format(intent.getStringExtra(Intent.EXTRA_SUBJECT), intent.getStringExtra(Intent.EXTRA_TEXT))
        } else {
            intent?.getStringExtra(EXTRA_PREFILL).orEmpty()
        }
        val isCallMemo = intent?.getBooleanExtra(EXTRA_CALL_MEMO, false) == true

        setContent {
            LauncherTheme {
                ShareCaptureSheet(
                    initialText = initial,
                    title = if (isCallMemo) "通話メモを咲季に送る" else "咲季に送る",
                    onSave = { text ->
                        val capture = Captures.create(text, System.currentTimeMillis()) ?: return@ShareCaptureSheet MemoResult.TooLong
                        val res = AppContainer.saveMemo(capture)
                        if (res == MemoResult.Saved) {
                            AppContainer.miniSaki.recordInputEvent(if (isCallMemo) MiniSakiEventType.CALL_CAPTURE else MiniSakiEventType.SHARE_CAPTURE)
                        }
                        res
                    },
                    onDismiss = { finish() },
                )
            }
        }
    }

    companion object {
        const val EXTRA_PREFILL = "dev.shinano.launcher.share_prefill"
        const val EXTRA_CALL_MEMO = "dev.shinano.launcher.call_memo"
    }
}

@Composable
private fun ShareCaptureSheet(
    initialText: String,
    title: String,
    onSave: suspend (String) -> MemoResult,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val state = rememberTextFieldState(initialText = initialText)
    var status by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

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
            BasicText(title, style = TextStyle(color = SurfaceColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Medium))
            Spacer(Modifier.height(12.dp))
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 8),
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
                            BasicText("メモを入力…", style = TextStyle(color = SurfaceColors.SubText, fontSize = 15.sp))
                        }
                        inner()
                    }
                },
            )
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
                        .background(Color(0xFFE5536B))
                        .clickable(enabled = !saving && state.text.isNotBlank()) {
                            saving = true
                            scope.launch {
                                when (onSave(state.text.toString())) {
                                    MemoResult.Saved -> {
                                        status = "保存しました！"
                                        delay(400)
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
                    BasicText(if (saving) "保存中…" else "咲季に送る", style = TextStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium))
                }
            }
        }
    }
}
