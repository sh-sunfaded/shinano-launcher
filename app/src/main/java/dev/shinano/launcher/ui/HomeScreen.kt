package dev.shinano.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.shinano.launcher.ui.theme.LauncherColors

/** M0: 空の縦画面。リストは M1 以降。 */
@Composable
fun HomeScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LauncherColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    )
}
