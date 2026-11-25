package dev.shinano.launcher.domain

/** [initial] は 6.5 の規則で決めた `A`〜`Z` または `#`。アイコンは持たない(AppIconCache)。 */
data class AppEntry(
    val packageName: String,
    val label: String,
    val initial: Char,
)
