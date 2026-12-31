package dev.shinano.launcher.domain

import kotlinx.coroutines.CancellationException

/** 言い換えた通知(鏡像)と元の通知の対応。鏡像の tag は、元の通知の key(`user|package|id|tag|uid`)。 */
object Mirrors {
    const val ID = 1

    /** 鏡像なら、元のアプリの package。鏡像でなければ null。 */
    fun originPackage(packageName: String, id: Int, tag: String?, ownPackage: String): String? =
        if (packageName != ownPackage || id != ID || tag == null) null else tag.split('|').getOrNull(1)?.takeIf { it.isNotEmpty() }

    /**
     * 前の鏡像が残っているとき、音とポップアップを出さずに中身だけ差し替えるか。
     * 同じ枠で新着を送るアプリ(チャットなど)では、中身が変わるたびに知らせる。
     * @param unchanged 前と同じ中身の再投稿
     * @param sourceAlertsOnce 元のアプリが「更新では知らせない」と指定している
     */
    fun updatesQuietly(unchanged: Boolean, sourceAlertsOnce: Boolean): Boolean = unchanged || sourceAlertsOnce
}

/** 「出たことを確認してから、元を消す」(SPEC-M18 第1節の 1)。どこで失敗しても、少なくとも一方の通知が残る。 */
object SafeSwap {
    /**
     * @param post 代わりを出し、実際に出たことを確認できたら true
     * @param removeOriginal 元を消せたら true。元がもう無い・新しい中身に変わっているときは、消さずに false
     * @param withdraw 出した代わりを取り下げる
     * @return 置き換えたら true
     */
    suspend fun run(post: suspend () -> Boolean, removeOriginal: () -> Boolean, withdraw: () -> Unit): Boolean {
        val shown = try {
            post()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        // 例外のときは消えたか分からないので、両方残る側に倒す(代わりを取り下げない)。
        val removed = shown && try { removeOriginal() } catch (_: Exception) { true }
        if (!removed) withdraw()
        return removed
    }
}

/** API サーバの接続先(SPEC-M18 9.3)。 */
object ServerUrl {
    /** `https://host[:port][/path]` の形にそろえる(Muse 用の `/mcp` が付いていたら外す)。HTTPS でない・余計なものが付いているときは null。 */
    fun normalize(text: String): String? {
        val uri = runCatching { java.net.URI(text.trim()) }.getOrNull() ?: return null
        val ok = uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrEmpty() &&
            uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null
        return if (ok) "https://${uri.rawAuthority}${uri.rawPath.orEmpty().trimEnd('/').removeSuffix("/mcp")}" else null
    }

    /** ヘッダに入れてよいキーか(空白・改行・日本語などが混ざっていないか)。 */
    fun isValidKey(key: String): Boolean = key.length in 8..512 && key.all { it in '!'..'~' }
}
