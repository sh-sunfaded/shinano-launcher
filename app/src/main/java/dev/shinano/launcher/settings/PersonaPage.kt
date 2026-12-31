package dev.shinano.launcher.settings

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.EditorConfig
import dev.shinano.launcher.domain.PersonaText
import dev.shinano.launcher.ui.SettingsAppIcon
import kotlinx.coroutines.launch

/** ペルソナの設定(SPEC-M18 M19・M23): 見本を見ながら、画像・名前・呼び方・一言を決める。原文の併記、ホームのカード。 */
@Composable
internal fun PersonaPage(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    val image by AppContainer.personaAvatar.image.collectAsStateWithLifecycle()
    val apps by AppContainer.appRepository.apps.collectAsStateWithLifecycle()
    val label = rememberAppLabels()
    // Muse の方針を承認して中身が変わったら、入力欄も新しい値にする。
    val persona = config.persona
    val name = key(persona.name) { rememberTextFieldState(persona.name) }
    val callsUser = key(persona.callsUser) { rememberTextFieldState(persona.callsUser) }
    val line = key(persona.line) { rememberTextFieldState(persona.line) }
    var pictureError by remember { mutableStateOf<String?>(null) }
    var pickingApp by remember { mutableStateOf(false) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { pictureError = if (AppContainer.personaAvatar.set(uri)) null else "この画像は読めませんでした" }
    }
    fun choosePicture() {
        try {
            pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: ActivityNotFoundException) {
            pictureError = "この端末には、画像を選ぶ画面がありません"
        }
    }

    val draft = persona.copy(name = name.text.trim().take(40).toString(), callsUser = callsUser.text.trim().take(40).toString(), line = line.text.trim().take(120).toString())
    val error = when {
        draft.name.isEmpty() -> "名前を入れてください"
        !PersonaText.keepsFacts("", "", draft.line) -> "一言に、数字やリンクは入れられません"
        else -> null
    }

    Box(Modifier.fillMaxSize()) {
        EditorScaffold("ペルソナ", onBack) {
            item(key = "picture") {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.clip(CircleShape).clickable(onClick = ::choosePicture)) { Avatar(image, draft.name, 72.dp) }
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            SmallButton(if (image == null) "画像を選ぶ" else "画像を変える", ::choosePicture)
                            if (image != null) SmallButton("画像を外す") { scope.launch { AppContainer.personaAvatar.clear() } }
                        }
                    }
                    Txt(pictureError ?: "画像は、この端末の中だけに保存します", color = if (pictureError == null) SUB else BAD, size = 13.sp)
                }
            }
            item(key = "name") { InputField("名前", name) }
            item(key = "calls") { InputField("あなたの呼び方", callsUser, hint = "例: プロデューサー") }
            item(key = "line") { InputField("通知に添える一言({app} はアプリ名)", line) }
            item(key = "preview") {
                Column {
                    Heading("見本")
                    // 専用の文(Muse のテンプレート)がない通知の形。
                    NotificationPreview(PersonaText.render("スタミナ", "120 回復しました", "ゲーム", draft, emptyList(), 0), draft, "ゲーム")
                    if (config.policy?.content?.templates?.isNotEmpty() == true) Hint("Muse の文がある通知では、この一言の代わりに Muse の文を使います。")
                }
            }
            if (error != null) item(key = "error") { Txt(error, color = BAD, size = 14.sp) }
            if (draft != persona && error == null) {
                item(key = "save") {
                    ActionButton("保存する") { saveEditor { it.copy(persona = it.persona.copy(name = draft.name, callsUser = draft.callsUser, line = draft.line)) } }
                }
            }
            item(key = "original") {
                ItemRow("原文も見せる", "通知を開いたとき、元の文を下に添えます", trailing = { Switch(persona.showOriginal) }) {
                    saveEditor { it.copy(persona = it.persona.copy(showOriginal = !it.persona.showOriginal)) }
                }
            }
            item(key = "home") { Heading("ホーム画面") }
            item(key = "card") {
                ItemRow("ペルソナのカードを出す", "時計の下に、ひとことと、まとめ待ちの件数を出します", trailing = { Switch(config.showCard) }) { saveEditor { it.copy(showCard = !it.showCard) } }
            }
            if (config.showCard) {
                item(key = "opens") { ItemRow("カードを押すと開くもの", config.assistantPackage?.let(label) ?: "通知の履歴", trailing = { Arrow() }) { pickingApp = true } }
            }
        }
        if (pickingApp) {
            fun choose(transform: (EditorConfig) -> EditorConfig) { pickingApp = false; saveEditor(transform) }
            EditorSheet("カードを押すと開くもの", onClose = { pickingApp = false }) {
                ItemRow("通知の履歴") { choose { it.copy(assistantPackage = null) } }
                apps.sortedBy { it.label.lowercase() }.forEach { app ->
                    ItemRow(app.label, leading = { SettingsAppIcon(app.packageName, 36.dp) }) { choose { it.copy(assistantPackage = app.packageName) } }
                }
            }
        }
    }
}
