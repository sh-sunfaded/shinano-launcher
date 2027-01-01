package dev.shinano.launcher.settings

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.Expression
import dev.shinano.launcher.domain.PersonaSettings
import dev.shinano.launcher.domain.PersonaText
import dev.shinano.launcher.ui.SettingsAppIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** ペルソナの設定(SPEC-M18 M19・M23)。見本を見ながら決める。入力は、自動で保存する。 */
@Composable
internal fun PersonaPage(onBack: () -> Unit) {
    // 保存した値を読み終えるまで、入力欄を出さない(既定の値で上書きしないため)。
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { AppContainer.editorConfig.read(); loaded = true }
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    if (!loaded) {
        PageFrame(Page.Persona.title, onBack) { }
        return
    }
    // Muse の提案を使って中身が変わったら、入力欄も新しい値にする。
    key(config.policy?.version) { PersonaForm(onBack) }
}

@Composable
private fun PersonaForm(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    val image by AppContainer.personaAvatar.image.collectAsStateWithLifecycle()
    val apps by AppContainer.appRepository.apps.collectAsStateWithLifecycle()
    val label = rememberAppLabels()
    val persona = config.persona
    val name = rememberTextFieldState(persona.name)
    val callsUser = rememberTextFieldState(persona.callsUser)
    val line = rememberTextFieldState(persona.line)
    var pictureError by remember { mutableStateOf<String?>(null) }
    var pickingApp by remember { mutableStateOf(false) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { pictureError = if (AppContainer.personaAvatar.set(uri)) null else "画像を読み込めませんでした。" }
    }
    fun choosePicture() {
        try {
            pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: ActivityNotFoundException) {
            pictureError = "画像を選択できるアプリがありません。"
        }
    }

    val moodStopped by AppContainer.miniPersona.stopped.collectAsStateWithLifecycle()
    val expressions by AppContainer.expressionImages.images.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { AppContainer.expressionImages.load() }
    var editing by remember { mutableStateOf<Expression?>(null) }
    var expressionError by remember { mutableStateOf<String?>(null) }
    // 画像を選ぶ画面から戻るまでに、この画面が作り直されることがある。
    var pickingFor by rememberSaveable { mutableStateOf<String?>(null) }
    val pickExpression = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val e = Expression.fromKey(pickingFor)
        if (uri != null && e != null) scope.launch { expressionError = if (AppContainer.expressionImages.set(e, uri)) null else "画像を読み込めませんでした。" }
    }
    fun chooseExpression(e: Expression) {
        pickingFor = e.key
        try {
            pickExpression.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: ActivityNotFoundException) {
            expressionError = "画像を選択できるアプリがありません。"
        }
    }

    fun typed(base: PersonaSettings) = base.copy(name = name.text.trim().take(40).toString(), callsUser = callsUser.text.trim().take(40).toString(), line = line.text.trim().take(120).toString())
    val draft = typed(persona)

    // 入力が止まったとき・ページを離れるとき・アプリを離れるときに保存する。
    // 直前の入力が画面にまだ反映されていないことがあるので、入力欄から直接読む。
    fun save() {
        val saved = AppContainer.editorConfig.config.value.persona
        val new = typed(saved)
        if (new != saved && personaError(new) == null) saveEditor { it.copy(persona = it.persona.copy(name = new.name, callsUser = new.callsUser, line = new.line)) }
    }
    LaunchedEffect(draft) {
        delay(600)
        save()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { save() }
    DisposableEffect(Unit) { onDispose { save() } }
    val error = personaError(draft)

    Box(Modifier.fillMaxSize()) {
        PageFrame(Page.Persona.title, onBack) {
            item(key = "preview-title") { Heading("プレビュー") }
            item(key = "preview") { NotificationPreview(PersonaText.render("スタミナ", "120 回復しました", "ゲーム", draft, emptyList(), 0), draft, "ゲーム") }
            item(key = "words-title") { Heading("プロフィール") }
            item(key = "words") {
                Group {
                    InputItem("名前", name)
                    InputItem("あなたの呼び方", callsUser, hint = "例: プロデューサー")
                    InputItem("冒頭のメッセージ", line)
                    SwitchItem("元の通知を表示", "内容を言い換えたときに、元の文も表示", persona.showOriginal) { on -> saveEditor { it.copy(persona = it.persona.copy(showOriginal = on)) } }
                }
            }
            item(key = "words-note") { Note(error ?: "変更は自動的に保存されます。{app} はアプリ名に置き換わります。", if (error == null) colors.sub else colors.danger) }
            item(key = "picture-title") { Heading("画像") }
            item(key = "picture") {
                Group {
                    Item(if (image == null) "画像を選択" else "画像を変更", lead = { Avatar(image, draft.name, 40.dp) }, onClick = ::choosePicture)
                    if (image != null) Item("画像を削除", danger = true) { scope.launch { AppContainer.personaAvatar.clear() } }
                }
            }
            pictureError?.let { item(key = "picture-error") { Note(it, colors.danger) } }
            item(key = "home-title") { Heading("キャラクターのカード") }
            item(key = "home") {
                Group {
                    SwitchItem("ホーム画面に表示", "時計の下に表示", config.showCard) { on -> saveEditor { it.copy(showCard = on) } }
                    if (config.showCard) {
                        SwitchItem(
                            "表情と一言を自動で変更",
                            if (moodStopped) "起動直後にアプリが続けて終了したため、停止しました" else "時間帯、充電、サイレント モードに合わせて変更",
                            config.cardMood && !moodStopped,
                        ) { on ->
                            if (on) AppContainer.miniPersona.resume()
                            saveEditor { it.copy(cardMood = on) }
                        }
                    }
                    if (config.showCard) Item("タップしたときの動作", config.assistantPackage?.let(label) ?: Page.History.title) { pickingApp = true }
                }
            }
            if (config.showCard && config.cardMood && !moodStopped) {
                item(key = "expressions-title") { Heading("表情の画像") }
                groupItems(Expression.entries, key = { "e:${it.key}" }) { e ->
                    val own = expressions[e]
                    Item(e.label, if (own == null) "未設定" else "設定済み", lead = { Avatar(own ?: image, draft.name, 40.dp) }) {
                        if (own == null) chooseExpression(e) else editing = e
                    }
                }
                item(key = "expressions-note") { Note(expressionError ?: "未設定の表情では、「画像」で選んだ画像を使用します。", if (expressionError == null) colors.sub else colors.danger) }
            }
        }
        editing?.let { e ->
            Sheet("表情: ${e.label}", onClose = { editing = null }) {
                Group {
                    Item("画像を変更") { editing = null; chooseExpression(e) }
                    Item("画像を削除", danger = true) { editing = null; scope.launch { AppContainer.expressionImages.clear(e) } }
                }
            }
        }
        if (pickingApp) {
            fun choose(pkg: String?) { pickingApp = false; saveEditor { it.copy(assistantPackage = pkg) } }
            Sheet("タップしたときの動作", onClose = { pickingApp = false }) {
                Group {
                    Item(Page.History.title, lead = { GlyphCircle(Glyph.History) }) { choose(null) }
                    apps.sortedBy { it.label.lowercase() }.forEach { app -> Item(app.label, lead = { SettingsAppIcon(app.packageName, 40.dp) }) { choose(app.packageName) } }
                }
            }
        }
    }
}

/** 保存できない理由。なければ null。 */
private fun personaError(p: PersonaSettings): String? = when {
    p.name.isEmpty() -> "名前を入力してください。"
    !PersonaText.keepsFacts("", "", p.line) -> "冒頭のメッセージに、数字とリンクは使用できません。"
    else -> null
}
