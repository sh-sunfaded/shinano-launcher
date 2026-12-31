package dev.shinano.launcher.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.EditorRule
import dev.shinano.launcher.domain.Lane

/** 通知の編集長の各ページで共通の部品。 */

@Composable
internal fun Note(text: String) {
    BasicText(text = text, style = TextStyle(color = SUB, fontSize = 15.sp, lineHeight = 21.sp), modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp))
}

/** 下から出る面。[content] が長いときは中でスクロールする。 */
@Composable
internal fun EditorSheet(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).pointerInput(Unit) { detectTapGestures { onClose() } })
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .background(BG)
                .pointerInput(Unit) { detectTapGestures { } }
                .verticalScroll(rememberScrollState())
                .padding(start = 32.dp, end = 32.dp, top = 28.dp, bottom = navInset + 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            BasicText(text = title, style = TextStyle(color = TEXT, fontSize = 24.sp, fontWeight = FontWeight.Medium), modifier = Modifier.padding(bottom = 12.dp))
            content()
        }
    }
}

/** 見出しつきの入力欄。[secure] は、入力した文字を伏せる。 */
@Composable
internal fun InputField(label: String, state: TextFieldState, secure: Boolean = false) {
    val style = TextStyle(color = TEXT, fontSize = 17.sp)
    val box = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CARD).padding(horizontal = 16.dp, vertical = 14.dp)
    Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
        BasicText(text = label, style = TextStyle(color = SUB, fontSize = 14.sp), modifier = Modifier.padding(bottom = 6.dp))
        if (secure) {
            BasicSecureTextField(state = state, modifier = box, textStyle = style, cursorBrush = SolidColor(ACCENT))
        } else {
            BasicTextField(state = state, modifier = box, textStyle = style, lineLimits = TextFieldLineLimits.SingleLine, cursorBrush = SolidColor(ACCENT))
        }
    }
}

/** package → アプリ名(一覧に無ければ package のまま)。 */
@Composable
internal fun rememberAppLabels(): (String) -> String {
    val apps by AppContainer.appRepository.apps.collectAsStateWithLifecycle()
    val labels = remember(apps) { apps.associate { it.packageName to it.label } }
    return { labels[it] ?: it }
}

internal val Lane.choice: Pair<String, String>
    get() = when (this) {
        Lane.PASS -> "Always pass" to "Leave these notifications alone"
        Lane.REPLACE -> "Always rewrite" to "Your persona tells you instead"
        Lane.DIGEST -> "Digest" to "Bundle them for later. Needs the Rewrite and bundle mode"
        Lane.DROP_LOG -> "Silence" to "Remove them, keep them in History. Needs the Rewrite and bundle mode"
    }

internal fun EditorRule.scopeText(): String = listOfNotNull(
    channel?.let { "Channel: $it" },
    sender?.let { "Sender: $it" },
    signature?.let { "Pattern: ${it.replace('\n', ' ')}" },
).ifEmpty { listOf("Whole app") }.joinToString(" · ")
