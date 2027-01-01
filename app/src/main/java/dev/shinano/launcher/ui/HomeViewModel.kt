package dev.shinano.launcher.ui

import android.app.PendingIntent
import android.util.Log
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.AppGrouping
import dev.shinano.launcher.domain.Captures
import dev.shinano.launcher.domain.CustomIconShape
import dev.shinano.launcher.domain.EditFavorites
import dev.shinano.launcher.domain.FavoritesOps
import dev.shinano.launcher.data.ShortcutEntry
import dev.shinano.launcher.domain.PopupTarget
import dev.shinano.launcher.domain.Settings
import dev.shinano.launcher.domain.SuggestedApp
import dev.shinano.launcher.domain.PopupConfig
import dev.shinano.launcher.domain.PopupConfigs
import dev.shinano.launcher.data.WidgetApp
import dev.shinano.launcher.data.WidgetProvider
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import dev.shinano.launcher.domain.SheetTarget
import dev.shinano.launcher.domain.IndexSymbol
import dev.shinano.launcher.domain.MemoResult
import dev.shinano.launcher.domain.NavState
import dev.shinano.launcher.domain.Overlay
import dev.shinano.launcher.domain.SearchRow
import dev.shinano.launcher.domain.SearchRows
import dev.shinano.launcher.domain.UsageChannel
import dev.shinano.launcher.domain.UsageScore
import dev.shinano.launcher.domain.NotifAction
import dev.shinano.launcher.domain.NotifSnapshot
import dev.shinano.launcher.domain.ReplyStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** ウィジェットの追加の途中で、Activity に頼むこと(PU4)。 */
sealed interface WidgetEvent {
    class RequestBind(val intent: Intent) : WidgetEvent
    class RequestConfigure(val appWidgetId: Int) : WidgetEvent
}

class HomeViewModel : ViewModel() {
    private val apps = AppContainer.appRepository
    private val favorites = AppContainer.favoritesRepository
    private val notifs = AppContainer.notifBridge

    private val usage = AppContainer.usageRepository
    private val hiddenApps = AppContainer.hiddenAppsRepository
    private val shortcutRepo = AppContainer.shortcutRepository
    private val popupConfigs = AppContainer.popupConfigRepository
    private val widgetHost = AppContainer.widgetHost
    private val settingsRepo = AppContainer.settingsRepository
    private val customIcons = AppContainer.customIcons

    private val nav = MutableStateFlow(NavState())
    private val query = MutableStateFlow("")
    private val popupShortcuts = MutableStateFlow<List<ShortcutEntry>>(emptyList())
    private val editSubtitle = MutableStateFlow<String?>(null)
    private val widgetApps = MutableStateFlow<List<WidgetApp>>(emptyList())

    /** ウィジェットを追加している途中の状態(バインド・設定画面の結果を待つ間)。 */
    private data class PendingWidget(val host: String, val id: Int, val provider: ComponentName)
    private var pendingWidget: PendingWidget? = null

    private val _widgetEvents = MutableSharedFlow<WidgetEvent>(extraBufferCapacity = 4)

    /** Activity が受けて、システムの画面を開く(バインドの確認ダイアログ・ウィジェットの設定画面)。 */
    val widgetEvents: SharedFlow<WidgetEvent> = _widgetEvents
    private val replyStatus = MutableStateFlow<Map<String, ReplyStatus>>(emptyMap())

    /**
     * 全アプリ一覧・検索の並べ替えに使う使用頻度の写し。**一覧・検索画面を開く瞬間に撮る**: 開いている間や、アプリを起動して
     * 閉じる(戻る)間に、記録が増えて並びが入れ替わらないようにするため(SPEC-v0.2 DR3)。
     * 設定 `Sort App List by Usage`(既定 ON)・`Smart Suggestions`(既定 ON)は M13 で入るので、それまでは常に ON。
     */
    private data class UsageSnapshot(
        val home: Map<String, Double>,
        val search: Map<String, Double>,
        val lastSearch: String?,
    )

    private val usageSnapshot = MutableStateFlow(takeUsageSnapshot())

    private fun takeUsageSnapshot(): UsageSnapshot {
        val data = usage.usage.value
        val now = System.currentTimeMillis()
        return UsageSnapshot(
            home = UsageScore.snapshot(data.of(UsageChannel.HOME), now),
            search = UsageScore.snapshot(data.of(UsageChannel.SEARCH), now),
            lastSearch = data.lastSearch,
        )
    }

    /** 返信の入力欄の状態(通知の key ごと)。折りたたみ・スクロール・失敗しても文字が残るよう ViewModel が持つ。 */
    private val drafts = HashMap<String, TextFieldState>()

    // 入力は 4 つ(apps, favorites, notifications, listenerEnabled)+ 画面内状態。段階的に combine する。
    private data class Screen(
        val nav: NavState,
        val query: String,
        val usage: UsageSnapshot,
        val hidden: Set<String>,
        val shortcuts: List<ShortcutEntry>,
        val configs: Map<String, PopupConfig>,
        val editSubtitle: String?,
        val widgetApps: List<WidgetApp>,
        val settings: Settings,
    )

    private val screenCore = combine(nav, query, usageSnapshot, hiddenApps.hidden, popupShortcuts) { n, q, u, h, sc ->
        Screen(n, q, u, h, sc, emptyMap(), null, emptyList(), Settings())
    }
    private val screen = combine(screenCore, popupConfigs.configs, editSubtitle, widgetApps, settingsRepo.settings) { s, c, sub, w, st ->
        s.copy(configs = c, editSubtitle = sub, widgetApps = w, settings = st)
    }

    private val base: StateFlow<HomeUiState> = combine(apps.apps, apps.ready, favorites.favorites, screen) { all, ready, favs, (n, q, u, hidden, shortcuts, configs, editSub, widgetList, settings) ->
        val byPkg = all.associateBy { it.packageName }
        val favEntries = favs.orEmpty().mapNotNull { byPkg[it] }
        // 全アプリ一覧・索引は、非表示のアプリを除く(DR4)。検索は、非表示のアプリも含めて、同じ並びで出す(LP6)。
        val sections = AppGrouping.group(all.filter { it.packageName !in hidden }, u.home.takeIf { settings.sortByUsage })
        HomeUiState(
            ready = ready && favs != null,
            favorites = FavoritesOps.onHome(favEntries),
            favoritePackages = favEntries.mapTo(HashSet()) { it.packageName },
            nav = n,
            sections = sections,
            popupShortcuts = if (n.popup != null) shortcuts else emptyList(),
            popupConfigs = configs,
            editPopup = if (n.overlay == Overlay.EditPopup || n.overlay == Overlay.SelectWidget) {
                n.editPopupHost?.let { host -> PopupConfigs.buildEdit(host, all, configs[host] ?: PopupConfig(), hidden, u.home.takeIf { settings.sortByUsage }) }
            } else {
                null
            },
            editPopupShortcutsSubtitle = editSub,
            widgetApps = if (n.overlay == Overlay.SelectWidget) widgetList else emptyList(),
            allApps = all,
            hidden = hidden,
            settings = settings,
            editFavorites = if (n.overlay == Overlay.EditFavorites) EditFavorites.build(all, favs.orEmpty(), hidden, u.home.takeIf { settings.sortByUsage }) else null,
            query = q,
            // 検索画面が開いているときだけ組み立てる。並びは全アプリ一覧と同じ順(SR4)。
            searchRows = if (n.overlay == Overlay.Search) {
                // `Smart Suggestions` が OFF のときは、入力が空のときの候補(`Last result`・`Frequently searched`)を出さない(SR6)。
                SearchRows.build(
                    AppGrouping.group(all, u.home.takeIf { settings.sortByUsage }).values.flatten(),
                    q,
                    if (settings.smartSuggestions) u.search else emptyMap(),
                    if (settings.smartSuggestions) u.lastSearch else null,
                )
            } else {
                emptyList()
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    /** 通知の加工(お気に入りへの絞り込み)は UI が収集している間だけ行う(WhileSubscribed)。 */
    val uiState: StateFlow<HomeUiState> = combine(base, notifs.state, notifs.listenerEnabled, combine(replyStatus, AppContainer.mediaMonitor.state, AppContainer.notifEditor.card, ::Triple), usage.usage) { b, n, enabled, (rs, media, card), usageData ->
        // 消えた通知の入力欄・送信状態は持ち越さない。
        val liveKeys = n.snapshots.values.flatMapTo(HashSet()) { list -> list.map { it.key } }
        drafts.keys.retainAll(liveKeys)
        // NT4: 通知は、ホームに出ているアプリ(お気に入りと提案)の行にだけ出す。設定 `Home Screen Notifications` が OFF のときは出さない。
        // HM6: お気に入りの末尾に出す提案アプリ(`Suggest Often-Used Apps` が ON のとき)。一覧の並びと違い、起動した直後から反映する
        // (ホームの 1 行だけで、並びが入れ替わる心配がないため、最新の使用記録から選ぶ)。
        val suggested = if (b.settings.suggestOftenUsed) {
            val scores = UsageScore.snapshot(usageData.of(UsageChannel.HOME), System.currentTimeMillis())
            SuggestedApp.pick(b.allApps, b.favoritePackages, b.hidden, scores)
        } else {
            null
        }
        val onHome = b.favorites.mapTo(HashSet()) { it.packageName } + listOfNotNull(suggested?.packageName)
        b.copy(
            suggestedApp = suggested,
            media = media,
            personaCard = card,
            listenerEnabled = enabled,
            notifByPkg = if (b.settings.homeNotifications) n.snapshots.filterKeys { it in onHome } else emptyMap(),
            replyStatus = rs.filterKeys { it in liveKeys },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    // ---- 索引・全アプリ一覧・検索画面・BACK・ホームボタン(遷移は NavState に集めてある) ----

    /** 遷移を適用する。一覧・検索画面を開く瞬間に使用頻度の写しを撮り、検索画面でなくなったら入力を捨てる(SR8)。 */
    private fun applyNav(transform: (NavState) -> NavState) {
        val before = nav.value
        val after = transform(before)
        if (after == before) return
        val opening = before.overlay == Overlay.None && after.overlay != Overlay.None ||
            before.overlay != Overlay.Search && after.overlay == Overlay.Search ||
            before.overlay != Overlay.EditFavorites && after.overlay == Overlay.EditFavorites ||
            before.overlay != Overlay.EditPopup && after.overlay == Overlay.EditPopup
        if (opening) usageSnapshot.value = takeUsageSnapshot()
        if (after.overlay != Overlay.Search) {
            query.value = ""
            _memoResult.value = null
        }
        nav.value = after
    }

    fun onIndexDown(symbol: IndexSymbol) = applyNav { it.indexDown(symbol) }

    fun onIndexMove(symbol: IndexSymbol) = applyNav { it.indexMove(symbol) }

    fun onIndexUp() = applyNav { it.indexUp() }

    /** BACK(DR1・SR7)。キーボードが出ているときは、システムが先にキーボードを閉じる(ここには来ない)。 */
    fun onBack() = applyNav { it.back() }

    /** 検索画面を開く(SR1): ホームの上スワイプ(GS4)、全アプリ一覧の検索ボタン。 */
    fun openSearch() = applyNav { it.openSearch() }

    /** ホームの上スワイプ(GS4): ホームのときだけ検索画面を開く(一覧などが開いているときは何もしない)。 */
    fun onSwipeUp() {
        if (!settingsRepo.settings.value.swipeUpSmartSearch) return
        applyNav { if (it.overlay == Overlay.None) it.openSearch() else it }
    }

    /** 検索画面を閉じる(下スワイプ。SR7)。 */
    fun closeSearch() = applyNav { if (it.overlay == Overlay.Search) it.closeAll() else it }

    /**
     * ホームボタン(HM7)。ホームが前面にあるときだけ、何も開いていなければ検索画面を開き、開いていれば閉じてホームに戻る。
     * 別のアプリから戻るとき([wasForeground] が false)は、そのまま(検索画面が残っていれば残す。SR8)。
     */
    fun onHomeKey(wasForeground: Boolean) {
        if (wasForeground) applyNav { it.homeKey() }
    }

    fun setQuery(text: String) {
        if (nav.value.overlay != Overlay.Search) return
        // 貼り付けた改行は、アプリの検索では空白として扱う(メモには、改行のまま入る)。
        query.value = text.replace('\n', ' ')
        if (text.isNotBlank()) _memoResult.value = null
    }

    // ---- メモ(SPEC-M26) ----

    /**
     * メモの宛先の名前。出さないとき(オフ・Muse に未接続)は null。
     * 検索画面を開く前から値を持っておく: 開いたあとで 1 行から複数行の入力欄に変わると、改行が空白のまま表示される。
     */
    val memoTo: StateFlow<String?> = combine(settingsRepo.settings, AppContainer.museSync.status, AppContainer.editorConfig.config) { s, status, config ->
        config.persona.name.takeIf { s.museMemo && status.url != null }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _memoResult = MutableStateFlow<MemoResult?>(null)
    val memoResult: StateFlow<MemoResult?> = _memoResult

    private var savingMemo = false

    /** 端末に保存してから、送る。[onSaved] は、保存できたときだけ呼ぶ(入力欄を空にする)。 */
    fun saveMemo(text: String, onSaved: () -> Unit) {
        if (savingMemo) return
        val memo = Captures.create(text, System.currentTimeMillis())
        if (memo == null) {
            if (text.isNotBlank()) _memoResult.value = MemoResult.TooLong
            return
        }
        savingMemo = true
        viewModelScope.launch {
            // 画面を閉じても、保存と送信は最後まで行う。
            val result = AppContainer.saveMemo(memo)
            savingMemo = false
            if (result == MemoResult.Saved) onSaved()
            _memoResult.value = result
        }
    }

    // ---- ポップアップカード(PU1・PU2)・行のスワイプ(GS1・GS2) ----

    /**
     * お気に入りの行の右スワイプ(GS1): ポップアップカードを開き、そのアプリのショートカットを読み込む(PU2)。
     * [anchorCenterDp] は、押した行の縦の中央の y(dp)。既定のホームでないときは、ショートカットは空のまま。
     */
    fun openPopup(packageName: String, anchorCenterDp: Float) {
        applyNav { it.openPopup(PopupTarget(packageName, anchorCenterDp)) }
        if (nav.value.popup?.packageName != packageName) return
        popupShortcuts.value = emptyList()
        viewModelScope.launch {
            val list = shortcutRepo.shortcuts(packageName)
            // 読み込み中に別のポップアップを開いた・閉じたときは、捨てる。
            if (nav.value.popup?.packageName == packageName) popupShortcuts.value = list
        }
    }

    fun closePopup() = applyNav { it.closePopup() }

    /** ポップアップのショートカットを起動する(PU2)。起動できたら、ポップアップを閉じる。 */
    fun startShortcut(entry: ShortcutEntry) {
        if (shortcutRepo.start(entry)) closePopup()
    }

    // ---- 長押しシート(LP1〜LP6)・Edit favorites(LP5)・非表示(LP6) ----

    /** 行の長押し: ホームの行([fromList] = false。LP3)と、全アプリ一覧の行(true。LP4)で、シートを開く。 */
    fun openSheet(packageName: String, fromList: Boolean) = applyNav { it.openSheet(SheetTarget(packageName, fromList)) }

    fun closeSheet() = applyNav { it.closeSheet() }

    /** シートの `Favorite`(全アプリ一覧の行。お気に入りでなければ 1 回で追加する)。 */
    fun addFavoriteAndClose(packageName: String) {
        addFavorite(packageName)
        closeSheet()
    }

    fun openEditFavorites() = applyNav { it.openEditFavorites() }

    /** `Edit favorites` の `Done`、または BACK。 */
    fun closeEditFavorites() = applyNav { if (it.overlay == Overlay.EditFavorites) it.closeAll() else it }

    // ---- `Edit <App> pop-up`(PU3)・`Select a widget`(PU4)・ウィジェットの追加(PU4・PU5) ----

    /** シートの `Edit <App> pop-up`: 編集画面を開く(シートは閉じる)。副題用に、そのアプリのショートカットの名前を読み込む。 */
    fun openEditPopup(host: String) {
        applyNav { it.openEditPopup(host) }
        editSubtitle.value = null
        viewModelScope.launch {
            val labels = shortcutRepo.shortcuts(host).map { it.label }
            if (nav.value.editPopupHost == host) editSubtitle.value = PopupConfigs.shortcutsSubtitle(labels)
        }
    }

    fun closeEditPopup() = applyNav { if (it.overlay == Overlay.EditPopup || it.overlay == Overlay.SelectWidget) it.closeAll() else it }

    private fun updateConfig(host: String, transform: (PopupConfig) -> PopupConfig) {
        viewModelScope.launch { popupConfigs.update(host, transform) }
    }

    /** `<App> shortcuts` のチェック(PU3): ショートカットを出す/出さない。 */
    fun toggleShortcuts(host: String) = updateConfig(host, PopupConfigs::toggleShortcuts)

    fun addPopupApp(host: String, pkg: String) = updateConfig(host) { PopupConfigs.addApp(host, it, pkg) }

    fun removePopupApp(host: String, pkg: String) = updateConfig(host) { PopupConfigs.removeApp(it, pkg) }

    /** `Add widget`(PU3): `Select a widget` を開き、ウィジェットを持つアプリを集める。 */
    fun openSelectWidget() {
        applyNav { it.openSelectWidget() }
        if (nav.value.overlay != Overlay.SelectWidget) return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            val labels = uiState.value.allApps.associate { it.packageName to it.label }
            widgetApps.value = widgetHost.providersByApp().sortedBy { (labels[it.packageName] ?: it.packageName).lowercase() }
        }
    }

    /** `Select a widget` でウィジェットを選んだ(PU4): ID を取り、バインドする。許可がなければ、確認ダイアログを Activity に頼む。 */
    fun addWidget(provider: WidgetProvider) {
        val host = nav.value.editPopupHost ?: return
        val id = widgetHost.allocate()
        pendingWidget = PendingWidget(host, id, provider.component)
        if (widgetHost.bindIfAllowed(id, provider.component)) {
            afterBind()
        } else {
            _widgetEvents.tryEmit(WidgetEvent.RequestBind(widgetHost.bindIntent(id, provider.component)))
        }
    }

    /** バインドの確認ダイアログの結果。 */
    fun onBindResult(ok: Boolean) {
        if (ok) afterBind() else cancelPending()
    }

    private fun afterBind() {
        val p = pendingWidget ?: return
        if (widgetHost.needsConfigure(p.id)) _widgetEvents.tryEmit(WidgetEvent.RequestConfigure(p.id)) else commitPending()
    }

    /** ウィジェットの設定画面の結果。 */
    fun onConfigureResult(ok: Boolean) {
        if (ok) commitPending() else cancelPending()
    }

    private fun commitPending() {
        val p = pendingWidget ?: return
        pendingWidget = null
        updateConfig(p.host) { PopupConfigs.addWidget(it, p.id) }
        // 追加したら、`Edit <App> pop-up` に戻る。
        applyNav { if (it.overlay == Overlay.SelectWidget) it.back() else it }
    }

    /** 途中でやめた・失敗した: ID を返す(PU5)。 */
    private fun cancelPending() {
        val p = pendingWidget ?: return
        pendingWidget = null
        widgetHost.delete(p.id)
    }

    /** `Edit <App> pop-up` で、置いたウィジェットを外す: 設定から外し、ID を返す(PU5)。 */
    fun removeWidget(host: String, id: Int) {
        updateConfig(host) { PopupConfigs.removeWidget(it, id) }
        widgetHost.delete(id)
    }

    // ---- 代わりのアイコン(M17) ----

    /** 写真の選択画面で選んだ画像を、アプリのアイコンにする。読めなければ [onFailure]。 */
    fun setCustomIcon(packageName: String, uri: Uri, onFailure: () -> Unit) {
        viewModelScope.launch { if (!customIcons.set(packageName, uri)) onFailure() }
    }

    /** シートの `Icon shape`(`Square` / `Round`)。シートは開いたままにする。 */
    fun setIconShape(packageName: String, shape: CustomIconShape) {
        viewModelScope.launch { customIcons.setShape(packageName, shape) }
    }

    /** シートの `Reset icon`: 元のアイコンに戻して、シートを閉じる。 */
    fun resetIconAndClose(packageName: String) {
        viewModelScope.launch { customIcons.clear(packageName) }
        closeSheet()
    }

    /** `Hide from app list`(LP6)。シートを閉じる。戻す操作は、設定の `Hide Apps`(M13)。 */
    fun hideApp(packageName: String) {
        viewModelScope.launch { hiddenApps.hide(packageName) }
        closeSheet()
    }

    /** シートの `App info`(アプリ情報を開いて、シートを閉じる)。 */
    fun openAppInfoAndClose(packageName: String) {
        openAppInfo(packageName)
        closeSheet()
    }

    /** シートの `Uninstall`(システムの確認ダイアログを開いて、シートを閉じる)。 */
    fun uninstallAndClose(packageName: String) {
        uninstall(packageName)
        closeSheet()
    }

    /** ホーム・全アプリ一覧の行のタップ起動。起動したときは、全アプリ一覧を閉じてホームに戻る(DR1)。使用頻度を数える。 */
    fun launch(packageName: String): Boolean {
        val launched = apps.launch(packageName)
        if (launched) {
            viewModelScope.launch { usage.record(packageName, UsageChannel.HOME) }
            AppContainer.miniSaki.onAppLaunched(packageName)
        }
        applyNav { it.closeAll() }
        return launched
    }

    /**
     * ホームの行(タップ・左スワイプ)と、ポップアップの見出しからの起動。通知が出ているアプリなら、開いた通知を消す
     * (消さないと、アプリを開いてもホームに残り続ける)。
     */
    fun launchFromHome(packageName: String) {
        val hasNotif = !uiState.value.notifByPkg[packageName].isNullOrEmpty()
        if (launch(packageName) && hasNotif) notifs.opened(packageName, null)
    }

    /**
     * 検索画面からの起動(SR4・SR8)。検索の経路の使用頻度に数え、**検索画面は開いたまま**にする
     * (起動して戻ると、入力と結果が残る)。
     */
    fun launchFromSearch(packageName: String) {
        if (apps.launch(packageName)) viewModelScope.launch { usage.record(packageName, UsageChannel.SEARCH) }
    }

    /** IME の「検索」(SR4): 先頭のアプリの結果を起動する(電卓の行は飛ばす)。 */
    fun launchFirstMatch() {
        uiState.value.searchRows.firstNotNullOfOrNull { (it as? SearchRow.App)?.app }?.let { launchFromSearch(it.packageName) }
    }

    /** 長押しメニュー「アプリ情報」(S3)。全アプリ一覧は開いたままにする(起動ではないため)。 */
    fun openAppInfo(packageName: String) {
        apps.openAppInfo(packageName)
    }

    /** 長押しメニュー「削除」(S3)。 */
    fun uninstall(packageName: String) {
        apps.requestUninstall(packageName)
    }

    fun addFavorite(packageName: String) {
        viewModelScope.launch { favorites.add(packageName) }
    }

    fun removeFavorite(packageName: String) {
        viewModelScope.launch { favorites.remove(packageName) }
    }

    /** 並べ替えの確定(ドラッグを離した時点)。 */
    fun setFavoriteOrder(order: List<String>) {
        viewModelScope.launch { favorites.setOrder(order) }
    }

    // ---- メディアプレイヤーの 3 つのボタン(MD1) ----

    fun mediaPrevious() { uiState.value.media?.controller?.transportControls?.skipToPrevious() }

    /** 再生中なら一時停止、そうでなければ再生。 */
    fun mediaPlayPause() {
        val m = uiState.value.media ?: return
        if (m.playing) m.controller.transportControls.pause() else m.controller.transportControls.play()
    }

    fun mediaNext() { uiState.value.media?.controller?.transportControls?.skipToNext() }

    /**
     * 通知本文のタップ(NT10): contentIntent を送る。なければ(または送れなければ)当該アプリを起動する。
     * 開けたら、`autoCancel` の通知は消す(リスナーから送った場合、OS は消さないため)。**ポップアップカードは閉じない**(戻ってもカードが開いたまま)。
     */
    fun openNotification(n: NotifSnapshot) {
        val intent = n.contentIntent
        if (intent != null) {
            try {
                intent.send()
                notifs.opened(n.packageName, n.key)
                return
            } catch (e: PendingIntent.CanceledException) {
                Log.w(TAG, "contentIntent canceled: ${n.packageName}", e)
            } catch (e: RuntimeException) {
                Log.w(TAG, "contentIntent failed: ${n.packageName}", e)
            }
        }
        if (apps.launch(n.packageName)) notifs.opened(n.packageName, n.key)
    }

    /**
     * 通知 1 件を消す(NT7)。そのアプリの通知の最後の 1 件なら、グループの要約も含めてすべて消し、カードを閉じる。
     * 消えた通知の入力欄・送信状態は、通知が消えたとき(`uiState` の加工)に捨てられる。
     */
    fun dismissNotification(n: NotifSnapshot) {
        val remaining = uiState.value.notifByPkg[n.packageName].orEmpty().count { it.key != n.key }
        if (remaining == 0) {
            notifs.dismissAll(n.packageName)
            closePopup()
        } else {
            notifs.dismiss(n.key)
        }
    }

    /** `すべて消去`(NT8): そのアプリの通知を要約も含めてすべて消し、カードを閉じる。確認はしない。 */
    fun dismissAllNotifications(packageName: String) {
        notifs.dismissAll(packageName)
        closePopup()
    }

    /** カードの `Reply` ボタン(NT9): その 1 件に絞って入力欄を出す。 */
    fun startReply(key: String) = applyNav { it.startReply(key) }

    /** カードの通知のアクションのボタン(NT6): 通知が持つ PendingIntent を送る。カードは閉じない。 */
    fun runNotificationAction(action: NotifAction) {
        val intent = action.intent ?: return
        try {
            intent.send()
        } catch (e: PendingIntent.CanceledException) {
            Log.w(TAG, "action canceled", e)
        } catch (e: RuntimeException) {
            Log.w(TAG, "action failed", e)
        }
    }

    /** 通知の返信入力欄の状態。 */
    fun draftFor(key: String): TextFieldState = drafts.getOrPut(key) { TextFieldState() }

    /**
     * インライン返信(F9 / 6.3)。成功したら入力欄を空にして「送信済み」にする(通知自体は消さない)。
     * 失敗したら入力文字を残したまま「送れませんでした」にする。
     */
    fun sendReply(n: NotifSnapshot) {
        val target = n.replyTarget ?: return
        val draft = draftFor(n.key)
        val text = draft.text.toString().trim()
        if (text.isEmpty()) return
        if (notifs.sendReply(target, text)) {
            draft.clearText()
            replyStatus.update { it + (n.key to ReplyStatus.Sent(n.postedAt)) }
        } else {
            replyStatus.update { it + (n.key to ReplyStatus.Failed) }
        }
    }

    /** 失敗表示のあとに入力が編集されたら、失敗表示を消す。 */
    fun onReplyEdited(key: String) {
        replyStatus.update { if (it[key] == ReplyStatus.Failed) it - key else it }
    }

    /** Home が前面に戻るたびに通知アクセスの有効状態を再評価する(F10)。 */
    fun refreshListenerEnabled() {
        notifs.refreshEnabled()
        AppContainer.notifEditor.refreshCard()
        AppContainer.miniPersona.refresh()
        AppContainer.miniSaki.onHomeResumed()
    }

    /** ペルソナカード(M23)を押したときに開くアプリを開く。選んでいない・開けないときは false。 */
    fun openAssistant(): Boolean = AppContainer.editorConfig.config.value.assistantPackage?.let(apps::launch) == true

    private companion object {
        const val TAG = "HomeViewModel"
    }
}
