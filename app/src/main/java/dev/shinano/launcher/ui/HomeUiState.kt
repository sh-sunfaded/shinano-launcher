package dev.shinano.launcher.ui

import dev.shinano.launcher.domain.GroupedApps

/** M1: 全アプリのみ。favorites / notifByPkg / countByPkg / listenerEnabled は M2 以降で足す。 */
data class HomeUiState(
    val sections: GroupedApps = emptyMap(),
)
