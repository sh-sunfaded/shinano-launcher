package dev.shinano.launcher.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.shinano.launcher.domain.Settings
import dev.shinano.launcher.domain.SettingsCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.IOException

/** 設定の値(SPEC-v0.2 ST)。DataStore を唯一の正とする(N3)。ホームと設定画面(別の Activity)が同じ Flow を読むので、反映は即時。 */
class SettingsRepository(context: Context, scope: CoroutineScope) {
    private val store = PreferenceDataStoreFactory.create(scope = scope) {
        context.preferencesDataStoreFile("settings")
    }
    private val key = stringPreferencesKey("settings_json")

    private val saved: Flow<Settings> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { SettingsCodec.decode(it[key]) }

    val settings: StateFlow<Settings> = saved.stateIn(scope, SharingStarted.Eagerly, Settings())

    /** 保存されている値(起動の直後でも、読み込みを待つ)。 */
    suspend fun read(): Settings = saved.first()

    suspend fun update(transform: (Settings) -> Settings) {
        store.edit { prefs -> prefs[key] = SettingsCodec.encode(transform(SettingsCodec.decode(prefs[key]))) }
    }
}
