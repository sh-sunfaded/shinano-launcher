package dev.shinano.launcher.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.shinano.launcher.domain.HiddenAppsCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.IOException

/**
 * 非表示にしたアプリ(SPEC-v0.2 LP6・DR4)。全アプリ一覧・提案・`Edit favorites` の候補から外し、検索には出す。
 * DataStore を唯一の正とする(N3)。戻す操作は、設定の `Hide Apps`(M13)でできるようにする。
 */
class HiddenAppsRepository(context: Context, scope: CoroutineScope) {
    private val store = PreferenceDataStoreFactory.create(scope = scope) {
        context.preferencesDataStoreFile("hidden")
    }
    private val key = stringPreferencesKey("hidden_json")

    val hidden: StateFlow<Set<String>> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { HiddenAppsCodec.decode(it[key]) }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    suspend fun update(transform: (Set<String>) -> Set<String>) {
        store.edit { prefs -> prefs[key] = HiddenAppsCodec.encode(transform(HiddenAppsCodec.decode(prefs[key]))) }
    }

    suspend fun hide(pkg: String) = update { it + pkg }

    suspend fun unhide(pkg: String) = update { it - pkg }

    /** アンインストール済みの package を捨てる。 */
    suspend fun prune(installed: Set<String>) = update { h -> h.filterTo(HashSet()) { it in installed } }
}
