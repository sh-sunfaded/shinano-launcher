package dev.shinano.launcher.ui

import android.app.PendingIntent
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.AppGrouping
import dev.shinano.launcher.domain.NotifSnapshot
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

    private data class DrawerState(val open: Boolean = false, val query: String = "")

    private val drawer = MutableStateFlow(DrawerState())
    private val expanded = MutableStateFlow<Set<String>>(emptySet())

    // 入力は 4 つ(apps, favorites, notifications, listenerEnabled)+ 画面内状態。段階的に combine する。
    private val base: StateFlow<HomeUiState> = combine(apps.apps, apps.ready, favorites.favorites, drawer) { all, ready, favs, d ->
        val byPkg = all.associateBy { it.packageName }
        val favEntries = favs.orEmpty().mapNotNull { byPkg[it] }
        val searching = d.query.isNotBlank()
        HomeUiState(
            ready = ready && favs != null,
            favorites = favEntries,
            favoritePackages = favEntries.mapTo(HashSet()) { it.packageName },
            drawerOpen = d.open,
            query = d.query,
            sections = if (searching) emptyMap() else AppGrouping.group(all),
            searchResults = if (searching) AppGrouping.search(all, d.query) else null,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    /** 通知の加工(お気に入りへの絞り込み)は UI が収集している間だけ行う(WhileSubscribed)。 */
    val uiState: StateFlow<HomeUiState> = combine(base, notifs.state, notifs.listenerEnabled, expanded) { b, n, enabled, exp ->
        b.copy(
            listenerEnabled = enabled,
            notifByPkg = n.snapshots.filterKeys { it in b.favoritePackages },
            countByPkg = n.countByPackage.filterKeys { it in b.favoritePackages },
            expanded = exp,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun openDrawer() = drawer.update { it.copy(open = true) }

    /** 閉じるとき検索文字列は破棄する(5.1)。 */
    fun closeDrawer() = drawer.update { DrawerState() }

    fun setQuery(query: String) = drawer.update { it.copy(query = query) }

    /** タップ起動。起動したときもドロワーを閉じて Home に戻る(5.1)。 */
    fun launch(packageName: String) {
        apps.launch(packageName)
        closeDrawer()
    }

    /** IME の「検索」: 先頭の一致を起動する(F5)。 */
    fun launchFirstMatch() {
        uiState.value.searchResults?.firstOrNull()?.let { launch(it.packageName) }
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

    /** Home が前面に戻るたびに通知アクセスの有効状態を再評価する(F10)。 */
    fun refreshListenerEnabled() = notifs.refreshEnabled()

    private companion object {
        const val TAG = "HomeViewModel"
    }
}
