package dev.shinano.launcher.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.PolicyChange
import dev.shinano.launcher.domain.PolicyContent
import dev.shinano.launcher.domain.ServerUrl
import dev.shinano.launcher.ui.SettingsAppIcon
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Muse(SPEC-M18 M22): 届いた提案を使うか決める、接続、使用中の提案。 */
@Composable
internal fun MusePage(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sync = AppContainer.museSync
    val status by sync.status.collectAsStateWithLifecycle()
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    val settings by AppContainer.settingsRepository.settings.collectAsStateWithLifecycle()
    val unsent by AppContainer.memos.count.collectAsStateWithLifecycle()
    val label = rememberAppLabels()
    val url = rememberTextFieldState()
    // キーは、画面の保存状態(端末に書かれることがある)に入れない。
    val key = remember { TextFieldState() }
    var error by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf<String?>(null) }
    var confirmRollback by remember { mutableStateOf(false) }
    var confirmDeleteMemos by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    LaunchedEffect(status.url) { if (status.url != null) key.clearText() }

    fun connect() {
        val typed = key.text.toString().trim()
        error = when {
            ServerUrl.normalize(url.text.toString()) == null -> "サーバの URL は、https:// から始まる形で入れてください。"
            !ServerUrl.isValidKey(typed) -> "キーの形式が正しくありません。空白や改行が含まれていないか確認してください。"
            else -> null
        }
        if (error == null) scope.launch {
            if (sync.connect(url.text.toString(), typed)) AppContainer.launchInApp { sync.sync() } else error = "接続情報を保存できませんでした。"
        }
    }

    Box(Modifier.fillMaxSize()) {
        PageFrame(Page.Muse.title, onBack) {
            config.pendingPolicy?.let { p ->
                val changes = PolicyChange.between(config.policy?.content ?: PolicyContent(), p.content, label)
                item(key = "pending-title") { Heading("新しい提案") }
                item(key = "pending") { Group { Item("提案 ${p.version}", p.note.ifBlank { "変更内容 ${changes.size} 件" }) } }
                item(key = "changes-title") { Heading(if (changes.isEmpty()) "変更はありません" else "変更内容") }
                groupItems(changes.withIndex().toList(), key = { "c:${it.index}" }) { (_, c) -> Item("${c.kind.word}: ${c.title}", c.detail) }
                item(key = "decide") {
                    Box(Modifier.padding(top = 16.dp)) {
                        Column {
                            Button("適用") { saveEditor { c -> if (c.pendingPolicy == p) c.approve() else c } }
                            Button("適用しない", primary = false) { saveEditor { c -> if (c.pendingPolicy == p) c.decline() else c } }
                        }
                    }
                }
            }

            item(key = "connection") { Heading("接続") }
            if (status.url == null) {
                item(key = "fields") {
                    Group {
                        InputItem("サーバの URL", url, hint = "https://")
                        InputItem("ランチャー用キー", key, secure = true)
                    }
                }
                item(key = "about") { Note(error ?: "Muse に送信するのは、アプリごとの通知件数と、「メモ」をオンにしたときに保存したメモだけです。通知の内容や送信者は送信しません。", if (error == null) colors.sub else colors.danger) }
                item(key = "connect") { Button("接続", onClick = ::connect) }
            } else {
                item(key = "status") {
                    Group {
                        val at = if (status.lastAt > 0) "最終確認: " + DateTimeFormatter.ofPattern("M月d日 H:mm").format(Instant.ofEpochMilli(status.lastAt).atZone(ZoneId.systemDefault())) + "\n" else ""
                        Item(if (status.busy) "確認中…" else status.message ?: "接続済み", at + status.url)
                        Item("今すぐ更新", accent = true) { if (!status.busy) AppContainer.launchInApp { sync.sync() } }
                        Item("送信データ", "アプリごとの通知件数", next = true) { scope.launch { sending = AppContainer.notifEditor.report().toJson(pretty = true) } }
                        Item("接続を解除", danger = true) { confirmDisconnect = true }
                    }
                }
            }

            // 切断したあとも、残っているメモは消せるようにする。
            if (status.url != null || unsent > 0) {
                item(key = "memo-title") { Heading("メモ") }
                item(key = "memo") {
                    Group {
                        if (status.url != null) {
                            SwitchItem("検索画面からメモを送信", "検索画面に入力した文を保存して、Muse に送信します", settings.museMemo) { on ->
                                AppContainer.launchInApp { AppContainer.settingsRepository.update { it.copy(museMemo = on) } }
                            }
                        }
                        if (unsent > 0) {
                            Item("未送信のメモ", listOfNotNull("$unsent 件", status.memoError.takeIf { settings.museMemo }).joinToString("\n"))
                            if (status.url != null && settings.museMemo) Item("今すぐ送信", accent = true) { AppContainer.launchInApp { sync.sendMemos() } }
                            Item("未送信のメモを削除", danger = true) { confirmDeleteMemos = true }
                        }
                    }
                }
            }

            config.policy?.let { policy ->
                item(key = "using") { Heading("適用中の提案") }
                item(key = "policy") {
                    Group {
                        Item("提案 ${policy.version}", policy.note.ifBlank { null })
                        Item(config.previousPolicy?.let { "提案 ${it.version} に戻す" } ?: "適用を解除", danger = true) { confirmRollback = true }
                    }
                }
                if (policy.content.rules.isNotEmpty()) {
                    item(key = "rules") { Heading("提案によるアプリの設定") }
                    groupItems(policy.content.rules, key = { "p:${it.id}" }) { r -> Item(label(r.packageName), "${r.lane.label}\n${r.reason}", lead = { SettingsAppIcon(r.packageName, 40.dp) }) }
                    item(key = "rules-note") { Note("自分で変更した設定が優先されます。") }
                }
            }
        }

        sending?.let { text -> Sheet("送信データ", onClose = { sending = null }) { Txt(text, Modifier.padding(horizontal = 16.dp)) } }
        if (confirmRollback) {
            val previous = config.previousPolicy
            ConfirmSheet(
                previous?.let { "提案 ${it.version} に戻しますか?" } ?: "提案の適用を解除しますか?",
                (if (previous == null) "自分で変更した設定だけが使用されます。" else "") + "現在の提案は、再度受け取れません。",
                if (previous == null) "適用を解除" else "戻す", onClose = { confirmRollback = false },
            ) { saveEditor { it.rollback() } }
        }
        if (confirmDeleteMemos) {
            ConfirmSheet("未送信のメモを削除しますか?", "$unsent 件のメモを、送信せずにこの端末から削除します。元に戻せません。", "削除", onClose = { confirmDeleteMemos = false }) {
                AppContainer.launchInApp { sync.discardMemos() }
            }
        }
        if (confirmDisconnect) {
            ConfirmSheet("接続を解除しますか?", "URL とキーをこの端末から削除します。適用中の提案は引き続き使用されます。" + if (unsent > 0) "未送信のメモは端末に残ります。" else "", "接続を解除", onClose = { confirmDisconnect = false }) {
                AppContainer.launchInApp { sync.disconnect() }
            }
        }
    }
}

private val PolicyChange.Kind.word: String
    get() = when (this) {
        PolicyChange.Kind.ADDED -> "追加"
        PolicyChange.Kind.REMOVED -> "削除"
        PolicyChange.Kind.CHANGED -> "変更"
    }
