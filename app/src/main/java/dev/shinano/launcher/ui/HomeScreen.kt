package dev.shinano.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.shinano.launcher.ui.theme.LauncherColors

/**
 * M1: 検証用に全アプリを 1 本の縦リストで出す(見出しなし)。
 * M2 でお気に入りリスト+ドロワーに置き換える。
 */
@Composable
fun HomeScreen(viewModel: HomeViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val apps = state.sections.values.flatten()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(LauncherColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        items(apps, key = { it.packageName }) { app ->
            AppRow(app = app, onClick = { viewModel.launch(app.packageName) })
        }
    }
}
