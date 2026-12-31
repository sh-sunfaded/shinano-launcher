package dev.shinano.launcher.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

/** 検索画面から保存したメモ(SPEC-M26)。端末に残っているものが、そのまま未送信のもの。[toString] は本文を出さない。 */
@Serializable
data class Capture(
    val id: String,
    val text: String,
    /** 書いた時刻(epoch millis)。 */
    @SerialName("created_at") val createdAt: Long,
) {
    override fun toString() = "Capture($id)"
}

/** メモの保存の結果。 */
enum class MemoResult { Saved, TooLong, Full, Failed }

object Captures {
    /** 本文の上限。サーバと同じ、UTF-16 の数。 */
    const val MAX_TEXT = 2000
    const val MAX_STORED = 500
    const val MAX_BATCH = 30
    const val MAX_BATCH_BYTES = 256 * 1024

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class Request(val captures: List<Capture>)

    @Serializable
    private data class Response(val accepted: List<String>)

    /** 前後の空白を除く。空か、長すぎるときは null。 */
    fun create(text: String, now: Long, id: String = UUID.randomUUID().toString()): Capture? =
        text.trim().takeIf { it.isNotEmpty() && it.length <= MAX_TEXT }?.let { Capture(id, it, now) }

    fun encode(batch: List<Capture>): ByteArray = json.encodeToString(Request.serializer(), Request(batch)).toByteArray()

    /** 1 回に送る分に分ける。どれも [MAX_BATCH] 件以下・[MAX_BATCH_BYTES] 以下で、順番は変えない。 */
    fun batches(all: List<Capture>): List<List<Capture>> {
        val empty = encode(emptyList()).size
        val out = ArrayList<MutableList<Capture>>()
        var bytes = 0
        for (c in all) {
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
