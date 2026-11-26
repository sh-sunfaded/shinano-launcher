package dev.shinano.launcher.domain

/**
 * ポップアップカードの位置と高さ(SPEC-v0.2 PU1・PU2、根拠 D-01・E-02)。長さの単位はすべて dp。純粋関数。
 *
 * - 縦位置: 押した行の縦の中央にカードの中央をそろえる。ただし、**上端は [MIN_TOP] より上に行かず、下端は画面の下端から
 *   [BOTTOM_MARGIN] より下に行かない**。
 * - 高さ: 中身に合わせ、**上限 [MAX_HEIGHT]**(超えたらカード内でスクロール)。ショートカットだけのとき、
 *   見出し [HEADER] + 項目数 × [SHORTCUT_PITCH] + 余白 [PADDING](3 件で 226 dp、4 件で 280 dp)。
 */
object PopupPlacement {
    const val MIN_TOP = 302f
    const val BOTTOM_MARGIN = 40f
    const val MAX_HEIGHT = 500f
    const val HEADER = 48f
    const val SHORTCUT_PITCH = 54f
    const val PADDING = 16f

    /** 幅と左端(x=40〜392 dp。右端は画面の右から 40 dp)。 */
    const val LEFT = 40f
    const val WIDTH = 352f

    /** ショートカットが [shortcutCount] 件のときの、カードの高さ(上限つき)。M11・M12 で通知・アプリ・ウィジェットの高さを足す。 */
    fun height(shortcutCount: Int): Float =
        (HEADER + shortcutCount * SHORTCUT_PITCH + PADDING).coerceAtMost(MAX_HEIGHT)

    /** カードの上端の y。[anchorCenter] は押した行の縦の中央の y。 */
    fun top(anchorCenter: Float, height: Float, screenHeight: Float): Float {
        val maxTop = screenHeight - BOTTOM_MARGIN - height
        // 画面が低くて、上限が下限より上になるとき(カードが入りきらない)は、下限を優先する。
        return (anchorCenter - height / 2f).coerceAtMost(maxTop).coerceAtLeast(MIN_TOP)
    }
}
