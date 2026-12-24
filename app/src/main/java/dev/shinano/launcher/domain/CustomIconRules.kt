package dev.shinano.launcher.domain

/** 代わりのアイコン 1 つごとに選べる形。[key] は保存・バックアップで使う値。 */
enum class CustomIconShape(val key: String) {
    SQUARE("square"),
    ROUND("round");

    companion object {
        fun fromKey(key: String?): CustomIconShape? = entries.firstOrNull { it.key == key }
    }
}

/** 代わりのアイコン(M17)の純粋な規則。 */
object CustomIconRules {
    /** 保存する画像の一辺(px)。アイコンは 48 dp までなので、密度 4.0 の端末でも足りる。 */
    const val SIZE_PX = 192

    private val PACKAGE_NAME = Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*")

    /** package 名として正しいか。ファイル名に使うので、バックアップ由来の値(`../` など)をここで弾く。 */
    fun isValidPackage(name: String): Boolean = name.length <= 200 && PACKAGE_NAME.matches(name)

    /** 縮小(または拡大)後の大きさと、中央の正方形の左上。 */
    data class CenterSquare(val width: Int, val height: Int, val left: Int, val top: Int)

    /** 実際に描く形。選んでいれば全体の設定より優先する。ただし `Dots` は画像を出さない設定なので、そのまま。 */
    fun effectiveShape(global: IconShape, custom: CustomIconShape?): IconShape = when {
        global == IconShape.DOTS -> IconShape.DOTS
        custom == CustomIconShape.ROUND -> IconShape.CIRCLE
        custom == CustomIconShape.SQUARE -> IconShape.DEFAULT
        else -> global
    }

    /** 短い辺を [size] にそろえて、中央を [size] 角に切り抜くための値。元の大きさが不正なら null。 */
    fun centerSquare(sourceWidth: Int, sourceHeight: Int, size: Int = SIZE_PX): CenterSquare? {
        if (sourceWidth <= 0 || sourceHeight <= 0 || size <= 0) return null
        val short = minOf(sourceWidth, sourceHeight).toLong()
        fun scaled(v: Int) = ((v.toLong() * size + short / 2) / short).coerceIn(size.toLong(), MAX_SIDE).toInt()
        val w = scaled(sourceWidth)
        val h = scaled(sourceHeight)
        return CenterSquare(w, h, (w - size) / 2, (h - size) / 2)
    }

    /** 極端に細長い画像で、途中の画像が巨大にならないための上限。 */
    private const val MAX_SIDE = 4096L
}
