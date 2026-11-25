package dev.shinano.launcher.ui

import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.GroupedApps

/**
 * 画面状態は 1 つの [HomeUiState] に集約し、ドロワー・索引・検索の状態はすべてここから派生させる(SPEC 6.1)。
 * notifByPkg / countByPkg / listenerEnabled は M3 以降で足す。
 */
data class HomeUiState(
    /** 列挙とお気に入りの両方の読み込みが済んだか。済むまで「0 件」表示を出さない。 */
    val ready: Boolean = false,
    val favorites: List<AppEntry> = emptyList(),
    val favoritePackages: Set<String> = emptySet(),
    val drawerOpen: Boolean = false,
    val query: String = "",
    /** 検索中でないときのドロワー内容(見出し付き)。 */
    val sections: GroupedApps = emptyMap(),
    /** 検索中(query が空白でない)のときだけ非 null。見出し・索引なしの平坦な一覧。 */
    val searchResults: List<AppEntry>? = null,
)
