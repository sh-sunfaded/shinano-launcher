package dev.shinano.launcher.domain

/**
 * 通知(または通知の出ている行)を押してアプリを開いたときに消す通知を決める純粋関数。
 * システムの通知シェードで押したときと同じく、`autoCancel` の通知だけを消す。リスナーから `contentIntent` を送っても、
 * OS は通知を消さないので、Shinano が消す。
 */
object OpenedNotifs {
    /** そのアプリの、いま出ている通知 1 件。 */
    data class Active(
        val key: String,
        val groupKey: String,
        val isGroupSummary: Boolean,
        val autoCancel: Boolean,
        val clearable: Boolean,
    )

    /**
     * 消す key。[openedKey] が null(行を押してアプリを開いた)なら、そのアプリの対象すべて。
     * まとまりの子がすべて消えるときは、システムの通知欄に要約だけが残らないよう、要約も消す。
     */
    fun keysToClear(active: List<Active>, openedKey: String?): List<String> {
        val (summaries, children) = active.partition { it.isGroupSummary }
        val opened = children.filter { it.autoCancel && it.clearable && (openedKey == null || it.key == openedKey) }
        val openedKeys = opened.mapTo(HashSet()) { it.key }
        val emptied = opened.mapTo(HashSet()) { it.groupKey }
        children.forEach { if (it.key !in openedKeys) emptied -= it.groupKey }
        return opened.map { it.key } + summaries.filter { it.clearable && it.groupKey in emptied }.map { it.key }
    }
}
