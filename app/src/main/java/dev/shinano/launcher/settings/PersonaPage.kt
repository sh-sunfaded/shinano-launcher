package dev.shinano.launcher.settings

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.EditorConfig
import dev.shinano.launcher.domain.PersonaText
import kotlinx.coroutines.launch

/** ペルソナの設定(SPEC-M18 M19・M23): 画像・名前・呼び方・一言、原文の併記、ホームのカード。 */
@Composable
internal fun PersonaPage() {
    val scope = rememberCoroutineScope()
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    val image by AppContainer.personaAvatar.image.collectAsStateWithLifecycle()
    val apps by AppContainer.appRepository.apps.collectAsStateWithLifecycle()
    val label = rememberAppLabels()
    // Muse の方針を承認して中身が変わったら、入力欄も新しい値にする。
    val persona = config.persona
    val name = androidx.compose.runtime.key(persona.name) { rememberTextFieldState(persona.name) }
    val callsUser = androidx.compose.runtime.key(persona.callsUser) { rememberTextFieldState(persona.callsUser) }
    val line = androidx.compose.runtime.key(persona.line) { rememberTextFieldState(persona.line) }
    var message by remember { mutableStateOf<String?>(null) }
    var pickingApp by remember { mutableStateOf(false) }
    fun update(transform: (EditorConfig) -> EditorConfig) = AppContainer.launchInApp { AppContainer.editorConfig.update(transform) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { message = if (AppContainer.personaAvatar.set(uri)) null else "Couldn't read the picture" }
    }

    PageScaffold("Persona") {
        image?.let { bitmap ->
            item {
                Image(bitmap = bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxWidth().wrapContentWidth().padding(bottom = 12.dp).size(96.dp).clip(CircleShape))
            }
        }
        item {
            NavRow("Choose a picture", "Only stored on this device", icon = false) {
                try {
                    pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                } catch (_: ActivityNotFoundException) {
                    message = "No photo picker on this device"
                }
            }
        }
        if (image != null) item { NavRow("Remove the picture", null, icon = false) { scope.launch { AppContainer.personaAvatar.clear() } } }
        item { InputField("Name", name) }
        item { InputField("What the persona calls you", callsUser) }
        item { InputField("Line added to notifications ({app} = app name)", line) }
        item {
            NavRow("Save", message, icon = false) {
                val next = persona.copy(name = name.text.trim().take(40).toString(), callsUser = callsUser.text.trim().take(40).toString(), line = line.text.trim().take(120).toString())
                message = when {
                    next.name.isEmpty() -> "Enter a name"
                    !PersonaText.keepsFacts("", "", next.line) -> "The line can't contain numbers or links"
                    else -> {
                        update { it.copy(persona = it.persona.copy(name = next.name, callsUser = next.callsUser, line = next.line)) }
                        "Saved"
                    }
                }
            }
        }
        item { SwitchRow("Show the original text", "Below the persona's words", persona.showOriginal) { on -> update { it.copy(persona = it.persona.copy(showOriginal = on)) } } }
        item { SectionTitle("Home screen") }
        item { SwitchRow("Persona card", "Under the clock: a greeting and waiting digests", config.showCard) { on -> update { it.copy(showCard = on) } } }
        item { NavRow("Tap opens", config.assistantPackage?.let(label) ?: "History", icon = false) { pickingApp = !pickingApp } }
        if (pickingApp) {
            item { NavRow("History", null, icon = false) { pickingApp = false; update { it.copy(assistantPackage = null) } } }
            items(apps.sortedBy { it.label.lowercase() }, key = { it.packageName }) { app ->
                NavRow(app.label, null, icon = false) { pickingApp = false; update { it.copy(assistantPackage = app.packageName) } }
            }
        }
    }
}
