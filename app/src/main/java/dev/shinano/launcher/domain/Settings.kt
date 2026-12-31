package dev.shinano.launcher.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** アイコンの形(SPEC-v0.2 ST3)。`DEFAULT` はアプリのアイコンそのまま、`DOTS` はアイコンの代わりに小さな点。 */
enum class IconShape { DEFAULT, CIRCLE, ROUNDED_SQUARE, DOTS }

/** 通知の編集長のモード(SPEC-M18 5.1)。 */
enum class NotifMode {
    OFF, WATCH, REWRITE, FULL;

    /** このモードで、[lane] を実際に行うか。 */
    fun executes(lane: Lane): Boolean = when (lane) {
        Lane.PASS -> false
        Lane.REPLACE -> this == REWRITE || this == FULL
        Lane.DIGEST, Lane.DROP_LOG -> this == FULL
    }

    /** [lane] を実際に行うのに要るモード。今のモードで足りていれば、そのまま。 */
    fun raisedFor(lane: Lane): NotifMode = when {
        lane == Lane.PASS || executes(lane) -> this
        lane == Lane.REPLACE -> REWRITE
        else -> FULL
    }
}

/**
 * 設定の値(SPEC-v0.2 5.9 ST2〜ST4)。既定値は仕様のとおり。反映は即時(`SettingsRepository` の Flow を各画面が読む)。
 *
 * @property homeNotifications `Home Screen Notifications`。ON のとき、ホームの行とカードに通知を出す(NT)
 * @property mediaPlayer `Media Player`(M14 でプレイヤーを出す)
 * @property suggestOftenUsed `Suggest Often-Used Apps`。お気に入りの末尾に提案アプリを 1 件出す(HM6)
 * @property sortByUsage `Sort App List by Usage`。OFF のときは辞書順(DR3)
 * @property smartSuggestions `Smart Suggestions`。検索欄が空のときの候補(SR6)
 * @property swipeUpSmartSearch `Swipe Up for Smart Search`。ホームの上スワイプで検索画面を開く(GS4)
 * @property showBattery `Show Battery Percentage`。日付の右隣に残量を出す(HM3)
 * @property allowRotation `Allow Home Screen Rotation`。OFF のときは縦固定
 * @property allowHaptics `Allow Haptic Feedback`。OFF のときは、Shinano 自身の振動を出さない
 * @property museMemo 検索画面からメモを保存して Muse に送る(SPEC-M26)。Muse 連携に接続しているときだけ働く
 * @property notifMode 通知の編集長のモード(SPEC-M18)
 * @property notifProtectedApps 編集長が記録しないアプリ
 * @property notifProtectedSenders 編集長が記録しない会話の相手(「package\n送信者」)
 */
@Serializable
data class Settings(
    val homeNotifications: Boolean = true,
    val mediaPlayer: Boolean = false,
    val suggestOftenUsed: Boolean = true,
    val sortByUsage: Boolean = true,
    val smartSuggestions: Boolean = true,
    val swipeUpSmartSearch: Boolean = true,
    val iconShape: IconShape = IconShape.DEFAULT,
    val showBattery: Boolean = false,
    val allowRotation: Boolean = false,
    val allowHaptics: Boolean = true,
    val textTone: TextToneSetting = TextToneSetting.Auto,
    val museMemo: Boolean = false,
    val notifMode: NotifMode = NotifMode.OFF,
    val notifProtectedApps: Set<String> = emptySet(),
    val notifProtectedSenders: Set<String> = emptySet(),
)

/** 設定の保存形式: 版番号つきの JSON。壊れていたら既定値として読む。未知のキー・未知の形は無視して既定値にする。 */
object SettingsCodec {
    @Serializable
    internal data class Doc(val version: Int = 1, val settings: Settings = Settings())

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    fun encode(settings: Settings): String = json.encodeToString(Doc.serializer(), Doc(1, settings))

    fun decode(text: String?): Settings {
        if (text.isNullOrBlank()) return Settings()
        return runCatching { json.decodeFromString(Doc.serializer(), text) }.getOrNull()?.settings ?: Settings()
    }
}

/** 提案アプリ(SPEC-v0.2 HM6・6.2): お気に入りの末尾に出す 1 件の選び方(純粋関数)。 */
object SuggestedApp {
    /** スコアがこの値未満なら出さない(待。暫定は 1.0)。 */
    const val MIN_SCORE = 1.0

    /**
     * `home` のスコアが最大の、お気に入りでも非表示でもなく、システムアプリでもないアプリ。スコアが [MIN_SCORE] 未満なら null。
     * 同点はラベル順(先に来るもの)。[AppEntry.isSystem] は、更新されたシステムアプリも含む(仕様は「更新されていないもの」。区別していない)。
     */
    fun pick(
        apps: List<AppEntry>,
        favorites: Set<String>,
        hidden: Set<String>,
        homeScores: Map<String, Double>,
    ): AppEntry? = apps
        .filter { it.packageName !in favorites && it.packageName !in hidden && !it.isSystem }
        .sortedWith(compareByDescending<AppEntry> { homeScores[it.packageName] ?: 0.0 }.then(AppGrouping.comparator))
        .firstOrNull()
        ?.takeIf { (homeScores[it.packageName] ?: 0.0) >= MIN_SCORE }
}
