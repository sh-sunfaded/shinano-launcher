package dev.shinano.launcher.ui

import android.app.PendingIntent
import android.util.Log
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.AppGrouping
import dev.shinano.launcher.domain.EditFavorites
import dev.shinano.launcher.data.ShortcutEntry
import dev.shinano.launcher.domain.PopupTarget
import dev.shinano.launcher.domain.SheetTarget
import dev.shinano.launcher.domain.IndexSymbol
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

class HomeViewModel : ViewModel() {
    private val apps = AppContainer.appRepository
    private val favorites = AppContainer.favoritesRepository
    private val notifs = AppContainer.notifBridge

    private val usage = AppContainer.usageRepository
    private val hiddenApps = AppContainer.hiddenAppsRepository
    private val shortcutRepo = AppContainer.shortcutRepository

    private val nav = MutableStateFlow(NavState())
    private val query = MutableStateFlow("")
    private val popupShortcuts = MutableStateFlow<List<ShortcutEntry>>(emptyList())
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
    )

    private val screen = combine(nav, query, usageSnapshot, hiddenApps.hidden, popupShortcuts) { n, q, u, h, sc -> Screen(n, q, u, h, sc) }

    private val base: StateFlow<HomeUiState> = combine(apps.apps, apps.ready, favorites.favorites, screen) { all, ready, favs, (n, q, u, hidden, shortcuts) ->
        val byPkg = all.associateBy { it.packageName }
        val favEntries = favs.orEmpty().mapNotNull { byPkg[it] }
        // 全アプリ一覧・索引は、非表示のアプリを除く(DR4)。検索は、非表示のアプリも含めて、同じ並びで出す(LP6)。
        val sections = AppGrouping.group(all.filter { it.packageName !in hidden }, u.home)
        HomeUiState(
            ready = ready && favs != null,
            favorites = favEntries,
            favoritePackages = favEntries.mapTo(HashSet()) { it.packageName },
            nav = n,
            sections = sections,
            popupShortcuts = if (n.popup != null) shortcuts else emptyList(),
            allApps = all,
            hidden = hidden,
            editFavorites = if (n.overlay == Overlay.EditFavorites) EditFavorites.build(all, favs.orEmpty(), hidden, u.home) else null,
            query = q,
            // 検索画面が開いているときだけ組み立てる。並びは全アプリ一覧と同じ順(SR4)。
            searchRows = if (n.overlay == Overlay.Search) {
                SearchRows.build(AppGrouping.group(all, u.home).values.flatten(), q, u.search, u.lastSearch)
            } else {
                emptyList()
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    /** 通知の加工(お気に入りへの絞り込み)は UI が収集している間だけ行う(WhileSubscribed)。 */
    val uiState: StateFlow<HomeUiState> = combine(base, notifs.state, notifs.listenerEnabled, replyStatus) { b, n, enabled, rs ->
        // 消えた通知の入力欄・送信状態は持ち越さない。
        val liveKeys = n.snapshots.values.flatMapTo(HashSet()) { list -> list.map { it.key } }
        drafts.keys.retainAll(liveKeys)
        b.copy(
            listenerEnabled = enabled,
            notifByPkg = n.snapshots.filterKeys { it in b.favoritePackages },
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
            before.overlay != Overlay.EditFavorites && after.overlay == Overlay.EditFavorites
        if (opening) usageSnapshot.value = takeUsageSnapshot()
        if (after.overlay != Overlay.Search) query.value = ""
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
    fun onSwipeUp() = applyNav { if (it.overlay == Overlay.None) it.openSearch() else it }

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
        if (nav.value.overlay == Overlay.Search) query.value = text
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
    fun launch(packageName: String) {
        if (apps.launch(packageName)) viewModelScope.launch { usage.record(packageName, UsageChannel.HOME) }
        applyNav { it.closeAll() }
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

    /**
     * 通知本文のタップ(NT10): contentIntent を送る。なければ(または送れなければ)当該アプリを起動する。
     * 通知を消すのは通知の側の `autoCancel` に任せ、Shinano は消さない。**ポップアップカードは閉じない**(戻ってもカードが開いたまま)。
     */
    fun openNotification(n: NotifSnapshot) {
        val intent = n.contentIntent
        if (intent != null) {
            try {
                intent.send()
                return
            } catch (e: PendingIntent.CanceledException) {
                Log.w(TAG, "contentIntent canceled: ${n.packageName}", e)
            } catch (e: RuntimeException) {
                Log.w(TAG, "contentIntent failed: ${n.packageName}", e)
            }
        }
        apps.launch(n.packageName)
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
    fun refreshListenerEnabled() = notifs.refreshEnabled()

    private companion object {
        const val TAG = "HomeViewModel"
    }
}
