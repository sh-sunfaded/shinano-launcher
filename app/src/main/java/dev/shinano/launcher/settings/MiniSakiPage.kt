package dev.shinano.launcher.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.minisaki.data.ScreenshotWatcher
import dev.shinano.launcher.minisaki.domain.DialoguePackDiff
import dev.shinano.launcher.minisaki.domain.DormantAppItem
import dev.shinano.launcher.minisaki.domain.FocusPhase
import dev.shinano.launcher.minisaki.domain.HomeEndpointParser
import dev.shinano.launcher.minisaki.domain.MiniSakiConfig
import dev.shinano.launcher.minisaki.domain.VipContact
import dev.shinano.launcher.ui.SettingsAppIcon
import kotlinx.coroutines.launch

/**
 * ミニ咲季の設定画面(ENG-12〜ENG-17 統合)。
 * キルスイッチ・セーフモード解除・台詞パック差分承認・感知/入力(M2)・見張り(M3)・先回り/密着(M4)を一元管理する。
 */
@Composable
internal fun MiniSakiPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cfgRepo = AppContainer.miniSakiConfig
    val runtime = AppContainer.miniSaki
    val cfg by cfgRepo.config.collectAsStateWithLifecycle()
    val ui by runtime.uiState.collectAsStateWithLifecycle()
    val activePack by runtime.activePack.collectAsStateWithLifecycle()
    val pendingPack by runtime.pendingPack.collectAsStateWithLifecycle()
    val scannedTag by runtime.scannedNfcTag.collectAsStateWithLifecycle()
    val apps by AppContainer.appRepository.apps.collectAsStateWithLifecycle()
    val label = rememberAppLabels()

    val endpointField = rememberTextFieldState(initialText = cfg.homeEndpoint)
    val vipSenderField = rememberTextFieldState()
    var vipPkg by remember { mutableStateOf<String?>(null) }
    var pickingVipApp by remember { mutableStateOf(false) }
    var addingVip by remember { mutableStateOf(false) }
    var addingReview by remember { mutableStateOf(false) }
    val reviewFront = rememberTextFieldState()
    val reviewBack = rememberTextFieldState()
    var dormantList by remember { mutableStateOf<List<DormantAppItem>?>(null) }
    var endpointNote by remember { mutableStateOf<String?>(null) }
    var confirmRollback by remember { mutableStateOf(false) }
    var eventPreview by remember { mutableStateOf<String?>(null) }

    val mediaPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scope.launch { cfgRepo.update { it.copy(screenshotBubbleEnabled = true) } }
    }
    val calendarPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scope.launch { cfgRepo.update { it.copy(preflightEnabled = true) } }
    }
    val locationPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scope.launch { cfgRepo.update { it.copy(departureAdvisorEnabled = true) } }
    }

    fun updateCfg(transform: (MiniSakiConfig) -> MiniSakiConfig) {
        scope.launch { cfgRepo.update(transform) }
    }

    LaunchedEffect(cfg.homeEndpoint) {
        if (endpointField.text.toString() != cfg.homeEndpoint && cfg.homeEndpoint.isNotEmpty() && endpointField.text.isEmpty()) {
            endpointField.edit { replace(0, length, cfg.homeEndpoint) }
        }
    }

    Box(Modifier.fillMaxSize()) {
        PageFrame(Page.MiniSaki.title, onBack) {
            if (ui.safeMode) {
                item(key = "safemode") {
                    Notice(
                        title = "セーフモードで一時停止中",
                        text = "起動時の連続エラーを検知したため、ホームを守るためにミニ咲季を自動無効化しました。",
                        action = "セーフモードを解除",
                    ) { runtime.exitSafeModeAndRestart() }
                }
            }

            item(key = "killswitch") {
                Group {
                    SwitchItem(
                        title = "ミニ咲季を有効にする",
                        value = if (cfg.enabled) "稼働中(${ui.timeBand.label}・${ui.focusPhase.label})" else "オフ(キルスイッチ)",
                        checked = cfg.enabled,
                    ) { on ->
                        updateCfg { it.copy(enabled = on) }
                        if (on) {
                            saveEditor { it.copy(showCard = true) }
                            runtime.startAfterFirstFrame()
                        }
                    }
                }
            }

            // ENG-15 / ENG-17: 承認待ち台詞パックの差分承認
            pendingPack?.let { nextPack ->
                val diffs = DialoguePackDiff.between(activePack, nextPack)
                item(key = "pack-pending-h") { Heading("新しい台詞パックの提案") }
                item(key = "pack-pending") {
                    Group {
                        Item("台詞パック v${nextPack.version}", nextPack.note.ifBlank { "変更スロット ${diffs.size} 件" })
                    }
                }
                groupItems(diffs, key = { "pd:${it.slotKey}" }) { d ->
                    val summary = listOfNotNull(
                        if (d.added > 0) "追加 ${d.added}" else null,
                        if (d.changed > 0) "変更 ${d.changed}" else null,
                        if (d.removed > 0) "削除 ${d.removed}" else null,
                    ).joinToString(" / ")
                    Item(d.slotLabel, listOfNotNull(summary, d.sample).joinToString("\n"))
                }
                item(key = "pack-decide") {
                    Box(Modifier.padding(top = 12.dp)) {
                        Column {
                            Button("台詞パックを適用") { scope.launch { runtime.approvePendingPack() } }
                            Button("適用しない", primary = false) { scope.launch { runtime.declinePendingPack() } }
                        }
                    }
                }
            }

            // M2: 感知と入力
            item(key = "m2-h") { Heading("感知と入力 (M2)") }
            item(key = "m2") {
                Group {
                    SwitchItem("起床・就寝・帰宅/外出トリガー", "二条件 AND と自宅ネットワーク疎通で判定(位置情報不要)", cfg.triggersEnabled) { on ->
                        updateCfg { it.copy(triggersEnabled = on) }
                    }
                    InputItem("自宅ネットワーク疎通先", endpointField, hint = "例: 192.168.1.1:80 または http://home.local")
                    Item("疎通先を保存", endpointNote ?: "Wi-Fi 接続時にこの先へ到達できれば「自宅」と判定", accent = true) {
                        val raw = endpointField.text.toString().trim()
                        if (raw.isEmpty() || HomeEndpointParser.parse(raw) != null) {
                            updateCfg { it.copy(homeEndpoint = raw) }
                            endpointNote = if (raw.isEmpty()) "疎通先を解除しました" else "保存しました($raw)"
                        } else {
                            endpointNote = "ホスト:ポート または http(s):// の形式で入力してください"
                        }
                    }
                    SwitchItem("通話終了キャプチャ", "通話が終わった直後にメモ案内を出す", cfg.callEndCaptureEnabled) { on ->
                        updateCfg { it.copy(callEndCaptureEnabled = on) }
                    }
                    SwitchItem("スクショ仕分けバブル", "新規スクショ検知時にホームで仕分けを提案", cfg.screenshotBubbleEnabled) { on ->
                        if (on && !ScreenshotWatcher.hasMediaPermission(context)) {
                            mediaPerm.launch(ScreenshotWatcher.requiredPermission())
                        } else {
                            updateCfg { it.copy(screenshotBubbleEnabled = on) }
                        }
                    }
                }
            }
            item(key = "m2-note") { Note("他アプリの共有メニューから「咲季に送る」でいつでもメモを送れます。") }

            // M3: 同期と見張り
            item(key = "m3-h") { Heading("同期と見張り (M3)") }
            item(key = "m3") {
                Group {
                    val packSummary = if (cfg.appliedPackVersion > 0) "適用中: v${cfg.appliedPackVersion}" else "内蔵フォールバック v1 (104 本)"
                    Item("台詞パック", packSummary)
                    if (cfg.appliedPackVersion > 0) {
                        Item(cfg.previousPackVersion?.let { "台詞パック v$it に戻す" } ?: "内蔵パックに戻す", danger = true) { confirmRollback = true }
                    }
                    Item("イベント集計データを確認", "Muse へ送る件数と種別のみ", next = true) {
                        scope.launch { eventPreview = runtime.buildEventReport().toJson(pretty = true) }
                    }
                    SwitchItem("バッテリー保証アラート", "残量 ${cfg.batteryMinPct}% 以下や就寝前 ${cfg.batteryPreSleepPct}% 未満で通知", cfg.batteryGuaranteeEnabled) { on ->
                        updateCfg { it.copy(batteryGuaranteeEnabled = on) }
                    }
                    SwitchItem("VIP 返信漏れ追跡", "未返信が ${cfg.vipOverdueMinutes} 分続いたらリマインド", cfg.vipTrackingEnabled) { on ->
                        updateCfg { it.copy(vipTrackingEnabled = on) }
                    }
                    SwitchItem("夜間 DND + VIP 貫通", "おやすみ時間中でも VIP からの会話通知は貫通させる", cfg.nightDndEnabled) { on ->
                        updateCfg { it.copy(nightDndEnabled = on) }
                    }
                    Item("VIP 連絡先を追加", "登録済み ${cfg.vipContacts.size} 件", accent = true) { addingVip = true }
                }
            }
            if (cfg.vipContacts.isNotEmpty()) {
                groupItems(cfg.vipContacts.withIndex().toList(), key = { "vip:${it.index}:${it.value.packageName}:${it.value.sender}" }) { (_, v) ->
                    Item(v.sender, label(v.packageName), trail = {
                        TextButton("削除") { updateCfg { it.copy(vipContacts = it.vipContacts - v) } }
                    })
                }
            }

            // M4: 先回りと密着
            item(key = "m4-h") { Heading("先回りと密着 (M4)") }
            item(key = "m4") {
                Group {
                    SwitchItem("予定 5 分前プレフライト", "端末カレンダーを読み取り直前に準備チェックを提案", cfg.preflightEnabled) { on ->
                        if (on) calendarPerm.launch(Manifest.permission.READ_CALENDAR) else updateCfg { it.copy(preflightEnabled = false) }
                    }
                    SwitchItem("出発デッドライン催促", "外出予定の直前だけ単発測位で出発目安を計算(常時追跡なし)", cfg.departureAdvisorEnabled) { on ->
                        if (on) locationPerm.launch(Manifest.permission.ACCESS_COARSE_LOCATION) else updateCfg { it.copy(departureAdvisorEnabled = false) }
                    }
                    SwitchItem("端末酷使スコア休憩提案", "連続点灯や深夜利用から休憩を提案(強制ロックなし)", cfg.overuseAlertEnabled) { on ->
                        updateCfg { it.copy(overuseAlertEnabled = on) }
                    }
                    Item("復習カードを追加", "期限到来 ${ui.dueReviews} 枚", accent = true) { addingReview = true }
                    Item("休眠アプリ監査", "${cfg.dormantDays} 日以上未使用のアプリを確認", next = true) {
                        scope.launch { dormantList = runtime.auditDormantApps() }
                    }
                }
            }

            // NFC タグ割り当て
            if (scannedTag != null || cfg.nfcTagPhases.isNotEmpty()) {
                item(key = "nfc-h") { Heading("NFC フェーズ切替") }
                scannedTag?.let { uid ->
                    item(key = "nfc-new") {
                        Group {
                            Item("直前に読み取った NFC タグ: $uid", "割り当てるフェーズを選択")
                            FocusPhase.entries.forEach { phase ->
                                Item("${phase.label}に割り当て", accent = true) {
                                    updateCfg { it.copy(nfcTagPhases = it.nfcTagPhases + (uid to phase)) }
                                }
                            }
                        }
                    }
                }
                if (cfg.nfcTagPhases.isNotEmpty()) {
                    groupItems(cfg.nfcTagPhases.entries.toList(), key = { "nfc:${it.key}" }) { (uid, phase) ->
                        Item(uid, "${phase.label}フェーズ", trail = {
                            TextButton("解除") { updateCfg { it.copy(nfcTagPhases = it.nfcTagPhases - uid) } }
                        })
                    }
                }
            }
        }

        // VIP 追加シート
        if (addingVip) {
            Sheet("VIP 連絡先を追加", onClose = { addingVip = false }) {
                Group {
                    Item("アプリ", vipPkg?.let(label) ?: "選択してください", next = true) { pickingVipApp = true }
                    InputItem("送信者名(通知の表示名)", vipSenderField, hint = "例: 花海 佑芽")
                }
                Box(Modifier.padding(top = 12.dp)) {
                    Button("追加") {
                        val pkg = vipPkg
                        val sender = vipSenderField.text.toString().trim()
                        if (pkg != null && sender.isNotEmpty()) {
                            updateCfg { it.copy(vipContacts = (it.vipContacts + VipContact(pkg, sender)).distinct()) }
                            vipSenderField.clearText()
                            addingVip = false
                        }
                    }
                }
            }
        }
        if (pickingVipApp) {
            Sheet("アプリを選択", onClose = { pickingVipApp = false }) {
                Group {
                    apps.sortedBy { it.label.lowercase() }.forEach { app ->
                        Item(app.label, lead = { SettingsAppIcon(app.packageName, 40.dp) }) {
                            vipPkg = app.packageName
                            pickingVipApp = false
                        }
                    }
                }
            }
        }

        // 復習カード追加シート
        if (addingReview) {
            Sheet("復習カードを追加", onClose = { addingReview = false }) {
                Group {
                    InputItem("問題・メモ", reviewFront, hint = "覚えておきたいこと")
                    InputItem("答え・詳細", reviewBack, hint = "確認したい内容")
                }
                Box(Modifier.padding(top = 12.dp)) {
                    Button("追加") {
                        val f = reviewFront.text.toString().trim()
                        val b = reviewBack.text.toString().trim()
                        if (f.isNotEmpty() && b.isNotEmpty()) {
                            runtime.addLocalReviewCard(f, b)
                            reviewFront.clearText()
                            reviewBack.clearText()
                            addingReview = false
                        }
                    }
                }
            }
        }

        // 休眠アプリ監査シート
        dormantList?.let { items ->
            Sheet("休眠アプリ監査 (${items.size} 件)", onClose = { dormantList = null }) {
                if (items.isEmpty()) {
                    Note("休眠状態のアプリは見つかりませんでした。")
                } else {
                    Group {
                        items.forEach { d ->
                            val subtitle = d.unusedDays?.let { "${it}日未使用" } ?: "起動記録なし"
                            Item(
                                title = d.app.label,
                                value = subtitle,
                                lead = { SettingsAppIcon(d.app.packageName, 40.dp) },
                                trail = {
                                    Column {
                                        TextButton("非表示") {
                                            scope.launch { AppContainer.hiddenAppsRepository.hide(d.app.packageName) }
                                            dormantList = items.filterNot { it.app.packageName == d.app.packageName }
                                        }
                                        TextButton("削除") {
                                            AppContainer.appRepository.requestUninstall(d.app.packageName)
                                        }
                                        TextButton("残す") {
                                            updateCfg { it.copy(dormantIgnoredPackages = it.dormantIgnoredPackages + d.app.packageName) }
                                            dormantList = items.filterNot { it.app.packageName == d.app.packageName }
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        eventPreview?.let { json ->
            Sheet("イベント集計データ", onClose = { eventPreview = null }) {
                Txt(json, Modifier.padding(horizontal = 16.dp))
            }
        }

        if (confirmRollback) {
            ConfirmSheet(
                title = "台詞パックを戻しますか?",
                text = "前の版、または内蔵フォールバックパックへ切り戻します。",
                action = "戻す",
                onClose = { confirmRollback = false },
            ) {
                scope.launch { runtime.rollbackPack() }
            }
        }
    }
}
