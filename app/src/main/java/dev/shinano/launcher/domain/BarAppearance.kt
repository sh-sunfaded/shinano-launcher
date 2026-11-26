package dev.shinano.launcher.domain

/**
 * ステータスバーとナビゲーションバーのアイコンの色(SPEC-M16 TN9。純粋関数)。
 *
 * 暗い色のアイコン(`isAppearanceLight*` = true)は、**Dark の色調で、ホームが直接見えている間だけ**。
 * ボトムシート、ポップアップ、`Edit favorites`、全画面の編集画面(`Edit <App> pop-up`・`Select a widget`)が出ている間は、
 * Light のときと同じ明るいアイコンにする(その下の面は暗いため)。判定は [NavState] から導く。
 */
object BarAppearance {
    /** ホームが直接見えている状態か(画面の重なり・シート・ポップアップがどれも出ていない)。 */
    fun homeVisible(nav: NavState): Boolean =
        nav.overlay == Overlay.None && nav.sheet == null && nav.popup == null

    /** 暗い色のアイコンにするか。 */
    fun darkIcons(tone: Tone, nav: NavState): Boolean = tone == Tone.Dark && homeVisible(nav)
}
