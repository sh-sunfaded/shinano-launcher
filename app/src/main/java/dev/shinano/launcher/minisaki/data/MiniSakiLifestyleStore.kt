package dev.shinano.launcher.minisaki.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.shinano.launcher.minisaki.domain.LifestyleCodec
import dev.shinano.launcher.minisaki.domain.LifestyleSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.IOException

/** ストリークと復習カードの永続化(DataStore)。 */
class MiniSakiLifestyleStore(context: Context, scope: CoroutineScope) {
    private val store = PreferenceDataStoreFactory.create(scope = scope) {
        context.applicationContext.preferencesDataStoreFile("mini_saki_lifestyle")
    }
    private val key = stringPreferencesKey("lifestyle_json")

    val snapshot: StateFlow<LifestyleSnapshot> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { LifestyleCodec.decode(it[key]) }
        .stateIn(scope, SharingStarted.Eagerly, LifestyleSnapshot())

    suspend fun read(): LifestyleSnapshot =
        store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }.map { LifestyleCodec.decode(it[key]) }.first()

    suspend fun update(transform: (LifestyleSnapshot) -> LifestyleSnapshot) {
        store.edit { prefs ->
            val cur = LifestyleCodec.decode(prefs[key])
            prefs[key] = LifestyleCodec.encode(transform(cur))
        }
    }
}
