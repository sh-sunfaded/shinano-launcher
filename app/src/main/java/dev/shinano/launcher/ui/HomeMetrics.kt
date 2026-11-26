package dev.shinano.launcher.ui

import androidx.compose.ui.unit.dp

/**
 * ホームの寸法(SPEC-v0.2 5.1、根拠 A-01〜A-03)。基準端末の観察値。
 * 画面に比例させず dp の固定値で使う(SPEC-v0.2 第2節)。
 */
object HomeMetrics {
    /** HM2: 内容の列は左 40 dp、右 58 dp(幅 334 dp)。 */
    val ColumnStart = 40.dp
    val ColumnEnd = 58.dp

    /** HM2: 上端 0〜105 dp にステータスバー用の暗いグラデーション。 */
    val StatusScrimHeight = 105.dp

    /** HM1: 時計ブロックの高さ。ステータスバーの下端から始まり、中身は下寄せ。 */
    val ClockBlockHeight = 260.dp

    /** HM3: 時計ブロックの下端から日付の下端までの余白(292 dp → 302 dp)。 */
    val ClockBlockBottomGap = 10.dp

    /** HM3: 時計の高さ(47.2 dp)と、時計の下端から日付の上端まで(5.6 dp)。日付は 22.8 dp、x = 列の左から 8 dp。 */
    val ClockHeight = 47.2.dp

    /** 時計の字面の左端を x≈46 dp(A-01: 46.4)に合わせるための、列の左端からの追加余白。基準のフォントでの値。 */
    val ClockGlyphInset = 3.dp
    val ClockDateGap = 5.6.dp
    val DateHeight = 22.8.dp
    val DateStart = 8.dp

    /** HM4: お気に入りの行。 */
    val RowHeight = 56.dp
    val RowIconSize = 44.dp
    val RowIconStart = 6.dp

    /** アイコンの右端からラベルの開始まで(アイコン右端 90 dp → ラベル 110 dp)。 */
    val RowIconLabelGap = 20.dp
    val RowEnd = 6.dp

    /** ラベルの開始位置(列の左から)。アイコン左余白 + アイコン + 間隔 = 70 dp(画面の x = 110 dp)。 */
    val RowLabelStart = RowIconStart + RowIconSize + RowIconLabelGap

    /**
     * GS1・GS2: 行の左右スワイプが発動する距離。観察は「36 dp で開き、32 dp では開かない」(`input swipe` の総距離)。
     * ドラッグの距離はタッチスロップ(約 8〜10 dp)を引いて数えるので、実機で、その観察を再現できる値に合わせる。
     */
    val RowSwipeThreshold = 26.dp

    /** HM5・LP1: 押した位置から行全体へ広がる波紋の時間(約 200 ms)、消える時間(暫定 150 ms)、角丸(行の高さの半分 = ピル)。 */
    const val RippleMillis = 200
    const val HighlightOutMillis = 150
    val HighlightCorner = 28.dp
}
