package dev.shinano.launcher.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * アプリごとのポップアップの中身の設定(SPEC-v0.2 PU3〜PU5)。ホストのアプリ([PopupTarget.packageName])ごとに 1 つ持つ。
 *
 * @property shortcutsHidden そのアプリ自身のショートカット(まとめて 1 件)を出さない(既定は出す)
 * @property apps ポップアップに足した「ほかのアプリ」(足した順)
 * @property widgets ポップアップに置いたウィジェットの `appWidgetId`(置いた順)
 */
@Serializable
data class PopupConfig(
    val shortcutsHidden: Boolean = false,
    val apps: List<String> = emptyList(),
    val widgets: List<Int> = emptyList(),
) {
    val isDefault: Boolean get() = !shortcutsHidden && apps.isEmpty() && widgets.isEmpty()
}

/** `Edit <App> pop-up` 画面の中身(SPEC-v0.2 PU3)。[widgets] は `Widgets` の下に並べる、置いてあるウィジェットの ID。 */
data class EditPopupModel(
    val host: AppEntry,
    val shortcutsOn: Boolean,
    val selectedApps: List<AppEntry>,
    val suggestions: List<Suggestion>,
    val widgets: List<Int>,
)

/** 設定の保存形式と、編集・組み立て・掃除(すべて純粋関数)。 */
object PopupConfigs {
    @Serializable
    internal data class Doc(val version: Int = 1, val popups: Map<String, PopupConfig> = emptyMap())

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** 既定のままの設定は保存しない。 */
    fun encode(configs: Map<String, PopupConfig>): String =
        json.encodeToString(Doc.serializer(), Doc(1, configs.filterValues { !it.isDefault }.toSortedMap()))

    /** 壊れていたら空として読む。 */
    fun decode(text: String?): Map<String, PopupConfig> {
        if (text.isNullOrBlank()) return emptyMap()
        return runCatching { json.decodeFromString(Doc.serializer(), text) }.getOrNull()?.popups.orEmpty()
    }

    fun toggleShortcuts(c: PopupConfig) = c.copy(shortcutsHidden = !c.shortcutsHidden)

    /** ほかのアプリを足す(自分自身・重複は足さない)。 */
    fun addApp(host: String, c: PopupConfig, pkg: String) =
        if (pkg == host || pkg in c.apps) c else c.copy(apps = c.apps + pkg)

    fun removeApp(c: PopupConfig, pkg: String) = c.copy(apps = c.apps - pkg)

    fun addWidget(c: PopupConfig, id: Int) = if (id in c.widgets) c else c.copy(widgets = c.widgets + id)

    fun removeWidget(c: PopupConfig, id: Int) = c.copy(widgets = c.widgets - id)

    /**
     * `Edit <App> pop-up` の `Selected`(ショートカットの行 + 足したアプリ)と `Suggestions` の組み立て。
     * `Suggestions` は、そのアプリ自身・足したアプリ・非表示のアプリを除き、使用頻度の降順(`Edit favorites` と同じ規則・副題)。
     */
    fun buildEdit(
        host: String,
        apps: List<AppEntry>,
        config: PopupConfig,
        hidden: Set<String>,
        usage: Map<String, Double>?,
    ): EditPopupModel? {
        val byPkg = apps.associateBy { it.packageName }
        val hostEntry = byPkg[host] ?: return null
        val selected = config.apps.mapNotNull { byPkg[it] }
        val base = EditFavorites.build(
            apps = apps.filter { it.packageName != host },
            favorites = config.apps,
            hidden = hidden,
            usage = usage,
        )
        return EditPopupModel(hostEntry, !config.shortcutsHidden, selected, base.suggestions, config.widgets)
    }

    /** `Reddit shortcuts` の行の副題: 先頭 3 件と、残りの件数(`Search, Popular, Inbox +1`)。 */
    fun shortcutsSubtitle(labels: List<String>): String? {
        if (labels.isEmpty()) return null
        val head = labels.take(3).joinToString(", ")
        return if (labels.size > 3) "$head +${labels.size - 3}" else head
    }

    /**
     * アンインストール済みのアプリの設定を捨てる(PU5)。ホスト自身が無い設定は丸ごと、足したアプリは個別に捨てる。
     * 捨てた設定が持っていたウィジェット ID を返す(呼び出し側が `deleteAppWidgetId` する)。
     */
    fun prune(configs: Map<String, PopupConfig>, installed: Set<String>): Pair<Map<String, PopupConfig>, List<Int>> {
        val removed = mutableListOf<Int>()
        val kept = LinkedHashMap<String, PopupConfig>()
        for ((host, c) in configs) {
            if (host !in installed) {
                removed += c.widgets
            } else {
                kept[host] = c.copy(apps = c.apps.filter { it in installed })
            }
        }
        return kept.filterValues { !it.isDefault } to removed
    }

    /** ウィジェットの提供元が無くなった(`isAlive` が false)ID を、設定から外す。外した ID を返す。 */
    fun dropDeadWidgets(configs: Map<String, PopupConfig>, isAlive: (Int) -> Boolean): Pair<Map<String, PopupConfig>, List<Int>> {
        val dead = configs.values.flatMap { it.widgets }.filterNot(isAlive)
        if (dead.isEmpty()) return configs to emptyList()
        val deadSet = dead.toSet()
        return configs.mapValues { (_, c) -> c.copy(widgets = c.widgets.filterNot { it in deadSet }) }.filterValues { !it.isDefault } to dead
    }
}
