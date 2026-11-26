package dev.shinano.launcher.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.shinano.launcher.domain.PopupConfig
import dev.shinano.launcher.domain.PopupConfigs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.IOException

/**
 * アプリごとのポップアップの設定(SPEC-v0.2 PU3〜PU5)。ウィジェットの ID もここに保存する(PU5)。DataStore を唯一の正とする(N3)。
 */
class PopupConfigRepository(context: Context, scope: CoroutineScope) {
    private val store = PreferenceDataStoreFactory.create(scope = scope) {
        context.preferencesDataStoreFile("popup")
    }
    private val key = stringPreferencesKey("popup_json")

    val configs: StateFlow<Map<String, PopupConfig>> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { PopupConfigs.decode(it[key]) }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    suspend fun updateAll(transform: (Map<String, PopupConfig>) -> Map<String, PopupConfig>) {
        store.edit { prefs -> prefs[key] = PopupConfigs.encode(transform(PopupConfigs.decode(prefs[key]))) }
    }

    suspend fun update(host: String, transform: (PopupConfig) -> PopupConfig) =
        updateAll { all -> all + (host to transform(all[host] ?: PopupConfig())) }
}
