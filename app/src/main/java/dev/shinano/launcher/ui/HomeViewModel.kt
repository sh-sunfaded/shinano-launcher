package dev.shinano.launcher.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.AppGrouping
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class HomeViewModel : ViewModel() {
    private val repository = AppContainer.appRepository

    val uiState: StateFlow<HomeUiState> = repository.apps
        .map { HomeUiState(sections = AppGrouping.group(it)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun launch(packageName: String) {
        repository.launch(packageName)
    }
}
