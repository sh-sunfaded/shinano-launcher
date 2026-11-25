package dev.shinano.launcher.ui

import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.GroupedApps
import dev.shinano.launcher.domain.NotifSnapshot
import dev.shinano.launcher.domain.ReplyStatus

/**
 * 画面状態は 1 つの [HomeUiState] に集約し、ドロワー・索引・検索の状態はすべてここから派生させる(SPEC 6.1)。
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
    /** 通知アクセスが有効か。無効の間 Home 上部に導線の帯を出す(F10)。 */
    val listenerEnabled: Boolean = false,
    /** お気に入りアプリの本文付き通知(新しい順、最大 3 件)。お気に入りでないアプリは含めない。 */
    val notifByPkg: Map<String, List<NotifSnapshot>> = emptyMap(),
    /** お気に入りアプリのアクティブ通知数(本文の保持上限とは別に数える)。 */
    val countByPkg: Map<String, Int> = emptyMap(),
    /** 通知を展開中のお気に入り。 */
    val expanded: Set<String> = emptySet(),
    /** 返信の送信状態(通知の key → 送信済み/失敗)。表示に使うときは [ReplyStatus.effective] を通す。 */
    val replyStatus: Map<String, ReplyStatus> = emptyMap(),
)
