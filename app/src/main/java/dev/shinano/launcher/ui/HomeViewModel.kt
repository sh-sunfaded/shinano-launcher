package dev.shinano.launcher.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.AppGrouping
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

    private data class DrawerState(val open: Boolean = false, val query: String = "")

    private val drawer = MutableStateFlow(DrawerState())

    val uiState: StateFlow<HomeUiState> = combine(apps.apps, apps.ready, favorites.favorites, drawer) { all, ready, favs, d ->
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
}
