package dev.shinano.launcher.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.PolicyChange
import dev.shinano.launcher.domain.PolicyContent
import dev.shinano.launcher.domain.ServerUrl
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Muse との接続(SPEC-M18 M22): 届いた提案の承認、接続先とキー、手動の確認、送る内容、直前の版へ戻す。 */
@Composable
internal fun MusePage(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sync = AppContainer.museSync
    val status by sync.status.collectAsStateWithLifecycle()
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    val label = rememberAppLabels()
    val url = rememberTextFieldState()
    // キーは、画面の保存状態(端末に書かれることがある)に入れない。
    val key = remember { TextFieldState() }
    var error by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<String?>(null) }
    var confirmRollback by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    LaunchedEffect(status.url) { if (status.url != null) key.clearText() }

    fun connect() {
        val typed = key.text.toString().trim()
        error = when {
            ServerUrl.normalize(url.text.toString()) == null -> "URL は https:// から始まる形で入れてください"
            !ServerUrl.isValidKey(typed) -> "キーの形が違います。空白や改行が混ざっていないか確かめてください"
            else -> null
        }
        if (error == null) scope.launch {
            if (sync.connect(url.text.toString(), typed)) AppContainer.launchInApp { sync.sync() } else error = "この端末に保存できませんでした"
        }
    }

    Box(Modifier.fillMaxSize()) {
        EditorScaffold("Muse", onBack) {
            config.pendingPolicy?.let { p ->
                val changes = PolicyChange.between(config.policy?.content ?: PolicyContent(), p.content, label)
                item(key = "pending") {
                    Panel(warn = true) {
                        Txt("新しい提案(${p.version} 版)", size = 19.sp, weight = FontWeight.Medium)
                        if (p.note.isNotBlank()) Txt(p.note, size = 15.sp)
                        Txt("使うと決めるまで、通知の扱いは変わりません", color = SUB, size = 13.sp)
                    }
                }
                item(key = "changes") { Heading(if (changes.isEmpty()) "変わるところはありません" else "変わるところ ${changes.size} 件") }
                items(changes) { c -> ChangeRow(c) }
                item(key = "decide") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ActionButton("この提案を使う") { saveEditor { c -> if (c.pendingPolicy == p) c.approve() else c } }
                        ActionButton("使わない", primary = false) { saveEditor { c -> if (c.pendingPolicy == p) c.decline() else c } }
                    }
                }
            }

            item(key = "connection") { Heading("接続") }
            if (status.url == null) {
                item(key = "about") { Hint("自分のサーバを通して、Muse にルールと文を提案してもらえます。送るのはアプリごとの件数だけで、通知の中身や相手の名前は送りません。") }
                item(key = "url") { InputField("サーバの URL", url, hint = "https://…") }
                item(key = "key") { InputField("ランチャー用のキー(Muse 用とは別です)", key, hint = "キーを貼り付ける", secure = true) }
                error?.let { item(key = "error") { Txt(it, color = BAD, size = 14.sp) } }
                item(key = "connect") { ActionButton("つなぐ") { connect() } }
            } else {
                item(key = "status") {
                    Panel {
                        Txt(if (status.busy) "確認しています…" else status.message ?: "まだ確認していません", size = 17.sp, weight = FontWeight.Medium)
                        val at = if (status.lastAt > 0) "\n最後の確認: " + DateTimeFormatter.ofPattern("M/d H:mm").format(Instant.ofEpochMilli(status.lastAt).atZone(ZoneId.systemDefault())) else ""
                        Txt(status.url + at, color = SUB, size = 13.sp)
                        ActionButton("今すぐ確認", primary = config.pendingPolicy == null) { if (!status.busy) AppContainer.launchInApp { sync.sync() } }
                    }
                }
            }
            item(key = "preview") { ItemRow("送る内容を見る", "アプリごとの件数だけ", trailing = { Arrow() }) { scope.launch { preview = AppContainer.notifEditor.report().toJson(pretty = true) } } }

            config.policy?.let { policy ->
                item(key = "using") { Heading("使っている提案") }
                item(key = "policy") {
                    Panel {
                        Txt("${policy.version} 版", size = 17.sp, weight = FontWeight.Medium)
                        if (policy.note.isNotBlank()) Txt(policy.note, color = SUB, size = 14.sp)
                        Txt("ルール ${policy.content.rules.size} 件、言い換えの文 ${policy.content.templates.size} 件。自分で決めた扱いが優先します", color = SUB, size = 13.sp)
                        ActionButton(config.previousPolicy?.let { "${it.version} 版に戻す" } ?: "使うのをやめる", primary = false) { confirmRollback = true }
                    }
                }
                items(policy.content.rules, key = { "p:${it.id}" }) { r -> ItemRow(label(r.packageName), r.reason, trailing = { LaneBadge(r.lane) }) }
            }
            if (status.url != null) item(key = "disconnect") { ActionButton("接続をやめる", primary = false, danger = true) { confirmDisconnect = true } }
        }

        preview?.let { text -> EditorSheet("送る内容", onClose = { preview = null }) { Txt(text, color = SUB, size = 13.sp) } }
        if (confirmRollback) {
            EditorSheet("前に戻しますか?", onClose = { confirmRollback = false }) {
                Hint((config.previousPolicy?.let { "${it.version} 版の提案に戻します。" } ?: "自分で決めた扱いだけを使います。") + "今の版は、もう提案されません。")
                ActionButton("やめる") { confirmRollback = false }
                ActionButton("戻す", primary = false, danger = true) { confirmRollback = false; saveEditor { it.rollback() } }
            }
        }
        if (confirmDisconnect) {
            EditorSheet("接続をやめますか?", onClose = { confirmDisconnect = false }) {
                Hint("この端末から URL とキーを消します。使っている提案は、そのまま残ります。")
                ActionButton("つないだままにする") { confirmDisconnect = false }
                ActionButton("接続をやめる", primary = false, danger = true) { confirmDisconnect = false; AppContainer.launchInApp { sync.disconnect() } }
            }
        }
    }
}

@Composable
private fun ChangeRow(c: PolicyChange) {
    val (word, color) = when (c.kind) {
        PolicyChange.Kind.ADDED -> "追加" to GOOD
        PolicyChange.Kind.REMOVED -> "なくなる" to BAD
        PolicyChange.Kind.CHANGED -> "変更" to ACCENT
    }
    Panel {
        Txt(word, color = color, size = 13.sp, weight = FontWeight.Medium)
        Txt(c.title, size = 16.sp, weight = FontWeight.Medium)
        Txt(c.detail, color = SUB, size = 14.sp)
    }
}
