package dev.shinano.launcher.ui

import android.app.PendingIntent
import android.util.Log
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.AppGrouping
import dev.shinano.launcher.domain.IndexSymbol
import dev.shinano.launcher.domain.NavState
import dev.shinano.launcher.domain.Overlay
import dev.shinano.launcher.domain.UsageChannel
import dev.shinano.launcher.domain.UsageScore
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

    /** 暫定(M8 で検索画面に置き換える)の、全アプリ一覧の検索欄の状態。 */
    private data class SearchState(val active: Boolean = false, val query: String = "")

    private val nav = MutableStateFlow(NavState())
    private val search = MutableStateFlow(SearchState())
    private val expanded = MutableStateFlow<Set<String>>(emptySet())
    private val replyStatus = MutableStateFlow<Map<String, ReplyStatus>>(emptyMap())

    /**
     * 全アプリ一覧の並べ替えに使う使用頻度のスコア。**一覧を開く瞬間に撮った写し**を使う: 開いている間や、アプリを起動して
     * 閉じる間に、記録が増えて並びが入れ替わらないようにするため(SPEC-v0.2 DR3)。null は辞書順(設定 OFF)。
     * 設定 `Sort App List by Usage`(既定 ON)は M13 で入るので、それまでは常に使用頻度順にする。
     */
    private val usageOrder = MutableStateFlow<Map<String, Double>?>(snapshotUsage())

    private fun snapshotUsage(): Map<String, Double> =
        UsageScore.snapshot(usage.usage.value.of(UsageChannel.HOME), System.currentTimeMillis())

    /** 返信の入力欄の状態(通知の key ごと)。折りたたみ・スクロール・失敗しても文字が残るよう ViewModel が持つ。 */
    private val drafts = HashMap<String, TextFieldState>()

    // 入力は 4 つ(apps, favorites, notifications, listenerEnabled)+ 画面内状態。段階的に combine する。
    private val screen = combine(nav, search, usageOrder) { n, s, u -> Triple(n, s, u) }

    private val base: StateFlow<HomeUiState> = combine(apps.apps, apps.ready, favorites.favorites, screen) { all, ready, favs, (n, s, u) ->
        val byPkg = all.associateBy { it.packageName }
        val favEntries = favs.orEmpty().mapNotNull { byPkg[it] }
        val searching = s.active && s.query.isNotBlank()
        HomeUiState(
            ready = ready && favs != null,
            favorites = favEntries,
            favoritePackages = favEntries.mapTo(HashSet()) { it.packageName },
            nav = n,
            sections = AppGrouping.group(all, u),
            searching = s.active,
            query = s.query,
            searchResults = if (searching) AppGrouping.search(all, s.query) else null,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    /** 通知の加工(お気に入りへの絞り込み)は UI が収集している間だけ行う(WhileSubscribed)。 */
    val uiState: StateFlow<HomeUiState> = combine(base, notifs.state, notifs.listenerEnabled, expanded, replyStatus) { b, n, enabled, exp, rs ->
        // 消えた通知の入力欄・送信状態は持ち越さない。
        val liveKeys = n.snapshots.values.flatMapTo(HashSet()) { list -> list.map { it.key } }
        drafts.keys.retainAll(liveKeys)
        b.copy(
            listenerEnabled = enabled,
            notifByPkg = n.snapshots.filterKeys { it in b.favoritePackages },
            countByPkg = n.countByPackage.filterKeys { it in b.favoritePackages },
            expanded = exp,
            replyStatus = rs.filterKeys { it in liveKeys },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    // ---- 索引・全アプリ一覧・BACK・ホームボタン(遷移は NavState に集めてある) ----

    fun onIndexDown(symbol: IndexSymbol) {
        val before = nav.value
        val after = before.indexDown(symbol)
        nav.value = after
        if (before.overlay == Overlay.None && after.overlay == Overlay.AllApps) onOpenedAllApps()
    }

    fun onIndexMove(symbol: IndexSymbol) {
        val before = nav.value
        val after = before.indexMove(symbol)
        nav.value = after
        if (before.overlay == Overlay.None && after.overlay == Overlay.AllApps) onOpenedAllApps()
    }

    fun onIndexUp() {
        nav.update { it.indexUp() }
    }

    /** 一覧を開く瞬間に、使用頻度の写しを撮り直す。検索欄は閉じた状態で始める。 */
    private fun onOpenedAllApps() {
        usageOrder.value = snapshotUsage()
        search.value = SearchState()
    }

    /** BACK。検索欄(暫定)を開いていればまず検索欄を閉じ、そうでなければ全アプリ一覧を閉じる(DR1)。 */
    fun onBack() {
        if (search.value.active) search.value = SearchState() else nav.update { it.back() }
    }

    /** ホームボタン(HM7): 全アプリ一覧が開いていれば閉じてホームに戻る。 */
    fun onHomePressed() {
        nav.update { it.closeAll() }
        search.value = SearchState()
    }

    /** 全アプリ一覧の検索ボタン(IX7)。M8 で検索画面を開く動作に置き換える。それまでは一覧の上に検索欄を出す。 */
    fun openSearch() = search.update { it.copy(active = true) }

    fun setQuery(query: String) = search.update { it.copy(query = query) }

    /** タップ起動。起動したときは、全アプリ一覧を閉じてホームに戻る(DR1)。使用頻度を数える。 */
    fun launch(packageName: String, channel: UsageChannel = UsageChannel.HOME) {
        if (apps.launch(packageName)) viewModelScope.launch { usage.record(packageName, channel) }
        onHomePressed()
    }

    /** IME の「検索」: 先頭の一致を起動する(F5。M8 で置き換える)。検索画面からの起動として数える。 */
    fun launchFirstMatch() {
        uiState.value.searchResults?.firstOrNull()?.let { launch(it.packageName, UsageChannel.SEARCH) }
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

    /** 開閉ボタン: 埋め込み通知の展開/折りたたみ(F8)。 */
    fun toggleExpanded(packageName: String) {
        expanded.update { if (packageName in it) it - packageName else it + packageName }
    }

    /** 通知本文のタップ: contentIntent を送る。なければ(または送れなければ)当該アプリを起動する(F8)。 */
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
