package dev.shinano.launcher.minisaki.domain

/**
 * 共有シート(Direct Share)アイコンの選定ロジック(ENG-29)。
 *
 * 優先順位:
 * 1. Muse 連携パックの専用 `share_icon`
 * 2. Muse 連携パックの `normal` 表情(提案済み台詞パック v2 等)
 * 3. ユーザーが設定で選んだ `normal` 表情画像
 * 4. ユーザーが設定で選んだペルソナ画像
 * 5. いずれも無ければアプリ同梱のフォールバックリソース(`@mipmap/ic_share_saki`)
 */
enum class ShareIconSource {
    PACK_SHARE_ICON,
    PACK_NORMAL_EXPRESSION,
    USER_NORMAL_EXPRESSION,
    USER_PERSONA_AVATAR,
    APP_FALLBACK,
}

data class ShareIconLayout(
    val canvasSizePx: Int,
    val drawInsetPx: Int,
    val transparentForeground: Boolean,
)

object ShareIconSelection {
    const val SHORTCUT_ID = "share_to_saki"
    const val SHARE_CATEGORY = "dev.shinano.launcher.category.SHARE_SAKI"
    const val CANVAS_SIZE_PX = 216
    /** 不透明正方形画像を Adaptive Icon 安全圏(72/108 = 66.7%)へ余白ゼロかつ顔見切れ最小で収める描画サイズ(156px)。 */
    const val OPAQUE_TARGET_SIZE_PX = 156
    const val DEFAULT_BG_ARGB = 0xFFFCE8EC.toInt()

    fun selectSource(
        hasPackShareIcon: Boolean,
        hasPackNormal: Boolean,
        hasUserNormal: Boolean,
        hasUserAvatar: Boolean,
    ): ShareIconSource = when {
        hasPackShareIcon -> ShareIconSource.PACK_SHARE_ICON
        hasPackNormal -> ShareIconSource.PACK_NORMAL_EXPRESSION
        hasUserNormal -> ShareIconSource.USER_NORMAL_EXPRESSION
        hasUserAvatar -> ShareIconSource.USER_PERSONA_AVATAR
        else -> ShareIconSource.APP_FALLBACK
    }

    /**
     * 四隅ピクセルのアルファ値から透過 Adaptive Foreground(432px 等)か不透明正方形画像かを判定し、
     * 216x216 キャンバス上の配置余白を返す。
     */
    fun computeLayout(cornerAlphas: IntArray): ShareIconLayout {
        val isTransparentFg = cornerAlphas.isNotEmpty() && cornerAlphas.all { it < 16 }
        val inset = if (isTransparentFg) 0 else (CANVAS_SIZE_PX - OPAQUE_TARGET_SIZE_PX) / 2
        return ShareIconLayout(
            canvasSizePx = CANVAS_SIZE_PX,
            drawInsetPx = inset,
            transparentForeground = isTransparentFg,
        )
    }
}
