package dev.shinano.launcher.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64

/**
 * バックアップの中身(SPEC-v0.2 BK1)。Shinano 独自の 1 つの JSON(版番号つき)。
 * 含める: お気に入り、非表示、ポップアップの設定(ウィジェットの ID は含めない)、設定値、使用頻度、代わりのアイコン(M17)。
 * 含めない: 壁紙、ショートカット、ウィジェットの中身。
 */
@Serializable
data class BackupDoc(
    val version: Int = BackupCodec.VERSION,
    val app: String = BackupCodec.APP,
    val favorites: List<String> = emptyList(),
    val hidden: List<String> = emptyList(),
    val popups: Map<String, PopupConfig> = emptyMap(),
    val settings: Settings = Settings(),
    val usage: UsageData = UsageData(),
    /** 代わりのアイコン(package → PNG の Base64)。M17 より前のバックアップにはない(null)。 */
    val icons: Map<String, String>? = null,
    /** 形を選んだ代わりのアイコン(package → `square` / `round`)。 */
    val iconShapes: Map<String, String>? = null,
    /** 通知の編集長の設定(本人のルール・ペルソナの文・時刻)。Muse の方針は含めない(戻すときに承認を飛ばさないため)。M19 より前はない。 */
    val editor: EditorConfig? = null,
)

/** 読み込みの結果。 */
sealed interface BackupDecoded {
    data class Ok(val doc: BackupDoc) : BackupDecoded

    /** Shinano のバックアップではない(壊れている・別の JSON)。 */
    data object NotBackup : BackupDecoded

    /** このアプリより新しい形式(未知の将来の版)。 */
    data object TooNew : BackupDecoded
}

object BackupCodec {
    const val APP = "shinano-launcher"
    const val VERSION = 1

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
        prettyPrint = true
    }

    fun encode(doc: BackupDoc): String = json.encodeToString(BackupDoc.serializer(), doc)

    fun decode(text: String?): BackupDecoded {
        if (text.isNullOrBlank()) return BackupDecoded.NotBackup
        // `app` が書かれていて Shinano のものであること(既定値で補われた別の JSON を、バックアップと取り違えない)。
        val tag = runCatching { json.parseToJsonElement(text).jsonObject["app"]?.jsonPrimitive?.contentOrNull }.getOrNull()
        if (tag != APP) return BackupDecoded.NotBackup
        val doc = runCatching { json.decodeFromString(BackupDoc.serializer(), text) }.getOrNull() ?: return BackupDecoded.NotBackup
        return when {
            doc.app != APP -> BackupDecoded.NotBackup
            doc.version > VERSION -> BackupDecoded.TooNew
            doc.version < 1 -> BackupDecoded.NotBackup
            else -> BackupDecoded.Ok(doc.copy(editor = doc.editor?.migrated()))
        }
    }
}

/** バックアップの作成・復元で使う変換(純粋関数)。 */
object BackupOps {
    /** 今の状態からバックアップを作る。ポップアップのウィジェット ID は外す(別の端末・再インストールでは無効なため)。 */
    fun create(
        favorites: List<String>,
        hidden: Set<String>,
        popups: Map<String, PopupConfig>,
        settings: Settings,
        usage: UsageData,
        icons: Map<String, String> = emptyMap(),
        iconShapes: Map<String, CustomIconShape> = emptyMap(),
        editor: EditorConfig = EditorConfig(),
    ): BackupDoc = BackupDoc(
        favorites = favorites,
        hidden = hidden.sorted(),
        popups = popups.mapValues { it.value.copy(widgets = emptyList()) }.filterValues { !it.isDefault }.toSortedMap(),
        settings = settings,
        usage = usage,
        icons = icons.toSortedMap(),
        iconShapes = iconShapes.mapValues { it.value.key }.toSortedMap(),
        editor = mergeEditor(EditorConfig(), editor),
    )

    /** 復元する編集長の設定。方針に関わるものは、[current] のまま残す。 */
    fun mergeEditor(current: EditorConfig, backup: EditorConfig): EditorConfig = backup.copy(
        policy = current.policy,
        previousPolicy = current.previousPolicy,
        pendingPolicy = current.pendingPolicy,
        declined = current.declined,
    )

    fun encodeIcons(icons: Map<String, ByteArray>): Map<String, String> = icons.mapValues { Base64.encode(it.value) }

    /** 壊れた値と、package 名でないキーは捨てる。 */
    fun decodeIcons(icons: Map<String, String>): Map<String, ByteArray> = icons.entries.mapNotNull { (pkg, text) ->
        if (!CustomIconRules.isValidPackage(pkg)) return@mapNotNull null
        runCatching { Base64.decode(text) }.getOrNull()?.let { pkg to it }
    }.toMap()

    /** 知らない値は捨てる(全体の設定に従う)。 */
    fun decodeShapes(shapes: Map<String, String>): Map<String, CustomIconShape> =
        shapes.entries.mapNotNull { (pkg, key) -> CustomIconShape.fromKey(key)?.let { pkg to it } }.toMap()

    /** 入っていないアプリの記録を捨てる(別の端末のバックアップを戻すとき)。 */
    fun filterInstalled(doc: BackupDoc, installed: Set<String>): BackupDoc = doc.copy(
        favorites = doc.favorites.filter { it in installed },
        hidden = doc.hidden.filter { it in installed },
        popups = doc.popups
            .filterKeys { it in installed }
            .mapValues { it.value.copy(apps = it.value.apps.filter { a -> a in installed }) }
            .filterValues { !it.isDefault },
        usage = doc.usage.copy(
            home = doc.usage.home.filterKeys { it in installed },
            search = doc.usage.search.filterKeys { it in installed },
            lastSearch = doc.usage.lastSearch?.takeIf { it in installed },
        ),
        icons = doc.icons?.filterKeys { it in installed },
        iconShapes = doc.iconShapes?.filterKeys { it in installed },
    )

    /**
     * 復元するポップアップの設定。バックアップの内容に、**今置いてあるウィジェットはそのまま残す**(ウィジェットは復元できないので、
     * 戻したせいで消えないように)。
     */
    fun mergePopups(current: Map<String, PopupConfig>, backup: Map<String, PopupConfig>): Map<String, PopupConfig> {
        val merged = LinkedHashMap<String, PopupConfig>()
        for (host in current.keys + backup.keys) {
            val widgets = current[host]?.widgets.orEmpty()
            val base = backup[host] ?: PopupConfig()
            val c = base.copy(widgets = widgets)
            if (!c.isDefault) merged[host] = c
        }
        return merged
    }
}

/** メディアプレイヤー(SPEC-v0.2 MD1)を出す条件(純粋関数)。 */
object MediaRules {
    /** 一時停止から、この時間(5 分。待の暫定)は出し続ける。 */
    const val PAUSE_GRACE_MS = 5 * 60 * 1000L

    enum class Phase { PLAYING, PAUSED, OTHER }

    /** `PlaybackState.getState()` の値から。再生中(バッファリング・接続中を含む)・一時停止・それ以外(停止・なし・エラー)。 */
    fun phaseOf(playbackState: Int): Phase = when (playbackState) {
        3, 6, 8, 4, 5, 9, 10, 11 -> Phase.PLAYING // PLAYING, BUFFERING, CONNECTING, FAST_FORWARDING, REWINDING, SKIPPING_*
        2 -> Phase.PAUSED
        else -> Phase.OTHER
    }

    /** 1 つのセッションの状態。[pausedSince] は一時停止になった時刻(再生中・不明なら null)。[changedAt] は最後に状態が変わった時刻。 */
    data class Candidate(val key: String, val phase: Phase, val pausedSince: Long?, val changedAt: Long)

    fun visible(c: Candidate, now: Long): Boolean = when (c.phase) {
        Phase.PLAYING -> true
        Phase.PAUSED -> c.pausedSince != null && now - c.pausedSince < PAUSE_GRACE_MS
        Phase.OTHER -> false
    }

    /** 出すセッション: 再生中のうち最後に変わったもの。なければ、一時停止から [PAUSE_GRACE_MS] 以内で最後に変わったもの。 */
    fun pick(candidates: List<Candidate>, now: Long): Candidate? {
        val shown = candidates.filter { visible(it, now) }
        return shown.filter { it.phase == Phase.PLAYING }.maxByOrNull { it.changedAt }
            ?: shown.maxByOrNull { it.changedAt }
    }
}
