package dev.shinano.launcher.domain

/** 画面の重なり(SPEC-v0.2 6.3 の `overlay`)。M7 では `AllApps` まで。検索・シート・ポップアップは M8 以降で足す。 */
enum class Overlay { None, AllApps }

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
data class NavState(val overlay: Overlay = Overlay.None, val index: IndexPhase = IndexPhase.Idle) {
    val touching: IndexSymbol? get() = (index as? IndexPhase.Touching)?.symbol

    /** 索引に触れた(IX6)。`☆` 以外なら、ホームでも全アプリ一覧に切り替わる。 */
    fun indexDown(symbol: IndexSymbol): NavState =
        if (symbol.kind == IndexSymbol.Kind.HOME) copy(index = IndexPhase.Touching(symbol))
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

    /** BACK。触れている最中は何もしない。全アプリ一覧は 1 回で閉じてホームに戻る(DR1)。 */
    fun back(): NavState = when {
        index is IndexPhase.Touching -> this
        overlay != Overlay.None -> NavState()
        else -> this
    }

    /** ホームボタン、アプリの起動など、すべて閉じてホームに戻す(HM7)。 */
    fun closeAll(): NavState = NavState()
}
