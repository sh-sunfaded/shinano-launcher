package dev.shinano.launcher.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.shinano.launcher.domain.EditorConfig
import dev.shinano.launcher.domain.EditorConfigCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.IOException

/** 通知の編集長の設定(ルール・ペルソナ・時刻・方針)。DataStore を唯一の正とする(N3)。 */
class EditorConfigRepository(context: Context, scope: CoroutineScope) {
    private val store = PreferenceDataStoreFactory.create(scope = scope) { context.preferencesDataStoreFile("notif_editor") }
    private val key = stringPreferencesKey("config_json")

    private val saved: Flow<EditorConfig> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { EditorConfigCodec.decode(it[key]) }

    val config: StateFlow<EditorConfig> = saved.stateIn(scope, SharingStarted.Eagerly, EditorConfig())

    /** 保存されている値(起動の直後でも、読み込みを待つ)。 */
    suspend fun read(): EditorConfig = saved.first()

    suspend fun update(transform: (EditorConfig) -> EditorConfig) {
        store.edit { prefs -> prefs[key] = EditorConfigCodec.encode(transform(EditorConfigCodec.decode(prefs[key]))) }
    }
}
