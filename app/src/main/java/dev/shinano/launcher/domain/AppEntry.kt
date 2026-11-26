package dev.shinano.launcher.domain

/**
 * [initial] は SPEC-v0.2 IX2 の規則で決めた `A`〜`Z` または `#`。アイコンは持たない(AppIconCache)。
 * [searchWords] は検索で使う語(ローマ字の読み・Latin の語・かなのままの語。[AppSearch.searchWords])。
 * [isSystem] はシステムアプリ(`FLAG_SYSTEM`。更新されていてもシステムアプリ)。長押しシートで `Uninstall` の代わりに
 * `Hide from app list` を出す(SPEC-v0.2 LP3)。
 */
data class AppEntry(
    val packageName: String,
    val label: String,
    val initial: Char,
    val searchWords: List<String> = AppSearch.searchWords(label),
    val isSystem: Boolean = false,
)
