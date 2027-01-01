package dev.shinano.launcher.minisaki.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.shinano.launcher.minisaki.domain.MiniSakiConfig
import dev.shinano.launcher.minisaki.domain.MiniSakiConfigCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.IOException

/** ミニ咲季の設定正本(DataStore)。 */
class MiniSakiConfigRepository(context: Context, scope: CoroutineScope) {
    private val store = PreferenceDataStoreFactory.create(scope = scope) {
        context.applicationContext.preferencesDataStoreFile("mini_saki_config")
    }
    private val key = stringPreferencesKey("config_json")

    val config: StateFlow<MiniSakiConfig> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { MiniSakiConfigCodec.decode(it[key]) }
        .stateIn(scope, SharingStarted.Eagerly, MiniSakiConfig())

    suspend fun read(): MiniSakiConfig =
        store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }.map { MiniSakiConfigCodec.decode(it[key]) }.first()

    suspend fun update(transform: (MiniSakiConfig) -> MiniSakiConfig) {
        store.edit { prefs ->
            val current = MiniSakiConfigCodec.decode(prefs[key])
            prefs[key] = MiniSakiConfigCodec.encode(transform(current))
        }
    }
}
