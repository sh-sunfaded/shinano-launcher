package dev.shinano.launcher.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.shinano.launcher.domain.FavoritesCodec
import dev.shinano.launcher.domain.FavoritesOps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.IOException

/**
 * お気に入りの順序付き一覧。DataStore を唯一の正とし、メモリを正としない(N3)。
 * 書き込みは並びが確定するたび(追加・削除・並べ替え・起動時の prune)に行う。
 */
class FavoritesRepository(context: Context, scope: CoroutineScope) {
    private val store = PreferenceDataStoreFactory.create(scope = scope) {
        context.preferencesDataStoreFile("favorites")
    }
    private val key = stringPreferencesKey("favorites_json")

    /** null は読み込み中。 */
    val favorites: StateFlow<List<String>?> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { FavoritesCodec.decode(it[key]) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /** 読み出し→変換→書き込みを DataStore 内で原子的に行う。 */
    suspend fun update(transform: (List<String>) -> List<String>) {
        store.edit { prefs ->
            prefs[key] = FavoritesCodec.encode(transform(FavoritesCodec.decode(prefs[key])))
        }
    }

    suspend fun add(pkg: String) = update { FavoritesOps.add(it, pkg) }

    suspend fun remove(pkg: String) = update { FavoritesOps.remove(it, pkg) }

    suspend fun setOrder(order: List<String>) = update { order }

    suspend fun prune(installed: Set<String>) = update { FavoritesOps.prune(it, installed) }
}
