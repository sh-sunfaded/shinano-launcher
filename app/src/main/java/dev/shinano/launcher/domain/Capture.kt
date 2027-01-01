package dev.shinano.launcher.domain

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import java.net.URI
import java.util.UUID

/** 共有シートで任意に選べる意図チップ(ENG-25)。押さなくてもよい。 */
enum class CaptureIntentHint(val key: String, val label: String) {
    DO("do", "やって"),
    REMEMBER("remember", "覚えて"),
    REPLY("reply", "返信考えて"),
    LATER("later", "あとで");

    companion object {
        fun fromKey(key: String?): CaptureIntentHint? = entries.firstOrNull { it.key == key }
    }
}

/**
 * 検索画面・共有シートから保存したキャプチャ(SPEC-M26 / ENG-25 / ENG-27)。
 * 端末に残っているものがそのまま未送信のもの。`source` は既定で送らない。[toString] は本文・画像を出さない。
 */
@Serializable
data class Capture(
    val id: String,
    val text: String,
    /** 書いた時刻(epoch millis)。 */
    @SerialName("created_at") val createdAt: Long,
    /** 種別: `"text"` / `"url"` / `"image"`。既定 `"text"` は JSON 省略で後方互換を保つ。 */
    val kind: String = Captures.KIND_TEXT,
    /** 任意の意図チップ(`do` / `remember` / `reply` / `later`)。 */
    @SerialName("intent_hint") val intentHint: String? = null,
    /** M27c: 明示共有画像の MIME (`image/jpeg` 等)。 */
    @SerialName("image_mime") val imageMime: String? = null,
    /** M27c: 送信直前に付与する EXIF 除去済み画像の base64。SQLite には保存しない。 */
    @SerialName("image_b64") val imageB64: String? = null,
    /** M27c: EXIF 除去済み画像バイナリの SHA-256。 */
    @SerialName("image_sha256") val imageSha256: String? = null,
    /** ローカル専用: 共有シート経由かどうか(JSON には含めない)。 */
    @Transient val fromShare: Boolean = false,
    /** ローカル専用: 端末内一時画像のパス(JSON には含めない)。 */
    @Transient val localImagePath: String? = null,
) {
    override fun toString() = "Capture($id)"
}

/** メモの保存の結果。 */
enum class MemoResult { Saved, TooLong, Full, Failed }

@OptIn(ExperimentalSerializationApi::class)
object Captures {
    const val KIND_TEXT = "text"
    const val KIND_URL = "url"
    const val KIND_IMAGE = "image"

    /** 本文の上限。サーバと同じ、UTF-16 の数。 */
    const val MAX_TEXT = 2000
    const val MAX_STORED = 500
    const val MAX_BATCH = 30
    const val MAX_BATCH_BYTES = 256 * 1024
    /** M27c: 画像キャプチャ 1 件を含むバッチの上限(EXIF 除去済み JPEG <= 300KB の base64)。 */
    const val MAX_IMAGE_BYTES = 300 * 1024
    /** M27c: 端末側の未送信画像の保持上限(3 日)。 */
    const val IMAGE_RETENTION_MS = 3L * 24 * 60 * 60 * 1000

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    @Serializable
    private data class Request(val captures: List<Capture>)

    @Serializable
    private data class Response(val accepted: List<String>)

    /**
     * 単一の http(s) URL、またはブラウザ共有の「タイトル + 改行 + http(s) URL」(2行) であれば `"url"`、
     * それ以外は `"text"` を返す(ENG-25 / ENG-28)。
     */
    fun detectKind(text: String): String {
        val lines = text.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty() || lines.size > 2) return KIND_TEXT
        val candidate = lines.last()
        if (candidate.any { it.isWhitespace() }) return KIND_TEXT
        if (!candidate.startsWith("http://", ignoreCase = true) && !candidate.startsWith("https://", ignoreCase = true)) return KIND_TEXT
        val host = runCatching { URI(candidate).host }.getOrNull()
        return if (!host.isNullOrBlank()) KIND_URL else KIND_TEXT
    }

    /** 前後の空白を除く。空か、長すぎるときは null。 */
    fun create(
        text: String,
        now: Long,
        id: String = UUID.randomUUID().toString(),
        kind: String = KIND_TEXT,
        intentHint: CaptureIntentHint? = null,
        fromShare: Boolean = false,
    ): Capture? =
        text.trim().takeIf { it.isNotEmpty() && it.length <= MAX_TEXT }?.let {
            Capture(
                id = id,
                text = it,
                createdAt = now,
                kind = kind,
                intentHint = intentHint?.key,
                fromShare = fromShare,
            )
        }

    /** M27c: 明示共有された画像キャプチャを作成する(任意のメモ文は空でもよい)。 */
    fun createImage(
        note: String,
        now: Long,
        imageMime: String,
        imageSha256: String,
        localImagePath: String,
        intentHint: CaptureIntentHint? = null,
        id: String = UUID.randomUUID().toString(),
    ): Capture? {
        val trimmed = note.trim()
        if (trimmed.length > MAX_TEXT) return null
        return Capture(
            id = id,
            text = trimmed,
            createdAt = now,
            kind = KIND_IMAGE,
            intentHint = intentHint?.key,
            imageMime = imageMime,
            imageSha256 = imageSha256,
            fromShare = true,
            localImagePath = localImagePath,
        )
    }

    fun encode(batch: List<Capture>): ByteArray = json.encodeToString(Request.serializer(), Request(batch)).toByteArray()

    /** 1 回に送る分に分ける。通常は [MAX_BATCH] 件・[MAX_BATCH_BYTES] 以下、画像は 1 件単独バッチで順番は変えない。 */
    fun batches(all: List<Capture>): List<List<Capture>> {
        val empty = encode(emptyList()).size
        val out = ArrayList<MutableList<Capture>>()
        var bytes = 0
        for (c in all) {
            if (c.kind == KIND_IMAGE) {
                out.add(mutableListOf(c))
                bytes = MAX_BATCH_BYTES
                continue
            }
            val size = encode(listOf(c)).size - empty + 1 // 区切りのカンマ
            if (out.isEmpty() || out.last().size >= MAX_BATCH || bytes + size > MAX_BATCH_BYTES) {
                out.add(ArrayList())
                bytes = empty
            }
            out.last().add(c)
            bytes += size
        }
        return out
    }

    /** サーバが受け取ったと答えた id。送っていない id は数えない。読めなければ null。 */
    fun accepted(body: String, sent: List<Capture>): Set<String>? =
        runCatching { json.decodeFromString(Response.serializer(), body) }.getOrNull()?.accepted?.toSet()?.let { ids -> sent.mapNotNullTo(HashSet()) { c -> c.id.takeIf { it in ids } } }
}
