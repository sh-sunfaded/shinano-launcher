package dev.shinano.launcher.ui

import dev.shinano.launcher.data.MediaState
import dev.shinano.launcher.data.PersonaCardState
import dev.shinano.launcher.data.ShortcutEntry
import dev.shinano.launcher.data.WidgetApp
import dev.shinano.launcher.domain.EditPopupModel
import dev.shinano.launcher.domain.PopupConfig
import dev.shinano.launcher.domain.Settings
import dev.shinano.launcher.domain.AppEntry
import dev.shinano.launcher.domain.EditFavoritesModel
import dev.shinano.launcher.domain.GroupedApps
import dev.shinano.launcher.domain.NavState
import dev.shinano.launcher.domain.NotifSnapshot
import dev.shinano.launcher.domain.ReplyStatus
import dev.shinano.launcher.domain.SearchRow

/**
 * 画面状態は 1 つの [HomeUiState] に集約し、全アプリ一覧・索引・検索の状態はすべてここから派生させる(SPEC 6.1、SPEC-v0.2 6.3)。
 */
data class HomeUiState(
    /** 列挙とお気に入りの両方の読み込みが済んだか。済むまで「0 件」表示を出さない。 */
    val ready: Boolean = false,
    /** ホームに出すお気に入り(先頭から 8 件まで)。[favoritePackages] は、超えた分も含む登録のすべて。 */
    val favorites: List<AppEntry> = emptyList(),
    val favoritePackages: Set<String> = emptySet(),
    /** 全アプリ一覧と索引の遷移(SPEC-v0.2 6.3)。画面の重なりと索引の状態は、ここから派生させる。 */
    val nav: NavState = NavState(),
    /** 全アプリ一覧の見出しごとのアプリ(`#`、`A`〜`Z`。該当のない文字は含めない。並びは使用頻度順か辞書順)。 */
    val sections: GroupedApps = emptyMap(),
    /** 開いているポップアップカードのショートカット(PU2)。既定のホームでないとき、読み込み中は空。 */
    val popupShortcuts: List<ShortcutEntry> = emptyList(),
    /** アプリごとのポップアップの設定(PU3〜PU5)。ない(既定)アプリは含まれない。 */
    val popupConfigs: Map<String, PopupConfig> = emptyMap(),
    /** `Edit <App> pop-up` 画面の中身(その画面が開いているときだけ非 null。PU3)。 */
    val editPopup: EditPopupModel? = null,
    /** `Edit <App> pop-up` の `<App> shortcuts` 行の副題(`Search, Popular, Inbox +1`)。取得できなければ null。 */
    val editPopupShortcutsSubtitle: String? = null,
    /** `Select a widget` の一覧(その画面が開いているときだけ。PU4)。アプリ名の順。 */
    val widgetApps: List<WidgetApp> = emptyList(),
    /** プレイヤーに出すメディアのセッション(MD1)。設定 `Media Player` が OFF・条件を満たさないときは null。 */
    val media: MediaState? = null,
    /** ペルソナカード(M23)。設定で出していなければ null。 */
    val personaCard: PersonaCardState? = null,
    /** 設定の値(SPEC-v0.2 ST)。 */
    val settings: Settings = Settings(),
    /** 提案アプリ(HM6)。お気に入りの末尾に 1 件。なければ null。 */
    val suggestedApp: AppEntry? = null,
    /** 端末の全アプリ(非表示を含む。長押しシートの対象を引くために使う)。 */
    val allApps: List<AppEntry> = emptyList(),
    /** 非表示にしたアプリ(全アプリ一覧・提案・編集画面の候補から外す。検索には出す。SPEC-v0.2 DR4)。 */
    val hidden: Set<String> = emptySet(),
    /** `Edit favorites` 画面の中身(その画面が開いているときだけ非 null。LP5)。 */
    val editFavorites: EditFavoritesModel? = null,
    /** 検索画面の入力(SPEC-v0.2 SR8: アプリを起動して戻っても残り、閉じると空になる)。 */
    val query: String = "",
    /** 検索画面の行(電卓 → 一致したアプリ、または空のときの候補。SR4〜SR6)。 */
    val searchRows: List<SearchRow> = emptyList(),
    /** 通知アクセスが有効か。無効の間 Home 上部に導線の帯を出す(F10)。 */
    val listenerEnabled: Boolean = false,
    /** お気に入りアプリの本文付き通知(新しい順、最大 10 件)。お気に入りでないアプリは含めない(NT4)。 */
    val notifByPkg: Map<String, List<NotifSnapshot>> = emptyMap(),
    /** 返信の送信状態(通知の key → 送信済み/失敗)。表示に使うときは [ReplyStatus.effective] を通す。 */
    val replyStatus: Map<String, ReplyStatus> = emptyMap(),
)
