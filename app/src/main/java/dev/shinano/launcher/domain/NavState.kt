package dev.shinano.launcher.domain

/** 画面の重なり(SPEC-v0.2 6.3 の `overlay`)。M9 では `EditFavorites` まで。ポップアップは M10 で足す。長押しシートは [NavState.sheet]。 */
enum class Overlay { None, AllApps, Search, EditFavorites, EditPopup, SelectWidget }

/**
 * 開いているポップアップカード(SPEC-v0.2 PU1)。[anchorCenter] は押した行の縦の中央の y(dp)。
 * カードの位置は、この y から [PopupPlacement] で決める。[replyKey] は、返信の入力欄に絞っている通知の key(NT9。なければ一覧)。
 */
data class PopupTarget(val packageName: String, val anchorCenter: Float, val replyKey: String? = null)

/**
 * 開いている長押しシート(SPEC-v0.2 LP1)。ホームの行([fromList] = false。LP3)と、全アプリ一覧の行(true。LP4)で
 * 項目が違う。シートは、そのときの重なり(ホームまたは全アプリ一覧)の上に載る。
 */
data class SheetTarget(val packageName: String, val fromList: Boolean)

/** 索引の状態(SPEC-v0.2 6.3 の `indexState`)。 */
sealed interface IndexPhase {
    data object Idle : IndexPhase

    /** 触れている最中。[symbol] が頂点。 */
    data class Touching(val symbol: IndexSymbol) : IndexPhase

    /** 離したあと(連続した全アプリ一覧)。 */
    data object Browsing : IndexPhase
}

/**
 * 全アプリ一覧と索引の遷移を 1 か所に集めた状態機械(SPEC-v0.2 6.3・第9節)。純粋関数。
 * BACK・ホームボタン・索引のタッチの結果は、すべてここで決まる。
 */
data class NavState(
    val overlay: Overlay = Overlay.None,
    val index: IndexPhase = IndexPhase.Idle,
    val sheet: SheetTarget? = null,
    val popup: PopupTarget? = null,
    /** `Edit <App> pop-up`(PU3)・`Select a widget`(PU4)の対象のアプリ。 */
    val editPopupHost: String? = null,
) {
    /** 全画面の専用画面(索引は自前、シート・ポップアップ・ホームの索引は出ない)。 */
    private val inFullScreenEditor: Boolean
        get() = overlay == Overlay.EditFavorites || overlay == Overlay.EditPopup || overlay == Overlay.SelectWidget

    val touching: IndexSymbol? get() = (index as? IndexPhase.Touching)?.symbol

    /** 索引に触れた(IX6)。`☆` 以外なら、ホームでも全アプリ一覧に切り替わる。検索画面では索引は出ない(何もしない)。 */
    fun indexDown(symbol: IndexSymbol): NavState =
        if (overlay == Overlay.Search || inFullScreenEditor || sheet != null || popup != null) this else if (symbol.kind == IndexSymbol.Kind.HOME) copy(index = IndexPhase.Touching(symbol))
        else NavState(Overlay.AllApps, IndexPhase.Touching(symbol))

    /** 触れたままなぞった。 */
    fun indexMove(symbol: IndexSymbol): NavState {
        if (index !is IndexPhase.Touching) return this
        return if (symbol.kind == IndexSymbol.Kind.HOME) copy(index = IndexPhase.Touching(symbol))
        else NavState(Overlay.AllApps, IndexPhase.Touching(symbol))
    }

    /** 離した(IX7)。`☆` で離したらホームに戻る。それ以外は、連続した一覧のまま残る(ホームには戻らない)。 */
    fun indexUp(): NavState {
        val t = index as? IndexPhase.Touching ?: return this
        return if (t.symbol.kind == IndexSymbol.Kind.HOME) NavState() else copy(index = IndexPhase.Browsing)
    }

    /** BACK。触れている最中は何もしない。シートが開いていればシートだけを閉じる(下の一覧は残る)。全アプリ一覧・検索画面・編集画面は 1 回で閉じてホームに戻る。 */
    fun back(): NavState = when {
        index is IndexPhase.Touching -> this
        sheet != null -> copy(sheet = null)
        // 返信に絞っているときは、まず通知の一覧に戻る(NT9 の BACK の 2 段目。1 段目のキーボードはシステムが閉じる)。
        popup?.replyKey != null -> copy(popup = popup.copy(replyKey = null))
        popup != null -> copy(popup = null)
        // `Select a widget` から BACK で、`Edit <App> pop-up` に戻る。
        overlay == Overlay.SelectWidget -> copy(overlay = Overlay.EditPopup)
        overlay != Overlay.None -> NavState()
        else -> this
    }

    /** 行の長押しで、シートを開く(LP1)。触れている索引・検索画面・編集画面の上では開かない。 */
    fun openSheet(target: SheetTarget): NavState =
        if (overlay == Overlay.Search || inFullScreenEditor || popup != null || index is IndexPhase.Touching) this else copy(sheet = target)

    fun closeSheet(): NavState = copy(sheet = null)

    /** お気に入りの行の右スワイプ(GS1)で、ポップアップカードを開く。ホームだけで開く(一覧・検索・編集画面・シートの上では開かない)。 */
    fun openPopup(target: PopupTarget): NavState =
        if (overlay != Overlay.None || sheet != null || popup != null || index !is IndexPhase.Idle) this else copy(popup = target)

    fun closePopup(): NavState = copy(popup = null)

    /** カードの `Reply` ボタン(NT9): その 1 件に絞って入力欄を出す。 */
    fun startReply(key: String): NavState = if (popup == null) this else copy(popup = popup.copy(replyKey = key))

    /** `Edit favorites` 画面(LP5)を開く。シートも下の一覧も閉じる。 */
    fun openEditFavorites(): NavState = NavState(Overlay.EditFavorites)

    /** `Edit <App> pop-up` 画面(PU3)を開く。シートも下の一覧も閉じる。 */
    fun openEditPopup(host: String): NavState = NavState(Overlay.EditPopup, editPopupHost = host)

    /** `Add widget` で `Select a widget` 画面(PU4)へ。`Edit <App> pop-up` の上でだけ。 */
    fun openSelectWidget(): NavState = if (overlay == Overlay.EditPopup) copy(overlay = Overlay.SelectWidget) else this

    /** ホームボタン、アプリの起動など、すべて閉じてホームに戻す。 */
    fun closeAll(): NavState = NavState()

    /** 検索画面を開く(SR1)。ホームの上スワイプ、ホームボタン、全アプリ一覧の検索ボタンから。一覧は閉じる。 */
    fun openSearch(): NavState = NavState(Overlay.Search, IndexPhase.Idle)

    /**
     * ホームが前面にあるときのホームボタン(HM7): 何も開いていなければ検索画面を開き、
     * 検索画面・全アプリ一覧・長押しシート・ポップアップ・編集画面が開いていれば、閉じてホームに戻る。
     */
    fun homeKey(): NavState = if (overlay == Overlay.None && sheet == null && popup == null) openSearch() else NavState()
}
