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

    /** NT6: 通知 1 件の中身(上の余白 16、画像の段 38、間 8、本文 1 行 22、ボタンの前の間 12、ボタン 32、下の余白 14)。 */
    const val NOTIF_TOP = 16f
    const val NOTIF_IMAGE = 38f
    const val NOTIF_GAP = 8f
    const val NOTIF_LINE = 22f
    const val NOTIF_BUTTON_GAP = 12f
    const val NOTIF_BUTTON = 32f
    const val NOTIF_BOTTOM = 14f

    /** NT9: 返信の入力欄の高さと、キーボードの上端から入力欄の下端までの間。 */
    const val REPLY_HEIGHT = 48f
    const val KEYBOARD_GAP = 16f

    /** ショートカットが [shortcutCount] 件のときの、カードの高さ(上限つき)。 */
    fun height(shortcutCount: Int): Float =
        (HEADER + shortcutCount * SHORTCUT_PITCH + PADDING).coerceAtMost(MAX_HEIGHT)

    /** 通知 1 件の高さ(NT6): 本文 [bodyLines] 行(1〜2)で、ボタンがあれば足す。本文 1 行+ボタンで 142、2 行+ボタンで 164。 */
    fun notificationHeight(bodyLines: Int, hasButtons: Boolean): Float =
        NOTIF_TOP + NOTIF_IMAGE + NOTIF_GAP + NOTIF_LINE * bodyLines + NOTIF_BOTTOM +
            if (hasButtons) NOTIF_BUTTON_GAP + NOTIF_BUTTON else 0f

    /**
     * キーボードが出ているとき(NT9)のカードの上端の y。**カードの下端がキーボードの上端の [KEYBOARD_GAP] 上**に来るよう上へ移る。
     * [keyboardHeight] は画面の下端からキーボードの上端まで。
     */
    fun topAboveKeyboard(height: Float, screenHeight: Float, keyboardHeight: Float): Float =
        (screenHeight - keyboardHeight - KEYBOARD_GAP - height).coerceAtLeast(0f)

    /** カードの上端の y。[anchorCenter] は押した行の縦の中央の y。 */
    fun top(anchorCenter: Float, height: Float, screenHeight: Float): Float {
        val maxTop = screenHeight - BOTTOM_MARGIN - height
        // 画面が低くて、上限が下限より上になるとき(カードが入りきらない)は、下限を優先する。
        return (anchorCenter - height / 2f).coerceAtMost(maxTop).coerceAtLeast(MIN_TOP)
    }
}
